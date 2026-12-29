//! `hex labs`: list the features, turn one on or off, and open its row.

use clap::Subcommand;
use color_eyre::Result;
use color_eyre::eyre::eyre;

use super::Feature;
use crate::app_settings::AppSettings;

impl Feature {
    /// Whether saved `settings` turn this on in this build, without applying
    /// them to this process's switches (`labs::apply`). A read-only command
    /// that never loads settings reads the saved file this way instead; the
    /// reader has already enforced any managed lock, and it is checked here
    /// as `encode` does.
    pub fn saved_on(self, settings: &AppSettings) -> bool {
        self.enabled_under(settings, crate::policy::Policy::current())
    }
}

#[derive(Debug, Subcommand)]
pub enum LabsCommand {
    /// List every Labs feature and whether it is on (the default).
    List,
    /// Turn a Labs feature on.
    On { feature: String },
    /// Turn a Labs feature off.
    Off { feature: String },
    /// Print the link that opens Hex's Labs page at a feature's row (macOS).
    #[cfg(target_os = "macos")]
    Link { feature: String },
    /// Copy Hex's keyboards (HexInput) into ~/Library/Input Methods, register
    /// them, and enable Hex — Русский and Hex — Английский (macOS; Labs ›
    /// Live typing). Never touches another input source.
    #[cfg(target_os = "macos")]
    SetupInputMethod,
}

/// `hex labs`: edits `settings.json`; a running Hex applies most changes
/// when it next starts.
pub fn run(command: Option<&LabsCommand>) -> Result<()> {
    #[cfg(target_os = "macos")]
    if let Some(LabsCommand::SetupInputMethod) = command {
        return setup_input_method();
    }
    #[cfg(target_os = "macos")]
    if let Some(LabsCommand::Link { feature }) = command {
        println!(
            "{}",
            crate::rune_ui::deep_link::labs_link(
                crate::rune_ui::deep_link::scheme(),
                resolve(feature, Feature::shipped)?
            )
        );
        return Ok(());
    }
    // Listing, or handing the change to a running Hex, never writes the file.
    let settings = AppSettings::read()?;
    let (name, on) = match command {
        None | Some(LabsCommand::List) => {
            print!("{}", list(&settings, live_typing_note));
            return Ok(());
        }
        #[cfg(target_os = "macos")]
        Some(LabsCommand::Link { .. } | LabsCommand::SetupInputMethod) => {
            unreachable!("handled above")
        }
        Some(LabsCommand::On { feature }) => (feature, true),
        Some(LabsCommand::Off { feature }) => (feature, false),
    };
    if let Some((_, note)) = GRADUATED.iter().find(|(graduated, _)| *graduated == name) {
        println!("{note}");
        return Ok(());
    }
    let feature = resolve(name, Feature::shipped)?;
    if feature == Feature::UnifiedCapture && feature.card_owner() == Feature::Screenshots {
        println!(
            "Unified capture is built into Screenshots in dev builds. Use `hex labs on screenshots` or `hex labs off screenshots`."
        );
        return Ok(());
    }
    if let Some(lock) = feature.managed() {
        return Err(eyre!(lock.refusal()));
    }
    if feature == Feature::VoiceFilter
        && !on
        && crate::audio::hex_microphone::driver_bundle_installed()
    {
        return Err(eyre!(
            "voice-filter stays on while the Hex Microphone driver is installed; uninstall the driver in its pane to turn it off"
        ));
    }
    if !on && let Some(why) = feature.off_refusal(&settings) {
        return Err(eyre!(why));
    }
    let state = if on { "on" } else { "off" };
    // A running Hex saves and applies it at once, as its Labs row would.
    if let Some(reply) = crate::control::cli::set_in_running_hex(
        feature.settings_key(),
        if on { "true" } else { "false" },
    ) {
        return match reply {
            crate::control::ControlReply::Error { message, .. } => Err(eyre!("{message}")),
            _ => {
                println!("Turned {} {state}.", feature.name());
                announce_note(feature, on);
                Ok(())
            }
        };
    }
    let mut settings = AppSettings::load()?;
    if feature.on(&settings) == on {
        println!("{} is already {state}.", feature.name());
        announce_note(feature, on);
        return Ok(());
    }
    let base = settings.clone();
    feature.set(&mut settings, on);
    base.update(&settings)?;
    println!("Turned {} {state}.", feature.name());
    announce_note(feature, on);
    Ok(())
}

