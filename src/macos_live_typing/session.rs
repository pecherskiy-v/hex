//! Live typing's owner thread and one capture's session over it: the same
//! bounded shape the Linux listener uses, with the Wayland preedit replaced
//! by ordinary key presses in the focused field ([`super::typist`]).
//!
//! The owner notes the focused field as a capture begins, types each newest
//! partial there, and turns the words into the final text at the end. A
//! Finish uses one shared claim so a caller that gives up never pastes over
//! text the owner is typing; control commands are capped at
//! [`CONTROL_QUEUE_LIMIT`] outstanding, past which the owner is treated as
//! inert. A session that can't type is inert, and its dictation pastes.

use std::sync::atomic::{AtomicBool, AtomicU8, AtomicUsize, Ordering};
use std::sync::mpsc::{self, Receiver, RecvTimeoutError, Sender, SyncSender};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::thread;
use std::time::Duration;

use crate::accessibility::paste_target::PasteTarget;
use crate::continuation::{Continuation, InputActivity};

use super::typist::{Field, Typist};

/// How long Finish waits for the owner's decision.
const FINISH_TIMEOUT: Duration = Duration::from_millis(1_000);
/// How long a caller waits once the owner has won the commit, so it never
/// pastes over it.
const COMMIT_WAIT: Duration = Duration::from_millis(1_500);
/// How long a caller that won the abandonment waits for the preedit to clear
/// before pasting.
const CLEAR_WAIT: Duration = Duration::from_millis(250);
/// Control commands allowed while the owner has not taken one. Past this the
/// owner is treated as inert rather than growing memory unboundedly.
const CONTROL_QUEUE_LIMIT: usize = 64;
/// The pause before the field is read again while its app catches up.
const READ_GAP: Duration = Duration::from_millis(25);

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
        joinable: bool,
        claim: Arc<AtomicU8>,
        reply: SyncSender<Option<String>>,
    },
    Cancel(u64),
    Wake,
}

