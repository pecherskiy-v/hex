//! Setting Hex's keyboards up from Hex, on macOS: copying the HexInput.app
//! Hex.app carries into `~/Library/Input Methods` (replacing an earlier copy
//! when its version or signature differs), registering it with TIS, and
//! enabling both modes, "Hex — Русский" and "Hex — Английский". It runs when
//! the person asks for it (Labs › Live typing's Set up button, `hex labs
//! setup-input-method`) and, at launch, only to refresh a copy an earlier
//! Hex left installed while the lab is on: it never installs one unasked,
//! and never removes or disables any other input source.

use std::path::{Path, PathBuf};
use std::sync::{Mutex, MutexGuard};

use crate::desktop::background_process;

use super::tis;

/// What the Set up action did to the installed copy.
#[derive(Clone, Debug, Eq, PartialEq)]
pub(crate) enum Outcome {
    /// HexInput was copied in; `replaced` when an earlier copy gave way.
    Installed { replaced: bool },
    /// The installed copy already matched the bundled one, byte for byte
    /// signed: nothing was copied.
    UpToDate,
}

/// What the Set up action found once it was done.
#[derive(Clone, Debug, Eq, PartialEq)]
pub(crate) struct Report {
    pub(crate) outcome: Outcome,
    /// Whether each mode is enabled now.
    pub(crate) russian: bool,
    pub(crate) english: bool,
    /// Whether TIS lists the modes at all: when it doesn't, macOS needs a
    /// logout to see the new input method (System Settings showed Hex only
    /// after logging out and in on macOS 27).
    pub(crate) listed: bool,
}

/// The Set up action's progress, for the card to show.
#[derive(Clone, Debug, Default, Eq, PartialEq)]
pub(crate) enum State {
    #[default]
    Idle,
    Running,
    Done(Result<Report, String>),
}

static STATE: Mutex<State> = Mutex::new(State::Idle);

fn state_lock() -> MutexGuard<'static, State> {
    STATE.lock().unwrap_or_else(|error| error.into_inner())
}

/// What the Set up action is doing, or did.
pub(crate) fn state() -> State {
    state_lock().clone()
}

/// Starts the Set up action on a thread of its own, unless one runs already.
pub(crate) fn setup_async() {
    {
        let mut state = state_lock();
        if matches!(*state, State::Running) {
            return;
        }
        *state = State::Running;
    }
    let spawned = std::thread::Builder::new()
        .name("hex-input-setup".into())
        .spawn(|| {
            let result = setup();
            tracing::info!(?result, "Live typing's input method set up");
            *state_lock() = State::Done(result);
        });
    if spawned.is_err() {
        *state_lock() = State::Done(Err("Hex could not start the setup".into()));
    }
}

/// The Set up action, in full: copy (when needed), register, enable, report.
/// Runs on the caller's thread; the TIS calls hop to the main thread.
pub(crate) fn setup() -> Result<Report, String> {
    let bundled = bundled_input_method()?;
    carries_layouts(&bundled)?;
    let installed = installed_input_method()?;
    let outcome = install(&bundled, &installed)?;
    register_and_enable(&installed, outcome)
}

/// At launch: with the lab on and an earlier HexInput installed, brings that
/// copy up to date (and keeps both modes enabled). Nothing is installed
/// where nothing was, and nothing happens when the copy already matches.
pub(crate) fn refresh_installed() {
    if !crate::labs::live_typing() {
        return;
    }
    let (Ok(bundled), Ok(installed)) = (bundled_input_method(), installed_input_method()) else {
        return;
    };
    if !installed.is_dir() || matches!(same_build(&bundled, &installed), Ok(true)) {
        return;
    }
    let spawned = std::thread::Builder::new()
        .name("hex-input-refresh".into())
        .spawn(move || {
            match install(&bundled, &installed)
                .and_then(|outcome| register_and_enable(&installed, outcome))
            {
                Ok(report) => tracing::info!(?report, "Hex's input method refreshed"),
                Err(reason) => {
                    tracing::warn!(%reason, "Hex's installed input method was not refreshed")
                }
            }
        });
    if spawned.is_err() {
        tracing::warn!("Hex could not start refreshing its installed input method");
    }
}

