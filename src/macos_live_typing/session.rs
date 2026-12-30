//! Live typing's owner thread and one capture's session over it: the same
//! bounded shape the Linux listener uses, with the Wayland connection
//! replaced by the HexInput socket ([`super::ipc`]).
//!
//! The owner accepts HexInput's connection lazily, takes a Hex mode as a
//! capture begins (holding it: selecting the mode of the layout's language
//! and restoring the real layout when the capture ends, or nothing at all
//! when a Hex mode is selected already), and forwards preedits and the final
//! commit. A Finish uses one shared claim so
//! a caller that gives up never pastes over a commit the owner already owns;
//! control commands are capped at [`CONTROL_QUEUE_LIMIT`] outstanding, past
//! which the owner is treated as inert. Any failure is inert and silent
//! apart from one log line.

use std::sync::atomic::{AtomicBool, AtomicU8, AtomicUsize, Ordering};
use std::sync::mpsc::{self, Receiver, RecvTimeoutError, Sender, SyncSender};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::thread;
use std::time::Duration;

use super::ipc::{self, Connection, Message};

/// The largest text the protocol carries, matching HexInput's line limit.
pub(crate) const MAX_TEXT: usize = 4_000;
/// How long Finish waits for the owner's decision.
const FINISH_TIMEOUT: Duration = Duration::from_millis(350);
/// How long a caller waits once the owner has won the commit, so it never
/// pastes over it.
const COMMIT_WAIT: Duration = Duration::from_millis(750);
/// How long a caller that won the abandonment waits for the preedit to clear
/// before pasting.
const CLEAR_WAIT: Duration = Duration::from_millis(250);
/// Control commands allowed while the owner has not taken one. Past this the
/// owner is treated as inert rather than growing memory unboundedly.
const CONTROL_QUEUE_LIMIT: usize = 64;
/// How long the owner waits for HexInput's commit ack before answering a
/// Finish with a paste fallback.
const COMMIT_ACK: Duration = Duration::from_millis(250);

/// A Finish's hand-off: whoever changes Pending first decides it.
const PENDING: u8 = 0;
const COMMITTING: u8 = 1;
const ABANDONED: u8 = 2;

/// One capture's live-typing session.
pub(crate) struct LiveTyping {
    /// Control commands only; preedits use `preedit` and a wake.
    commands: Sender<Command>,
    /// The newest preedit, replaced by each change.
    preedit: Arc<Mutex<Option<(u64, String)>>>,
    /// Whether a Wake is already queued for the preedit slot.
    wake: Arc<AtomicBool>,
    /// Whether the owner thread's channel is open. Only closing it stops a
    /// session that already began from being finished or cancelled.
    connected: Arc<AtomicBool>,
    /// Whether new sessions and preedits may start. An abandoned Finish, a
    /// full control queue, or a missing input method turns this off without
    /// stranding begun sessions.
    accepting: Arc<AtomicBool>,
    /// Begin and Wake commands sent but not yet received by the owner.
    queued: Arc<AtomicUsize>,
}

enum Command {
    Begin(u64),
    Finish {
        id: u64,
        text: String,
        claim: Arc<AtomicU8>,
        reply: SyncSender<bool>,
    },
    Cancel(u64),
    Wake,
}

/// One capture's hold on the input method. It starts at the hold threshold
/// (or the Toggle press), and dropping it without `finish` clears the
/// preedit: every failed job and dropped queue entry ends here.
pub(crate) struct Session {
    live: Arc<LiveTyping>,
    id: u64,
    started: bool,
    committed: bool,
}

impl Session {
    pub(crate) fn new(live: Arc<LiveTyping>, id: u64) -> Self {
        Self {
            live,
            id,
            started: false,
            committed: false,
        }
    }

    /// Begins the session, taking a Hex mode for it. Callers start it at
    /// the hold threshold or the Toggle press, so short taps and chords
    /// never take the keyboard.
    pub(crate) fn start(&mut self) {
        if !self.started {
            self.started = true;
            self.live.begin(self.id);
        }
    }

    pub(crate) fn preedit(&self, stable: &str, tentative: &str) {
        if self.started && !self.committed {
            self.live.preedit(self.id, stable, tentative);
        }
    }