/// Says why a lab just turned on can't work in this session (Labs › Live
/// typing on a compositor that offers no input method).
fn announce_note(feature: Feature, on: bool) {
    if on
        && feature == Feature::LiveTyping
        && feature.managed().is_none()
        && let Some(note) = live_typing_note()
    {
        println!("Note: {note}.");
    }
}

/// Why Labs › Live typing can't work here: on Linux, a Wayland compositor
/// that offers no input method Hex can use (GNOME); on macOS, Hex's own
/// input method not yet added to Input Sources. `None` when it can work.
#[cfg(target_os = "linux")]
fn live_typing_note() -> Option<&'static str> {
    if !crate::linux::session::LinuxSession::detect().is_wayland() {
        return None;
    }
    (!crate::linux::paste::wayland_offers("zwp_input_method_manager_v2")).then_some(
        "This desktop doesn't offer the input method Live typing needs (GNOME doesn't), so dictations paste normally",
    )
}

#[cfg(target_os = "macos")]
fn live_typing_note() -> Option<&'static str> {
    (!crate::macos_live_typing::input_method_enabled()).then_some(
        "Hex — Русский and Hex — Английский aren't added, so dictations paste normally; run `hex labs setup-input-method` (or Set up on the Live typing card in Hex), then add them from the Russian and the English lists under System Settings › Keyboard › Input Sources if macOS doesn't list them until you log out and in",
    )
}

/// `hex labs setup-input-method`: installs Hex's keyboards and says what is
/// enabled afterwards. The TIS calls run here, on the main thread `hex labs`
/// runs on. Exit 1 when it could not.
#[cfg(target_os = "macos")]
fn setup_input_method() -> Result<()> {
    let report = crate::macos_live_typing::setup().map_err(|reason| eyre!("{reason}"))?;
    println!("{}", setup_summary(&report));
    Ok(())
}

/// What a finished Set up says, in English (the CLI's one language).
#[cfg(target_os = "macos")]
pub(crate) fn setup_summary(report: &crate::macos_live_typing::Report) -> String {
    use crate::macos_live_typing::Outcome;
    let modes = |report: &crate::macos_live_typing::Report| {
        let mut on = Vec::new();
        if report.russian {
            on.push("Hex — Русский");
        }
        if report.english {
            on.push("Hex — Английский");
        }
        if on.len() == 2 {
            "both are on".to_owned()
        } else if let [only] = on.as_slice() {
            format!("only {only} is on")
        } else {
            "neither is on".to_owned()
        }
    };
    let mut lines = Vec::new();
    match report.outcome {
        Outcome::Installed { replaced: true } => lines.push(
            "Replaced the earlier HexInput in ~/Library/Input Methods with this Hex's.".to_owned(),
        ),
        Outcome::Installed { replaced: false } => {
            lines.push("Installed HexInput into ~/Library/Input Methods.".to_owned())
        }
        Outcome::UpToDate => {
            lines.push("HexInput in ~/Library/Input Methods is up to date.".to_owned())
        }
    }
    lines.push(format!("Enabled: {}.", modes(report)));
    if !report.listed {
        lines.push(
            "macOS doesn't list Hex yet: log out and in, then add Hex — Русский from the Russian list and Hex — Английский from the English list under System Settings › Keyboard › Input Sources.".to_owned(),
        );
    } else if !(report.russian && report.english) {
        lines.push(
            "Add Hex — Русский from the Russian list and Hex — Английский from the English list under System Settings › Keyboard › Input Sources.".to_owned(),
        );
    }
    lines.push(
        "To switch between them with Caps Lock, turn on \"Use the Caps Lock key to switch to and from …\" under System Settings › Keyboard › Input Sources › Edit….".to_owned(),
    );
    lines.join("\n")
}

#[cfg(not(any(target_os = "linux", target_os = "macos")))]
fn live_typing_note() -> Option<&'static str> {
    None
}