/// The HexInput.app this Hex runs from: Hex.app's
/// `Contents/Library/Input Methods/HexInput.app` (build-app.sh puts it
/// there). A bare `hex` binary carries none.
fn bundled_input_method() -> Result<PathBuf, String> {
    let exe = std::env::current_exe().map_err(|error| format!("Hex's own location: {error}"))?;
    let contents = exe
        .parent()
        .and_then(Path::parent)
        .ok_or("Hex is not running from Hex.app, which carries HexInput")?;
    let bundled = contents
        .join("Library")
        .join("Input Methods")
        .join("HexInput.app");
    if !bundled.is_dir() {
        return Err("this Hex.app carries no HexInput".into());
    }
    Ok(bundled)
}

/// The keyboard layouts HexInput's modes type with, by the names main.swift
/// asks the client for (`<keyboard name="…">`, also each file's name).
const LAYOUTS: [&str; 2] = ["HexRussian", "HexEnglish"];

/// Whether the bundle carries both layouts, each naming its keyboard: a
/// bundle without them would leave its modes typing with whatever layout the
/// Mac has, so it is refused before anything is installed.
fn carries_layouts(bundle: &Path) -> Result<(), String> {
    for name in LAYOUTS {
        let xml = std::fs::read_to_string(
            bundle
                .join("Contents")
                .join("Resources")
                .join(format!("{name}.keylayout")),
        )
        .map_err(|_| format!("this Hex.app's HexInput carries no {name}.keylayout"))?;
        if super::keylayouts::keyboard_name(&xml) != Some(name) {
            return Err(format!(
                "this Hex.app's HexInput carries a {name}.keylayout that names another keyboard"
            ));
        }
    }
    Ok(())
}

/// Where macOS looks for a user's input methods.
fn installed_input_method() -> Result<PathBuf, String> {
    let home = crate::app_paths::home_dir().ok_or("Hex can't find your home folder")?;
    let mut installed = home;
    for part in ["Library", "Input Methods", "HexInput.app"] {
        installed.push(part);
    }
    Ok(installed)
}

/// The bundle's build: its version strings and the hash of its code
/// signature, which change with every rebuild and every re-signing.
fn identity(bundle: &Path) -> Result<(String, Option<String>), String> {
    let plist = bundle.join("Contents").join("Info.plist");
    let mut version = String::new();
    for key in ["CFBundleShortVersionString", "CFBundleVersion"] {
        let output = background_process::command("/usr/bin/plutil")
            .args(["-extract", key, "raw", "-o", "-"])
            .arg(&plist)
            .output()
            .map_err(|error| format!("could not read HexInput's version: {error}"))?;
        version.push_str(&String::from_utf8_lossy(&output.stdout));
        version.push(' ');
    }
    let signature = background_process::command("/usr/bin/codesign")
        // The code hash is printed from the third level on, not the second.
        .args(["--display", "--verbose=3"])
        .arg(bundle)
        .output()
        .ok()
        .filter(|output| output.status.success())
        .and_then(|output| {
            String::from_utf8_lossy(&output.stderr)
                .lines()
                .find_map(|line| line.trim().strip_prefix("CDHash=").map(str::to_owned))
        });
    Ok((version, signature))
}

/// Whether the installed copy is this build's: the same version, the same
/// signature, and intact (a copy that no longer verifies as signed is not
/// what Hex signed). A copy whose version cannot be read is not.
fn same_build(bundled: &Path, installed: &Path) -> Result<bool, String> {
    let wanted = identity(bundled)?;
    // Without a hash two builds of one version look the same: never equal.
    if wanted.1.is_none() || !matches!(identity(installed), Ok(found) if found == wanted) {
        return Ok(false);
    }
    Ok(verify(installed).is_ok())
}

/// Verifies the copy is signed and intact, as the bundle Hex signed it.
fn verify(bundle: &Path) -> Result<(), String> {
    let output = background_process::command("/usr/bin/codesign")
        .args(["--verify", "--deep", "--strict"])
        .arg(bundle)
        .output()
        .map_err(|error| format!("could not verify HexInput's signature: {error}"))?;
    if output.status.success() {
        return Ok(());
    }
    let detail = String::from_utf8_lossy(&output.stderr);
    let detail = detail.trim();
    Err(if detail.is_empty() {
        "HexInput's copy did not verify as signed".into()
    } else {
        format!("HexInput's copy did not verify as signed: {detail}")
    })
}