    /// Commits `text` through the input method. The guard is consumed so
    /// its drop never cancels a finished session.
    pub(crate) fn finish(mut self, text: &str) -> bool {
        self.committed = true;
        self.started && self.live.finish(self.id, text)
    }

    /// Clears the preedit now, when the caller needs it gone before a paste.
    pub(crate) fn cancel(mut self) {
        self.committed = true;
        if self.started {
            self.live.cancel(self.id);
        }
    }
}

impl Drop for Session {
    fn drop(&mut self) {
        if !self.committed && self.started {
            self.live.cancel(self.id);
        }
    }
}

impl LiveTyping {
    /// Starts the owner thread without binding: the socket binds when the
    /// thread starts, and both flags turn false if it cannot.
    pub(crate) fn start() -> Arc<Self> {
        let (commands, receiver) = mpsc::channel();
        let preedit = Arc::new(Mutex::new(None));
        let wake = Arc::new(AtomicBool::new(false));
        let connected = Arc::new(AtomicBool::new(true));
        let accepting = Arc::new(AtomicBool::new(true));
        let queued = Arc::new(AtomicUsize::new(0));
        if let Err(error) = thread::Builder::new()
            .name("hex-live-typing".into())
            .spawn({
                let preedit = preedit.clone();
                let wake = wake.clone();
                let connected = connected.clone();
                let accepting = accepting.clone();
                let queued = queued.clone();
                move || run(receiver, preedit, wake, connected, accepting, queued)
            })
        {
            tracing::info!(%error, "live typing is unavailable; dictations paste normally");
            connected.store(false, Ordering::Release);
            accepting.store(false, Ordering::Release);
        }
        Arc::new(Self {
            commands,
            preedit,
            wake,
            connected,
            accepting,
            queued,
        })
    }

    /// Whether new captures may start Live typing. An existing session
    /// still finishes and cancels while only this is off.
    pub(crate) fn is_accepting(&self) -> bool {
        self.accepting.load(Ordering::Acquire)
    }

    fn begin(&self, id: u64) {
        if self.enqueue_new(Command::Begin(id)) {
            *preedit_lock(&self.preedit) = None;
        }
    }

    fn preedit(&self, id: u64, stable: &str, tentative: &str) {
        if !self.is_accepting() {
            return;
        }
        let Some(text) = preedit_text(stable, tentative) else {
            return;
        };
        *preedit_lock(&self.preedit) = Some((id, text));
        if !self.wake.swap(true, Ordering::AcqRel) {
            self.enqueue_new(Command::Wake);
        }
    }

    fn cancel(&self, id: u64) {
        clear_slot(&self.preedit, id);
        self.send_control(Command::Cancel(id));
    }

    /// Commits `text` through the input method when its session is active,
    /// and says whether it did. False means the caller pastes as usual.
    fn finish(&self, id: u64, text: &str) -> bool {
        clear_slot(&self.preedit, id);
        let claim = Arc::new(AtomicU8::new(PENDING));
        let (reply, answer) = mpsc::sync_channel(1);
        if !self.send_control(Command::Finish {
            id,
            text: text.to_owned(),
            claim: claim.clone(),
            reply,
        }) {
            return false;
        }
        match answer.recv_timeout(FINISH_TIMEOUT) {
            Ok(inserted) => inserted,
            Err(RecvTimeoutError::Disconnected) => false,
            Err(RecvTimeoutError::Timeout) => {
                if caller_abandons(&claim) {
                    // The owner did not decide in time: stop starting new
                    // sessions, and wait briefly so the preedit is gone
                    // before this caller pastes. A session that already
                    // began still cancels and finishes below.
                    self.accepting.store(false, Ordering::Release);
                    answer.recv_timeout(CLEAR_WAIT).unwrap_or(false)
                } else {
                    // The owner owns the commit: never paste over it.
                    answer.recv_timeout(COMMIT_WAIT).unwrap_or(true)
                }
            }
        }
    }