/// The feature `name` names, if this OS has it and `reaches` admits it.
/// Features that left Labs: `hex labs` still knows their names.
const GRADUATED: [(&str, &str); 42] = [
    (
        "meetings",
        "meetings graduated: turn on Meetings in the Meetings pane, or hex settings set meetings.enabled true",
    ),
    (
        "custom-models",
        "custom-models graduated: adding a model file and models found on this computer are always on now",
    ),
    (
        "meeting-platform-icons",
        "meeting-platform-icons graduated: the Meetings list always shows each recording's call app icon now",
    ),
    (
        "transcribe-files",
        "transcribe-files graduated: hex transcribe <file> is always available now",
    ),
    (
        "restore-shortcut-default",
        "restore-shortcut-default graduated: Paste last dictation's shortcut always offers Reset when it isn't the default now",
    ),
    (
        "follow-live-transcript",
        "follow-live-transcript graduated: a recording meeting's transcript always follows the newest line now",
    ),
    (
        "more-call-apps",
        "more-call-apps graduated: Hex always offers to record calls in every call app and website it knows now",
    ),
    (
        "meeting-notes-vocabulary",
        "meeting-notes-vocabulary graduated: meeting titles and summaries always read your vocabulary now",
    ),
    (
        "meeting-finished-event",
        "meeting-finished-event graduated: the local API's GET /meetings/events is always available now",
    ),
    (
        "subtitle-export",
        "subtitle-export graduated: hex meetings show --srt and --vtt are always available now",
    ),
    (
        "movable-meeting-capsules",
        "movable-meeting-capsules graduated: every meeting capsule can be thrown to another corner now",
    ),
    (
        "expire-meeting-audio",
        "expire-meeting-audio moved: set Keep audio in Meetings › Settings › After a meeting, or hex settings set meetings.audio_retention",
    ),
    (
        "stop-when-call-ends",
        "stop-when-call-ends moved: turn on Stop when the call ends in Meetings › Settings › Calls, or hex settings set meetings.stop_when_call_ends true",
    ),
    (
        "meeting-descriptive-filenames",
        "meeting-descriptive-filenames moved: turn on Descriptive meeting file names in Meetings › Settings › Export, or hex settings set meetings.export.descriptive_filenames true",
    ),
    (
        "meeting-notes-file",
        "meeting-notes-file moved: turn on Separate notes file in Meetings › Settings › Export, or hex settings set meetings.export.notes_file true",
    ),
    (
        "yearly-stats",
        "yearly-stats moved: turn on Dictation stats in Settings › Labs, or hex labs on history-stats (it includes the year heatmap and all-time totals now)",
    ),
    (
        "shell-completions",
        "shell-completions graduated: hex completions <shell> always prints a completion script",
    ),
    (
        "print-start",
        "print-start graduated: hex dictation start --print works on macOS without a switch",
    ),
    (
        "vocabulary-biasing",
        "vocabulary-biasing graduated: Parakeet uses your vocabulary unless the boost is Off",
    ),
    (
        "history-multi-select",
        "history-multi-select graduated: select, copy, or delete several dictations in History",
    ),
    (
        "picker-active-first",
        "picker-active-first graduated: the speech model in use comes first in the picker",
    ),
    (
        "release-notes-link",
        "release-notes-link graduated: select the version in the sidebar to read a published build's notes",
    ),
    (
        "app-model-switching",
        "app-model-switching left Labs: saved mode choices and the existing opt-in still work",
    ),
    (
        "quit-closes-window",
        "quit-closes-window was removed: ⌘Q quits Hex",
    ),
    (
        "api-browser-access",
        "api-browser-access was removed: the local API no longer allows cross-origin browser requests",
    ),
    (
        "dictate-while-annotating",
        "dictate-while-annotating graduated: the dictation shortcut always dictates while an Annotate capture records now",
    ),
    (
        "playground",
        "playground was removed: use `hex app -- --list-scenes` and `--snap` for headless scene renders",
    ),
    (
        "clean-up-what-i-say",
        "clean-up-what-i-say graduated: Clean up what I say is on by default in Output, or hex settings set clean_up_what_i_say false",
    ),
    (
        "clean-up-what-i-say-v2",
        "clean-up-what-i-say-v2 graduated: Clean up what I say is on by default in Output, or hex settings set clean_up_what_i_say false",
    ),
    (
        "screen-vocabulary",
        "screen-vocabulary graduated: Words on screen is on by default in General › Advanced › Dictation on macOS, or hex settings set screen_vocabulary false",
    ),
    (
        "learn-from-corrections",
        "learn-from-corrections graduated: Learn from corrections is on by default in General › Advanced › Dictation on macOS, or hex settings set learn_from_corrections false",
    ),
    (
        "speaker-names",
        "speaker-names graduated: Speaker names is on by default in Meetings › Settings on macOS and Windows, or hex settings set meetings.speaker_names false",
    ),
    (
        "live-chapters",
        "live-chapters graduated: Live chapters is on by default in Meetings › Settings, or hex settings set meetings.live_chapters false",
    ),
    (
        "transcript-edits",
        "transcript-edits graduated: Select lines is always available on finished transcripts in Meetings now",
    ),
    (
        "meeting-import",
        "meeting-import graduated: Import audio… is always available in Meetings on macOS now",
    ),
    (
        "failure-notices",
        "failure-notices graduated: Failure notices are always on now, and a failed dictation says why beside the HUD",
    ),
    (
        "confirm-long-cancels",
        "confirm-long-cancels graduated: once a dictation has recorded for 5 seconds, cancelling takes two presses",
    ),
    (
        "meeting-indicator-display",
        "meeting-indicator-display graduated: a meeting capsule can be thrown to any display on macOS and Windows",
    ),
    (
        "calendar-select-all",
        "calendar-select-all graduated: Select all and Deselect all are in the Calendars menu in Meetings › Settings on macOS",
    ),
    (
        "paste-last-picker",
        "paste-last-picker graduated: on macOS, tap Paste Last for the newest dictation or annotation, or hold it to pick another",
    ),
    (
        "sidebar-search",
        "sidebar-search moved into new-settings-window: turn on New settings window, or hex labs on new-settings-window",
    ),
    (
        "settings-rows",
        "settings-rows is called new-settings-window now: hex labs on new-settings-window",
    ),
];

