//! Hex's two keyboard layouts on macOS, "Русская — HexRU" and
//! "Английская — HexRU": ordinary layouts, so macOS itself shows their menu
//! bar icons, switches them with Caps Lock, and counts the English one as
//! the Latin layout it needs. Set up (the button in Labs › Live typing, or
//! `hex labs setup-keyboards`) copies their bundle from Hex.app into
//! `~/Library/Keyboard Layouts`; the person adds them in System Settings,
//! since macOS lets no app turn on a third-party layout. It runs only when
//! asked, and an identical copy is left alone: replacing the files of the
//! selected layout makes macOS fall back to one of its own.

use std::path::{Path, PathBuf};
use std::sync::{Mutex, MutexGuard};

use crate::desktop::background_process;

use super::tis;

/// What Set up found once the layouts were in place.
#[derive(Clone, Debug, Eq, PartialEq)]
pub(crate) struct Report {
    /// Whether each layout is turned on in System Settings.
    pub(crate) russian: bool,
    pub(crate) english: bool,
    /// Whether macOS offers both; a new layout can need a logout first.
    pub(crate) listed: bool,
}

/// Set up's progress, for the card to show.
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

pub(crate) fn state() -> State {
    state_lock().clone()
}

/// Starts Set up on a thread of its own, unless one runs already.
pub(crate) fn setup_async() {
    {
        let mut state = state_lock();
        if matches!(*state, State::Running) {
            return;
        }
        *state = State::Running;
    }
    let spawned = std::thread::Builder::new()
        .name("hex-keyboards-setup".into())
        .spawn(|| {
            let result = setup();
            tracing::info!(?result, "Hex's keyboards set up");
            *state_lock() = State::Done(result);
        });
    if spawned.is_err() {
        *state_lock() = State::Done(Err("Hex could not start the setup".into()));
    }
}

/// Copies the layouts in when they differ, and reports what macOS lists.
/// The TIS calls hop to the main thread.
pub(crate) fn setup() -> Result<Report, String> {
    let installed = installed_bundle()?;
    install(&bundled_bundle()?, &installed)?;
    let ids = layout_ids(crate::app_paths::is_macos_test_build());
    Ok(tis::on_main(move || {
        let registered = tis::register(&installed);
        tracing::debug!(registered, "Hex's keyboards registered");
        let all = tis::source_ids(true);
        let on = tis::source_ids(false);
        Report {
            russian: on.contains(&ids[0]),
            english: on.contains(&ids[1]),
            listed: ids.iter().all(|id| all.contains(id)),
        }
    }))
}

/// The layouts' input source IDs, Russian first. The test build's differ so
/// both builds' layouts can be installed (scripts/build-app.sh).
fn layout_ids(test_build: bool) -> [String; 2] {
    let bundle = if test_build { "HexTest" } else { "Hex" };
    ["russian", "english"].map(|layout| format!("anomaly.keyboardlayout.{bundle}.{layout}"))
}

/// The layouts this Hex.app carries; a bare `hex` binary has none.
fn bundled_bundle() -> Result<PathBuf, String> {
    let exe = std::env::current_exe().map_err(|error| format!("Hex's own location: {error}"))?;
    exe.parent()
        .and_then(Path::parent)
        .map(|contents| contents.join("Resources/Keyboard Layouts/Hex.bundle"))
        .filter(|bundle| bundle.is_dir())
        .ok_or_else(|| "this Hex carries no keyboards".into())
}

fn installed_bundle() -> Result<PathBuf, String> {
    let name = if crate::app_paths::is_macos_test_build() {
        "Hex Test.bundle"
    } else {
        "Hex.bundle"
    };
    Ok(crate::app_paths::home_dir()
        .ok_or("Hex can't find your home folder")?
        .join("Library/Keyboard Layouts")
        .join(name))
}