    /// Sends a command for a session that already began. The channel's
    /// closure is the only gate, so an abandoned or full queue never strands
    /// a shown preedit.
    fn send_control(&self, command: Command) -> bool {
        if !self.is_connected() {
            return false;
        }
        if self.commands.send(command).is_err() {
            self.connected.store(false, Ordering::Release);
            self.accepting.store(false, Ordering::Release);
            return false;
        }
        true
    }

    /// Sends a Begin or Wake: new work, gated by `accepting` and the queue
    /// limit.
    fn enqueue_new(&self, command: Command) -> bool {
        if !self.is_accepting() || !self.is_connected() {
            return false;
        }
        if self.queued.fetch_add(1, Ordering::AcqRel) >= CONTROL_QUEUE_LIMIT {
            self.queued.fetch_sub(1, Ordering::AcqRel);
            self.accepting.store(false, Ordering::Release);
            return false;
        }
        if self.commands.send(command).is_err() {
            self.queued.fetch_sub(1, Ordering::AcqRel);
            self.connected.store(false, Ordering::Release);
            self.accepting.store(false, Ordering::Release);
            return false;
        }
        true
    }

    fn is_connected(&self) -> bool {
        self.connected.load(Ordering::Acquire)
    }

    #[cfg(test)]
    fn for_test() -> (Arc<Self>, Receiver<Command>) {
        let (commands, receiver) = mpsc::channel();
        (
            Arc::new(Self {
                commands,
                preedit: Arc::new(Mutex::new(None)),
                wake: Arc::new(AtomicBool::new(false)),
                connected: Arc::new(AtomicBool::new(true)),
                accepting: Arc::new(AtomicBool::new(true)),
                queued: Arc::new(AtomicUsize::new(0)),
            }),
            receiver,
        )
    }
}

fn run(
    commands: Receiver<Command>,
    preedit: Arc<Mutex<Option<(u64, String)>>>,
    wake: Arc<AtomicBool>,
    connected: Arc<AtomicBool>,
    accepting: Arc<AtomicBool>,
    queued: Arc<AtomicUsize>,
) {
    let _alive = Alive(connected, accepting);
    let mut owner = match Owner::start() {
        Ok(owner) => owner,
        Err(error) => {
            tracing::info!(%error, "live typing is unavailable; dictations paste normally");
            return;
        }
    };
    while let Ok(command) = commands.recv() {
        match command {
            Command::Begin(id) => {
                queued.fetch_sub(1, Ordering::AcqRel);
                owner.begin(id);
            }
            Command::Finish {
                id,
                text,
                claim,
                reply,
            } => owner.finish(id, &text, &claim, &reply),
            Command::Cancel(id) => owner.cancel(id),
            Command::Wake => {
                queued.fetch_sub(1, Ordering::AcqRel);
                wake.store(false, Ordering::Release);
                if let Some((id, text)) = take_preedit(&preedit) {
                    owner.preedit(id, &text);
                }
            }
        }
    }
    owner.shutdown();
}

/// Marks the owner unavailable however the thread ends, panics included.
struct Alive(Arc<AtomicBool>, Arc<AtomicBool>);

impl Drop for Alive {
    fn drop(&mut self) {
        self.0.store(false, Ordering::Release);
        self.1.store(false, Ordering::Release);
    }
}

fn preedit_lock(slot: &Mutex<Option<(u64, String)>>) -> MutexGuard<'_, Option<(u64, String)>> {
    slot.lock().unwrap_or_else(PoisonError::into_inner)
}

fn take_preedit(slot: &Mutex<Option<(u64, String)>>) -> Option<(u64, String)> {
    preedit_lock(slot).take()
}

fn clear_slot(slot: &Mutex<Option<(u64, String)>>, id: u64) {
    let mut slot = preedit_lock(slot);
    if slot.as_ref().is_some_and(|(slot_id, _)| *slot_id == id) {
        *slot = None;
    }
}

/// The owner wins a commit before queueing any request.
fn owner_claims(claim: &AtomicU8) -> bool {
    claim
        .compare_exchange(PENDING, COMMITTING, Ordering::AcqRel, Ordering::Acquire)
        .is_ok()
}

/// A waiting caller gives up; false when the owner already owns the commit.
fn caller_abandons(claim: &AtomicU8) -> bool {
    claim
        .compare_exchange(PENDING, ABANDONED, Ordering::AcqRel, Ordering::Acquire)
        .is_ok()
}