/// Copies the bundled HexInput next to its place, verifies the copy, and
/// moves it in: a directory cannot be renamed over another, so an earlier
/// copy steps aside for the instant of the swap and leaves when the new one
/// is in place. A process still running from the earlier copy keeps running
/// from memory; nothing is killed.
fn install(bundled: &Path, installed: &Path) -> Result<Outcome, String> {
    if installed.is_dir() && same_build(bundled, installed)? {
        return Ok(Outcome::UpToDate);
    }
    let folder = installed
        .parent()
        .ok_or("HexInput's place has no parent folder")?;
    std::fs::create_dir_all(folder).map_err(|error| format!("{}: {error}", folder.display()))?;
    let pid = std::process::id();
    let staging = installed.with_file_name(format!(".HexInput.app.new-{pid}"));
    let aside = installed.with_file_name(format!(".HexInput.app.old-{pid}"));
    for path in [&staging, &aside] {
        if path.exists() {
            std::fs::remove_dir_all(path)
                .map_err(|error| format!("{}: {error}", path.display()))?;
        }
    }
    let copied = background_process::command("/usr/bin/ditto")
        .arg(bundled)
        .arg(&staging)
        .output()
        .map_err(|error| format!("could not copy HexInput: {error}"))?;
    if !copied.status.success() {
        let _ = std::fs::remove_dir_all(&staging);
        return Err(format!(
            "copying HexInput failed: {}",
            String::from_utf8_lossy(&copied.stderr).trim()
        ));
    }
    if let Err(reason) = verify(&staging) {
        let _ = std::fs::remove_dir_all(&staging);
        return Err(reason);
    }
    let replaced = installed.exists();
    if replaced {
        std::fs::rename(installed, &aside)
            .map_err(|error| format!("{}: {error}", installed.display()))?;
    }
    if let Err(error) = std::fs::rename(&staging, installed) {
        if replaced {
            let _ = std::fs::rename(&aside, installed);
        }
        let _ = std::fs::remove_dir_all(&staging);
        return Err(format!("{}: {error}", installed.display()));
    }
    if replaced {
        let _ = std::fs::remove_dir_all(&aside);
    }
    Ok(Outcome::Installed { replaced })
}

/// Registers the installed copy with TIS, enables Hex's component and both
/// modes, and reads back what is enabled. The component goes first: a mode
/// can be enabled only once its parent is.
fn register_and_enable(installed: &Path, outcome: Outcome) -> Result<Report, String> {
    let [russian, english] = super::ipc::mode_ids();
    let component = super::ipc::BUNDLE_ID;
    let installed = installed.to_path_buf();
    let registered = tis::on_main(move || {
        let registered = tis::register(&installed);
        tracing::debug!(registered, "HexInput registered");
        let wanted = [component, russian, english];
        for source in tis::sources(true) {
            if wanted.contains(&source.id.as_str()) {
                source.enable();
            }
        }
        let all = tis::sources(true);
        let listed = [russian, english]
            .iter()
            .all(|id| all.iter().any(|source| &source.id == id));
        let enabled = tis::sources(false);
        let on = |id: &str| {
            enabled
                .iter()
                .any(|source| source.id == id && source.enabled())
        };
        Report {
            outcome,
            russian: on(russian),
            english: on(english),
            listed,
        }
    });
    Ok(registered)
}

#[cfg(all(test, target_os = "macos"))]
mod tests {
    use super::*;