/// Copies `bundled` next to its place and swaps it in, unless the installed
/// copy is already identical. Says whether it copied.
fn install(bundled: &Path, installed: &Path) -> Result<bool, String> {
    if same_files(bundled, installed) {
        return Ok(false);
    }
    let failed = |path: &Path, error: std::io::Error| format!("{}: {error}", path.display());
    let folder = installed
        .parent()
        .ok_or("the keyboards' place has no parent folder")?;
    std::fs::create_dir_all(folder).map_err(|error| failed(folder, error))?;
    // Not named `.bundle`, so macOS never lists a half-written copy.
    let pid = std::process::id();
    let staging = folder.join(format!(".hex-keyboards-new-{pid}"));
    let aside = folder.join(format!(".hex-keyboards-old-{pid}"));
    for path in [&staging, &aside] {
        if path.exists() {
            std::fs::remove_dir_all(path).map_err(|error| failed(path, error))?;
        }
    }
    let copied = background_process::command("/usr/bin/ditto")
        .arg(bundled)
        .arg(&staging)
        .output()
        .map_err(|error| format!("could not copy the keyboards: {error}"))?;
    if !copied.status.success() {
        let _ = std::fs::remove_dir_all(&staging);
        return Err(format!(
            "could not copy the keyboards: {}",
            String::from_utf8_lossy(&copied.stderr).trim()
        ));
    }
    let replaced = installed.exists();
    if replaced {
        std::fs::rename(installed, &aside).map_err(|error| failed(installed, error))?;
    }
    if let Err(error) = std::fs::rename(&staging, installed) {
        if replaced {
            let _ = std::fs::rename(&aside, installed);
        }
        let _ = std::fs::remove_dir_all(&staging);
        return Err(failed(installed, error));
    }
    if replaced {
        let _ = std::fs::remove_dir_all(&aside);
    }
    Ok(true)
}

/// Whether both folders hold the same files with the same contents.
fn same_files(left: &Path, right: &Path) -> bool {
    match (files(left), files(right)) {
        (Ok(left), Ok(right)) => left == right,
        _ => false,
    }
}

fn files(root: &Path) -> std::io::Result<std::collections::BTreeMap<PathBuf, Vec<u8>>> {
    let mut found = std::collections::BTreeMap::new();
    let mut folders = vec![PathBuf::new()];
    while let Some(folder) = folders.pop() {
        for entry in std::fs::read_dir(root.join(&folder))? {
            let entry = entry?;
            let path = folder.join(entry.file_name());
            if entry.file_type()?.is_dir() {
                folders.push(path);
            } else {
                found.insert(path, std::fs::read(entry.path())?);
            }
        }
    }
    Ok(found)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn source() -> PathBuf {
        Path::new(env!("CARGO_MANIFEST_DIR")).join("app/keyboards/Hex.bundle")
    }

    /// What macOS needs to offer each layout under its language, name it,
    /// show its icon, and switch to it with Caps Lock.
    #[test]
    fn the_bundle_declares_both_layouts() {
        let contents = source().join("Contents");
        let plist = std::fs::read_to_string(contents.join("Info.plist")).unwrap();
        for (id, name, language) in [
            (&layout_ids(false)[0], "Hex Russian", "ru"),
            (&layout_ids(false)[1], "Hex English", "en"),
        ] {
            let at = plist.find(&format!("<key>KLInfo_{name}</key>")).unwrap();
            let entry = &plist[at..at + plist[at..].find("</dict>").unwrap()];
            assert!(entry.contains(&format!("<string>{id}</string>")), "{entry}");
            assert!(entry.contains(&format!("<string>{language}</string>")));
            assert!(entry.contains("<key>TICapsLockLanguageSwitchCapable</key>\n\t\t<true/>"));
            let resources = contents.join("Resources");
            assert!(resources.join(format!("{name}.icns")).is_file());
            for names in ["en.lproj", "ru.lproj"] {
                let names =
                    std::fs::read_to_string(resources.join(names).join("InfoPlist.strings"))
                        .unwrap();
                assert!(names.contains(&format!("\"{name}\" = ")), "{names}");
            }
        }
    }

    #[test]
    fn an_identical_copy_is_left_alone_and_a_changed_one_replaced() {
        let temp = std::env::temp_dir().join(format!("hex-keyboards-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&temp);
        let installed = temp.join("Keyboard Layouts/Hex.bundle");
        assert_eq!(install(&source(), &installed), Ok(true));
        assert!(same_files(&source(), &installed));
        assert_eq!(install(&source(), &installed), Ok(false));
        std::fs::write(installed.join("Contents/Resources/extra"), "old").unwrap();
        assert_eq!(install(&source(), &installed), Ok(true));
        assert!(same_files(&source(), &installed));
        let left = std::fs::read_dir(installed.parent().unwrap()).unwrap();
        assert_eq!(left.count(), 1, "the staging and aside copies are gone");
        std::fs::remove_dir_all(&temp).unwrap();
    }
}