/// One capture as the owner sees it: which id owns the keyboard, and
/// whether HexInput still owes the field a cleared preedit.
struct Bound {
    id: u64,
    shown: bool,
}

struct Owner {
    server: ipc::Server,
    /// HexInput's connection, taken lazily as commands arrive.
    client: Option<Connection>,
    session: Option<Bound>,
    /// The session's hold on HexInput, which restores the person's layout
    /// when the capture ends.
    hold: Option<ipc::Hold>,
    /// Whether the "input method unreachable" log line has been said since
    /// the last connection.
    logged_missing: bool,
}

impl Owner {
    fn start() -> std::io::Result<Self> {
        Ok(Self {
            server: ipc::Server::bind()?,
            client: None,
            session: None,
            hold: None,
            logged_missing: false,
        })
    }

    /// Takes a queued HexInput connection. A send failure drops it so the
    /// next dictation can find it again after HexInput reconnects.
    fn client(&mut self) -> Option<&mut Connection> {
        if self.client.is_none()
            && let Ok(Some(connection)) = self.server.accept()
        {
            self.client = Some(connection);
            self.logged_missing = false;
        }
        self.client.as_mut()
    }

    fn drop_client(&mut self) {
        self.client = None;
    }

    fn send(&mut self, message: Message) {
        let Some(client) = self.client() else {
            self.log_missing();
            return;
        };
        if client.send(&message).is_err() {
            self.drop_client();
        }
    }

    fn log_missing(&mut self) {
        if !self.logged_missing {
            self.logged_missing = true;
            tracing::info!(
                "Hex's input method isn't reachable; dictations paste normally. Set it up \
                 from Labs › Live typing (Set up Hex — Russian and Hex — English), then \
                 log out and in if System Settings › Keyboard › Input Sources doesn't list \
                 them yet"
            );
        }
    }

    fn begin(&mut self, id: u64) {
        self.clear_preedit();
        self.end();
        // A password field or the login window owns the keyboard: leave it
        // alone and let the finish paste (nothing shows while it is held).
        if ipc::secure_input_active() {
            tracing::debug!("secure input is active; this dictation pastes");
            return;
        }
        match ipc::begin_session() {
            Ok(hold) => {
                self.hold = Some(hold);
                self.session = Some(Bound { id, shown: false });
                self.send(message("begin", id, None));
            }
            Err(ipc::NoMode::NotEnabled) => self.log_missing(),
            Err(ipc::NoMode::Refused) => {
                tracing::debug!(
                    "macOS would not switch to Hex's input method; this dictation pastes"
                );
            }
        }
    }

    fn preedit(&mut self, id: u64, text: &str) {
        if !self
            .session
            .as_ref()
            .is_some_and(|session| session.id == id)
        {
            return;
        }
        self.send(message("preedit", id, Some(text)));
        if let Some(session) = &mut self.session {
            session.shown = true;
        }
    }

    fn finish(&mut self, id: u64, text: &str, claim: &AtomicU8, reply: &SyncSender<bool>) {
        if !self
            .session
            .as_ref()
            .is_some_and(|session| session.id == id)
        {
            let _ = reply.send(false);
            return;
        }
        let commit = commits_through_input_method(text);
        if commit && !owner_claims(claim) {
            // The caller gave up while its finish waited: clear, never
            // commit after its paste.
            self.clear_preedit();
            let _ = reply.send(false);
            self.end();
            return;
        }
        let mut landed = false;
        if commit {
            let sent = self
                .client()
                .is_some_and(|client| client.send(&message("commit", id, Some(text))).is_ok());
            if sent && let Some(client) = self.client.as_mut() {
                landed = match client.expect_ack(id, COMMIT_ACK) {
                    Ok(answer) => answer,
                    Err(_) => {
                        // The commit already left: HexInput may still land
                        // it, so this dictation never pastes over it.
                        self.drop_client();
                        true
                    }
                };
            } else {
                self.drop_client();
            }
        }
        if landed {
            if let Some(session) = &mut self.session {
                session.shown = false;
            }
            self.end();
            let _ = reply.send(true);
            return;
        }
        self.clear_preedit();
        let _ = reply.send(false);
        self.end();
    }