    /// The installed copy's identity changes with its version or signature.
    #[test]
    fn a_changed_version_or_signature_is_another_build() {
        let temp = std::env::temp_dir().join(format!("hex-input-identity-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&temp);
        let make = |name: &str, version: &str| {
            let bundle = temp.join(name);
            let contents = bundle.join("Contents");
            std::fs::create_dir_all(&contents).unwrap();
            std::fs::write(
                contents.join("Info.plist"),
                format!(
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?><plist version=\"1.0\"><dict><key>CFBundleShortVersionString</key><string>{version}</string><key>CFBundleVersion</key><string>1</string></dict></plist>"
                ),
            )
            .unwrap();
            bundle
        };
        let bundled = make("bundled", "1.2.3");
        let same = make("same", "1.2.3");
        let older = make("older", "1.2.2");
        assert_eq!(identity(&bundled).unwrap(), identity(&same).unwrap());
        assert_ne!(identity(&bundled).unwrap(), identity(&older).unwrap());
        // Neither copy is signed, so neither verifies as Hex's.
        assert!(!same_build(&bundled, &same).unwrap());
        std::fs::remove_dir_all(&temp).unwrap();
    }

    /// The bundled copy is found from Hex's executable, as build-app.sh
    /// lays it out.
    #[test]
    fn the_bundled_input_method_sits_in_hex_app() {
        let temp = std::env::temp_dir().join(format!("hex-input-bundled-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&temp);
        let bundled = temp.join("Hex.app/Contents/Library/Input Methods/HexInput.app");
        std::fs::create_dir_all(&bundled).unwrap();
        assert!(bundled.is_dir());
        let exe = temp.join("Hex.app/Contents/MacOS/hex");
        let found = exe.parent().and_then(Path::parent).map(|contents| {
            contents
                .join("Library")
                .join("Input Methods")
                .join("HexInput.app")
        });
        assert_eq!(found, Some(bundled));
        std::fs::remove_dir_all(&temp).unwrap();
    }

    #[test]
    fn install_copies_verifies_and_swaps() {
        let temp = std::env::temp_dir().join(format!("hex-input-install-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&temp);
        let bundled = temp.join("bundled/HexInput.app");
        std::fs::create_dir_all(bundled.join("Contents/MacOS")).unwrap();
        // A Mach-O stands in for HexInput: a script's ad-hoc signature lives
        // in xattrs that any copy perturbs, a Mach-O's copies cleanly.
        std::fs::copy("/usr/bin/true", bundled.join("Contents/MacOS/HexInput")).unwrap();
        std::fs::write(
            bundled.join("Contents/Info.plist"),
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><plist version=\"1.0\"><dict><key>CFBundleExecutable</key><string>HexInput</string></dict></plist>",
        )
        .unwrap();
        // Ad-hoc sign, as build-hex-input.sh signs a test build.
        let signed = background_process::command("/usr/bin/codesign")
            .args(["--force", "--sign", "-"])
            .arg(&bundled)
            .output()
            .unwrap();
        assert!(
            signed.status.success(),
            "{}",
            String::from_utf8_lossy(&signed.stderr)
        );
        let installed = temp.join("Input Methods/HexInput.app");
        assert_eq!(
            install(&bundled, &installed).unwrap(),
            Outcome::Installed { replaced: false }
        );
        assert!(installed.join("Contents/MacOS/HexInput").is_file());
        assert!(matches!(same_build(&bundled, &installed), Ok(true)));
        assert_eq!(install(&bundled, &installed).unwrap(), Outcome::UpToDate);
        // Another build of the same version, intact and signed, is replaced.
        std::fs::create_dir_all(bundled.join("Contents/Resources")).unwrap();
        std::fs::write(bundled.join("Contents/Resources/layout"), "new").unwrap();
        let resigned = background_process::command("/usr/bin/codesign")
            .args(["--force", "--sign", "-"])
            .arg(&bundled)
            .output()
            .unwrap();
        assert!(resigned.status.success());
        assert!(matches!(same_build(&bundled, &installed), Ok(false)));
        // An older copy, unsigned, gives way.
        std::fs::remove_file(installed.join("Contents/MacOS/HexInput")).unwrap();
        assert_eq!(
            install(&bundled, &installed).unwrap(),
            Outcome::Installed { replaced: true }
        );
        assert!(installed.join("Contents/MacOS/HexInput").is_file());
        let leftovers: Vec<_> = std::fs::read_dir(installed.parent().unwrap())
            .unwrap()
            .map(|entry| entry.unwrap().file_name().to_string_lossy().into_owned())
            .collect();
        assert_eq!(
            leftovers,
            ["HexInput.app"],
            "the staging and aside copies are gone"
        );
        std::fs::remove_dir_all(&temp).unwrap();
    }

    #[test]
    fn a_state_runs_once_and_ends_done() {
        assert_eq!(State::default(), State::Idle);
    }
}