pub(super) fn resolve(name: &str, reaches: impl Fn(Feature) -> bool + Copy) -> Result<Feature> {
    if let Some((_, note)) = GRADUATED.iter().find(|(graduated, _)| *graduated == name) {
        return Err(eyre!("{note}"));
    }
    Feature::from_name(name)
        .filter(|feature| feature.on_this_os() && reaches(*feature))
        .ok_or_else(|| {
            eyre!(
                "unknown Labs feature {name:?}; this Hex has: {}",
                Feature::available_where(reaches)
                    .filter(|feature| feature.card_owner() == *feature)
                    .map(Feature::name)
                    .collect::<Vec<_>>()
                    .join(", ")
            )
        })
}

/// The table `hex labs` prints. `live_typing_note` is read before the rows
/// on the caller's thread: on macOS it asks the input sources, which answer
/// only on the main thread, where `hex labs` runs.
fn list(settings: &AppSettings, live_typing_note: impl FnOnce() -> Option<&'static str>) -> String {
    let cards = || Feature::available().filter(|feature| feature.card_owner() == *feature);
    let width = cards()
        .map(|feature| feature.name().len())
        .max()
        .unwrap_or_default();
    let note = cards()
        .any(|feature| feature == Feature::LiveTyping && feature.managed().is_none())
        .then(live_typing_note)
        .flatten()
        .map(|note| format!(" ({note})"))
        .unwrap_or_default();
    let mut out = String::new();
    for feature in cards() {
        let on = feature.on(settings)
            || (feature == Feature::VoiceFilter
                && crate::audio::hex_microphone::driver_bundle_installed());
        out.push_str(&format!(
            "{:<width$}  {:<7}  {:<8}  {}{note} (hex settings {})\n",
            feature.name(),
            if feature.managed().is_some() {
                "managed"
            } else if on {
                "on"
            } else {
                "off"
            },
            feature.audience().name(),
            if feature == Feature::Screenshots && Feature::UnifiedCapture.card_owner() == feature {
                "Use unified capture for screenshots and recordings. Set labs.screenshot_auto_close to close cards after five seconds"
            } else {
                feature.description()
            },
            feature.settings_key(),
        ));
    }
    out
}

/// `hex experiments …`, from before Labs.
pub fn run_retired_experiments() -> Result<()> {
    println!("Experiments are now Labs: hex labs, hex labs on|off <feature>");
    Ok(())
}

#[cfg(target_os = "macos")]
#[test]
fn only_dev_lists_screenshot_controls_as_one_lab() {
    let settings = AppSettings::default();
    // A test thread isn't the main thread the Live typing note is read on.
    let dev = list(&settings, || None);
    let _stable = crate::dev_build::pretend_stable();
    let stable = list(&settings, || None);
    for feature in [
        Feature::Screenshots,
        Feature::UnifiedCapture,
        Feature::ScreenshotAutoClose,
    ] {
        let listed = |text: &str| {
            text.lines()
                .any(|line| line.split_whitespace().next() == Some(feature.name()))
        };
        assert!(listed(&stable), "{}", feature.name());
        assert_eq!(listed(&dev), feature == Feature::Screenshots);
    }
}