    fn cancel(&mut self, id: u64) {
        if !self
            .session
            .as_ref()
            .is_some_and(|session| session.id == id)
        {
            return;
        }
        self.clear_preedit();
        self.end();
    }

    /// Clears any preedit this capture left in the focused field.
    fn clear_preedit(&mut self) {
        let Some(id) = self
            .session
            .as_ref()
            .filter(|session| session.shown)
            .map(|session| session.id)
        else {
            return;
        };
        self.send(message("cancel", id, None));
        if let Some(session) = &mut self.session {
            session.shown = false;
        }
    }

    /// Releases the keyboard: ends the hold, which restores the real layout
    /// from before the dictation, never over a source the person chose
    /// themselves, and puts nothing back when a Hex mode was selected
    /// already — that one is the person's own keyboard and stays.
    fn end(&mut self) {
        self.session = None;
        if let Some(hold) = self.hold.take() {
            hold.restore();
        }
    }

    fn shutdown(&mut self) {
        self.clear_preedit();
        self.end();
    }
}

/// One protocol message to HexInput.
fn message<'a>(kind: &'a str, id: u64, text: Option<&'a str>) -> Message<'a> {
    Message {
        v: 1,
        t: kind,
        id,
        s: text,
    }
}

/// The single-line preedit for provisional words, or None when they are
/// blank. The protocol carries at most [`MAX_TEXT`] bytes of text, so longer
/// text is cut at a character boundary.
fn preedit_text(stable: &str, tentative: &str) -> Option<String> {
    let stable = stable.trim();
    let tentative = tentative.trim();
    let mut text = String::with_capacity(stable.len() + 1 + tentative.len());
    text.push_str(stable);
    if !stable.is_empty() && !tentative.is_empty() {
        text.push(' ');
    }
    text.push_str(tentative);
    if text.is_empty() {
        return None;
    }
    let end = char_boundary(&text, MAX_TEXT);
    text.truncate(end);
    Some(text)
}

/// Whether the final text is committed through the input method rather than
/// pasted: non-empty, one line, and within the protocol's message limit.
fn commits_through_input_method(text: &str) -> bool {
    !text.trim().is_empty()
        && text.len() <= MAX_TEXT
        && !text
            .chars()
            .any(|character| character == '\n' || character == '\r')
}