/// One capture's typing. It starts at the hold threshold
/// (or the Toggle press), and dropping it without `finish` deletes
/// the typed words: every failed job and dropped queue entry ends here.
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

    /// Begins the session in the focused field. Callers start it at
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

    /// Turns the typed words into `text` and returns what the field now
    /// holds of this dictation; `None` means the caller pastes as usual.
    /// `joinable` is whether it may continue the dictation before it.
    pub(crate) fn finish(mut self, text: &str, joinable: bool) -> Option<String> {
        self.committed = true;
        if !self.started {
            return None;
        }
        self.live.finish(self.id, text, joinable)
    }

    /// Deletes the typed words now, when the caller needs it gone before a paste.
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
    /// Starts the owner thread; both flags turn false if it cannot.
    /// `activity` says when the person typed or clicked.
    pub(crate) fn start(activity: InputActivity) -> Arc<Self> {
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
                move || {
                    let _alive = Alive(connected, accepting);
                    run(receiver, preedit, wake, queued, Owner::new(activity));
                }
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

    /// Has the owner turn the typed words into `text`. `None` means the
    /// caller pastes as usual.
    fn finish(&self, id: u64, text: &str, joinable: bool) -> Option<String> {
        clear_slot(&self.preedit, id);
        let claim = Arc::new(AtomicU8::new(PENDING));
        let (reply, answer) = mpsc::sync_channel(1);
        if !self.send_control(Command::Finish {
            id,
            text: text.to_owned(),
            joinable,
            claim: claim.clone(),
            reply,
        }) {
            return None;
        }
        match answer.recv_timeout(FINISH_TIMEOUT) {
            Ok(inserted) => inserted,
            Err(RecvTimeoutError::Disconnected) => None,
            Err(RecvTimeoutError::Timeout) => {
                if caller_abandons(&claim) {
                    // The owner did not decide in time: wait briefly so the
                    // typed words are gone before this caller pastes.
                    answer.recv_timeout(CLEAR_WAIT).unwrap_or(None)
                } else {
                    // The owner is typing the text: never paste over it.
                    answer
                        .recv_timeout(COMMIT_WAIT)
                        .unwrap_or_else(|_| Some(text.to_owned()))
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
    queued: Arc<AtomicUsize>,
    mut owner: Owner,
) {
    while let Ok(command) = commands.recv() {
        match command {
            Command::Begin(id) => {
                queued.fetch_sub(1, Ordering::AcqRel);
                owner.begin(id);
            }
            Command::Finish {
                id,
                text,
                joinable,
                claim,
                reply,
            } => {
                let _ = reply.send(owner.finish(id, &text, joinable, &claim));
            }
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
    owner.end();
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

/// The field that had the keyboard when the capture began, edited with key
/// presses.
struct FocusedField {
    pid: i32,
    target: PasteTarget,
    activity: InputActivity,
}

impl Field for FocusedField {
    fn focused(&self) -> bool {
        crate::dictation::context::frontmost_pid() == Some(self.pid) && self.target.unchanged()
    }

    fn revision(&self) -> u64 {
        self.activity.revision()
    }

    fn before_cursor(&self, units: usize) -> Option<String> {
        crate::accessibility::text_before_caret(self.pid, units)
    }

    fn wait(&self) {
        thread::sleep(READ_GAP);
    }

    fn edit(&mut self, deletes: usize, text: &str) -> bool {
        match crate::keyboard::retype(deletes, text) {
            Ok(()) => true,
            Err(error) => {
                tracing::warn!(%error, "live typing could not type");
                false
            }
        }
    }
}

/// One capture as the owner sees it: which id owns the field, and how its
/// words follow the text already there.
struct Bound {
    id: u64,
    typist: Typist<FocusedField>,
    /// The input session the capture began in, for joining the dictation
    /// before it.
    revision: u64,
    /// The character before the cursor when it began (Labs › Smart spacing).
    previous: Option<char>,
}

struct Owner {
    activity: InputActivity,
    session: Option<Bound>,
    continuation: Continuation,
}

impl Owner {
    fn new(activity: InputActivity) -> Self {
        Self {
            activity,
            session: None,
            continuation: Continuation::default(),
        }
    }

    fn begin(&mut self, id: u64) {
        self.end();
        if let Err(reason) = self.start(id) {
            tracing::info!(reason, "live typing sits this dictation out; it pastes");
        }
    }

    fn start(&mut self, id: u64) -> Result<(), &'static str> {
        if super::tis::secure_input_active() {
            return Err("a password field has the keyboard");
        }
        if crate::paste::ensure_keystroke_access().is_err() {
            return Err("macOS hasn't allowed Hex to type");
        }
        if crate::paste::remote_desktop_client_in_front() {
            return Err("a remote desktop is in front");
        }
        let field = crate::dictation::context::frontmost_pid()
            .and_then(|pid| {
                Some(FocusedField {
                    pid,
                    target: PasteTarget::capture(pid)?,
                    activity: self.activity.clone(),
                })
            })
            .ok_or("no other app has the keyboard")?;
        // A watch still reading an earlier paste may only learn from text
        // taken before these words.
        crate::paste::note_paste();
        self.session = Some(Bound {
            id,
            revision: self.activity.revision(),
            previous: crate::labs::smart_spacing()
                .then(|| crate::accessibility::char_before_caret(field.pid))
                .flatten(),
            typist: Typist::new(field),
        });
        Ok(())
    }

    fn preedit(&mut self, id: u64, text: &str) {
        let Some(bound) = self.session.as_mut().filter(|bound| bound.id == id) else {
            return;
        };
        let text = fitted(&self.continuation, bound, text, true);
        bound.typist.show(&text);
    }

    fn finish(&mut self, id: u64, text: &str, joinable: bool, claim: &AtomicU8) -> Option<String> {
        let bound = self.session.as_mut().filter(|bound| bound.id == id)?;
        // The caller gave up while its finish waited: delete, never type
        // after its paste.
        let typed = (stays_typed(text) && owner_claims(claim))
            .then(|| fitted(&self.continuation, bound, text, joinable))
            .filter(|text| bound.typist.show(text));
        match &typed {
            Some(text) => {
                let revision = bound.revision;
                self.session = None;
                self.continuation.record(revision, joinable, text.clone());
            }
            None => {
                tracing::info!("live typing could not finish this dictation; it pastes");
                self.end();
                self.continuation.clear();
            }
        }
        typed
    }

    fn cancel(&mut self, id: u64) {
        if self.session.as_ref().is_some_and(|bound| bound.id == id) {
            self.end();
        }
    }

    /// Ends the session and deletes what it typed.
    fn end(&mut self) {
        if let Some(mut bound) = self.session.take() {
            bound.typist.show("");
        }
    }
}

/// `text` as a paste would insert it here: joined onto the dictation just
/// before it, or spaced from the character before the cursor.
fn fitted(continuation: &Continuation, bound: &Bound, text: &str, joinable: bool) -> String {
    continuation
        .join(bound.revision, joinable, text)
        .unwrap_or_else(|| match bound.previous {
            Some(previous) => crate::paste::spaced_after(previous, text),
            None => text.to_owned(),
        })
}

/// The provisional words on one line, or None when they are blank.
fn preedit_text(stable: &str, tentative: &str) -> Option<String> {
    let stable = stable.trim();
    let tentative = tentative.trim();
    let mut text = String::with_capacity(stable.len() + 1 + tentative.len());
    text.push_str(stable);
    if !stable.is_empty() && !tentative.is_empty() {
        text.push(' ');
    }
    text.push_str(tentative);
    // A typed line break could send the message.
    let text = text.replace(['\r', '\n'], " ");
    (!text.is_empty()).then_some(text)
}

/// Whether the final text stays typed rather than pasted: a line break goes
/// through the clipboard, as typing one could send the message.
fn stays_typed(text: &str) -> bool {
    !text.trim().is_empty() && !text.contains(['\r', '\n'])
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
    fn a_line_break_is_never_typed() {
        assert_eq!(preedit_text("one\ntwo", "").as_deref(), Some("one two"));
        assert!(stays_typed("hello"));
        assert!(!stays_typed("   "));
        assert!(!stays_typed("two\nlines"));
        assert!(!stays_typed("two\rlines"));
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
            let _ = reply.send(Some("hello".into()));
            commands
        });
        assert_eq!(session.finish("hello", true).as_deref(), Some("hello"));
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
            let _ = reply.send(Some("hello".into()));
        });
        assert_eq!(finish.finish("hello", true).as_deref(), Some("hello"));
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