/// The largest index at or below `limit` that is a character boundary.
fn char_boundary(text: &str, limit: usize) -> usize {
    let mut end = limit.min(text.len());
    while !text.is_char_boundary(end) {
        end -= 1;
    }
    end
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn provisional_words_become_one_preedit_line() {
        assert_eq!(
            preedit_text(" so the plan", " for today").as_deref(),
            Some("so the plan for today")
        );
        assert_eq!(preedit_text("", " heute").as_deref(), Some("heute"));
        assert_eq!(preedit_text("done", "").as_deref(), Some("done"));
        assert_eq!(preedit_text("  ", " "), None);
    }

    #[test]
    fn a_preedit_stops_at_a_character_boundary() {
        let long = "a".repeat(MAX_TEXT + 10);
        assert_eq!(preedit_text(&long, "").unwrap().len(), MAX_TEXT);
        let text = format!("{}é", "a".repeat(MAX_TEXT - 1));
        let fitted = preedit_text(&text, "").unwrap();
        assert_eq!(fitted.len(), MAX_TEXT - 1);
        assert!(fitted.ends_with('a'));
    }

    #[test]
    fn only_one_line_text_within_the_limit_commits_through_the_input_method() {
        assert!(commits_through_input_method("hello"));
        assert!(commits_through_input_method(" a "));
        assert!(!commits_through_input_method(""));
        assert!(!commits_through_input_method("   "));
        assert!(!commits_through_input_method("two\nlines"));
        assert!(!commits_through_input_method("two\rlines"));
        assert!(commits_through_input_method(&"a".repeat(MAX_TEXT)));
        assert!(!commits_through_input_method(&"a".repeat(MAX_TEXT + 1)));
    }

    #[test]
    fn the_owner_wins_the_commit_before_queueing_it() {
        let claim = AtomicU8::new(PENDING);
        assert!(owner_claims(&claim));
        assert!(!caller_abandons(&claim));
        assert_eq!(claim.load(Ordering::Acquire), COMMITTING);
    }

    #[test]
    fn a_waiting_caller_wins_abandonment_before_the_owner_claims() {
        let claim = AtomicU8::new(PENDING);
        assert!(caller_abandons(&claim));
        assert!(!owner_claims(&claim));
        assert_eq!(claim.load(Ordering::Acquire), ABANDONED);
    }

    #[test]
    fn a_started_session_cancels_when_dropped() {
        let (live, commands) = LiveTyping::for_test();
        let mut session = Session::new(live, 7);
        session.start();
        assert!(matches!(commands.try_recv(), Ok(Command::Begin(7))));
        drop(session);
        assert!(matches!(commands.try_recv(), Ok(Command::Cancel(7))));
        assert!(commands.try_recv().is_err(), "one cancel");
    }

    #[test]
    fn a_session_that_never_started_sends_nothing() {
        let (live, commands) = LiveTyping::for_test();
        let session = Session::new(live.clone(), 8);
        session.preedit("never", "shown");
        assert!(live.preedit.lock().unwrap().is_none());
        drop(session);
        assert!(commands.try_recv().is_err());
    }

    #[test]
    fn finishing_a_session_never_sends_cancel() {
        let (live, commands) = LiveTyping::for_test();
        let mut session = Session::new(live, 9);
        session.start();
        assert!(matches!(commands.try_recv(), Ok(Command::Begin(9))));
        let responder = thread::spawn(move || {
            let Ok(Command::Finish { claim, reply, .. }) = commands.recv() else {
                panic!("a finish");
            };
            assert!(owner_claims(&claim));
            let _ = reply.send(true);
            commands
        });
        assert!(session.finish("hello"));
        let commands = responder.join().unwrap();
        assert!(commands.try_recv().is_err(), "finish replaced cancel");
    }

    #[test]
    fn a_full_control_queue_stops_new_sessions_but_not_old_ones() {
        let (live, commands) = LiveTyping::for_test();
        live.queued.store(CONTROL_QUEUE_LIMIT, Ordering::Release);
        live.begin(1);
        assert!(!live.is_accepting(), "an overfull queue stops new sessions");
        assert!(commands.try_recv().is_err(), "begin was not queued");
        live.cancel(2);
        assert!(
            matches!(commands.try_recv(), Ok(Command::Cancel(2))),
            "a begun session still cancels"
        );
    }

    #[test]
    fn a_stopped_owner_still_finishes_and_cancels_a_session_that_began() {
        let (live, commands) = LiveTyping::for_test();
        let mut cancel = Session::new(live.clone(), 7);
        cancel.start();
        let mut finish = Session::new(live.clone(), 8);
        finish.start();
        assert!(matches!(commands.try_recv(), Ok(Command::Begin(7))));
        assert!(matches!(commands.try_recv(), Ok(Command::Begin(8))));
        live.accepting.store(false, Ordering::Release);
        drop(cancel);
        assert!(matches!(commands.try_recv(), Ok(Command::Cancel(7))));
        let responder = thread::spawn(move || {
            let Ok(Command::Finish { claim, reply, .. }) = commands.recv() else {
                panic!("a finish");
            };
            assert!(owner_claims(&claim));
            let _ = reply.send(true);
        });
        assert!(finish.finish("hello"));
        responder.join().unwrap();
    }

    #[test]
    fn only_the_newest_preedit_waits_and_it_wakes_once() {
        let (live, commands) = LiveTyping::for_test();
        live.preedit(1, "so", "");
        live.preedit(1, "so the", " plan");
        assert!(matches!(commands.try_recv(), Ok(Command::Wake)));
        assert!(commands.try_recv().is_err(), "one wake");
        assert_eq!(take_preedit(&live.preedit), Some((1, "so the plan".into())));
        live.cancel(1);
        assert!(
            matches!(commands.try_recv(), Ok(Command::Cancel(1))),
            "a control command is never crowded out by preedits"
        );
    }
}
