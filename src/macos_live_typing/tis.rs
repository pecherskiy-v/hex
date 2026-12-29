//! The Text Input Sources calls Live typing makes, each on the main thread
//! macOS requires them on and under the one layout lock every layout lookup
//! takes ([`crate::keyboard::layout_access`]), so they serialize with the
//! background layout readers of a headless CLI process: reading the
//! selection and the source list, selecting a source, and, for the Set up
//! action, enabling and registering one. Callers compose them inside one
//! [`on_main`] hop and never nest it: the lock is not reentrant.

use std::ffi::c_void;
use std::path::Path;
use std::sync::MutexGuard;

type Ref = *const c_void;

#[link(name = "Carbon", kind = "framework")]
unsafe extern "C" {
    fn TISCopyCurrentKeyboardInputSource() -> Ref;
    fn TISCreateInputSourceList(properties: Ref, include_all_installed: u8) -> Ref;
    fn TISGetInputSourceProperty(source: Ref, key: Ref) -> Ref;
    fn TISSelectInputSource(source: Ref) -> i32;
    fn TISEnableInputSource(source: Ref) -> i32;
    fn TISRegisterInputSource(location: Ref) -> i32;
    fn IsSecureEventInputEnabled() -> u8;
    static kTISPropertyInputSourceID: Ref;
    static kTISPropertyInputSourceLanguages: Ref;
    static kTISPropertyInputSourceIsEnabled: Ref;
    static kTISPropertyInputSourceIsSelectCapable: Ref;
}

#[link(name = "CoreFoundation", kind = "framework")]
unsafe extern "C" {
    fn CFRelease(value: Ref);
    fn CFRetain(value: Ref) -> Ref;
    fn CFBooleanGetValue(value: Ref) -> u8;
    fn CFArrayGetCount(array: Ref) -> isize;
    fn CFArrayGetValueAtIndex(array: Ref, index: isize) -> Ref;
    fn CFURLCreateFromFileSystemRepresentation(
        allocator: Ref,
        buffer: *const u8,
        length: isize,
        is_directory: u8,
    ) -> Ref;
}

#[link(name = "System", kind = "dylib")]
unsafe extern "C" {
    // `dispatch_get_main_queue()`: the header macro spells the main queue
    // object's address, so only the address is taken here, never the value.
    static _dispatch_main_q: Ref;
    fn dispatch_sync_f(queue: Ref, context: *mut c_void, work: unsafe extern "C" fn(*mut c_void));
}

/// The main queue of this process, `dispatch_get_main_queue()`.
fn main_queue() -> Ref {
    // The extern static names the queue object's storage; only the address
    // is read.
    std::ptr::addr_of!(_dispatch_main_q).cast::<c_void>()
}

/// One job for the main queue: the closure and, once it has run, its answer.
struct Job<F, T> {
    closure: Option<F>,
    result: Option<T>,
}

/// The `dispatch_sync_f` work function: runs the closure and stores its
/// answer for the waiting caller.
unsafe extern "C" fn run_job<F: FnOnce() -> T + Send, T: Send>(raw: *mut c_void) {
    // SAFETY: `raw` is the job the caller blocked in dispatch_sync_f owns,
    // alive until that call returns, and libdispatch's hand-off orders this
    // access before the caller's.
    let job = unsafe { &mut *raw.cast::<Job<F, T>>() };
    if let Some(closure) = job.closure.take() {
        job.result = Some(closure());
    }
}

/// Runs `work` on the AppKit main thread under the layout lock and returns
/// its answer. The Text Input Sources and secure-input APIs assert they run
/// on the main thread and abort the process anywhere else —
/// `TISCreateInputSourceList` crashed through `islGetInputSourceListWithAdditions`
/// exactly this way — so a worker never touches them directly: it blocks in
/// `dispatch_sync_f` while the app's main queue runs the call, and the answer
/// is ready when this returns. A caller already on the main thread (the Labs
/// card, `hex labs`) runs inline instead, which dispatching onto the caller's
/// own queue would never do.
///
/// The layout lock is taken inside the hop, never across the wait: the main
/// thread itself takes the lock for its own layout reads, so a lock held
/// across the hop could deadlock the queue this waits on.
pub(super) fn on_main<T: Send + 'static, F: FnOnce() -> T + Send + 'static>(work: F) -> T {
    // SAFETY: `pthread_main_np` reads a per-process flag.
    if unsafe { libc::pthread_main_np() } == 1 {
        return locked(work);
    }
    type Boxed<T> = Box<dyn FnOnce() -> T + Send>;
    let mut job = Box::new(Job {
        closure: Some(Box::new(|| locked(work)) as Boxed<T>),
        result: None,
    });
    let raw = (&raw mut *job).cast::<c_void>();
    // SAFETY: the synchronous dispatch keeps `job` alive on the caller's
    // side, and `run_job` fills its result before returning.
    unsafe { dispatch_sync_f(main_queue(), raw, run_job::<Boxed<T>, T>) };
    job.result.take().expect("the main queue ran the closure")
}

fn locked<T: Send, F: FnOnce() -> T + Send>(work: F) -> T {
    let _access = layout_access();
    work()
}

/// The one TIS lock every layout lookup takes. Live typing holds it on the
/// main thread, inside its hop there, so its reads still serialize with the
/// background layout readers of a headless CLI process.
pub(super) fn layout_access() -> MutexGuard<'static, ()> {
    crate::keyboard::layout_access()
}

/// Owns a +1 CF value.
pub(super) struct Owned(pub(super) Ref);

impl Drop for Owned {
    fn drop(&mut self) {
        if !self.0.is_null() {
            // SAFETY: only create/copy results are wrapped in Owned.
            unsafe { CFRelease(self.0) };
        }
    }
}

unsafe fn string_property(source: Ref, key: Ref) -> Option<String> {
    // SAFETY: the live TIS source owns a CFString for this property.
    let value = unsafe { TISGetInputSourceProperty(source, key) };
    (!value.is_null())
        .then(|| unsafe { &*value.cast::<objc2_core_foundation::CFString>() }.to_string())
}

unsafe fn boolean_property(source: Ref, key: Ref) -> bool {
    // SAFETY: the live TIS source owns a CFBoolean for this property.
    let value = unsafe { TISGetInputSourceProperty(source, key) };
    !value.is_null() && unsafe { CFBooleanGetValue(value) } != 0
}

/// One TIS input source, retained for as long as it is used.
pub(super) struct Source {
    reference: Ref,
    /// The reverse-DNS ID TIS lists it by.
    pub(super) id: String,
}

// SAFETY: a TISInputSourceRef is an immutable CoreFoundation object, safe to
// move between threads and to share behind a reference; every TIS call on it
// goes back through [`on_main`].
unsafe impl Send for Source {}
unsafe impl Sync for Source {}

impl Source {
    /// Wraps a source the list lends (+0): retains it, and `None` when it has
    /// no ID. The caller holds the lock on the main thread.
    pub(super) fn retained(lent: Ref) -> Option<Self> {
        if lent.is_null() {
            return None;
        }
        // SAFETY: the caller runs on the main thread under the lock.
        let id = unsafe { string_property(lent, kTISPropertyInputSourceID) }?;
        // SAFETY: the +1 is released by the drop below.
        unsafe { CFRetain(lent) };
        Some(Self {
            reference: lent,
            id,
        })
    }

    /// Its languages, the intended one first. The caller holds the lock on
    /// the main thread.
    pub(super) fn languages(&self) -> Vec<String> {
        // SAFETY: the live TIS source owns a CFArray of CFStrings.
        unsafe {
            let array = TISGetInputSourceProperty(self.reference, kTISPropertyInputSourceLanguages);
            if array.is_null() {
                return Vec::new();
            }
            (0..CFArrayGetCount(array))
                .map(|index| CFArrayGetValueAtIndex(array, index))
                .filter(|value| !value.is_null())
                .map(|value| (*value.cast::<objc2_core_foundation::CFString>()).to_string())
                .collect()
        }
    }

    /// Whether the person has it enabled. The caller holds the lock on the
    /// main thread.
    pub(super) fn enabled(&self) -> bool {
        // SAFETY: the live TIS source owns its properties.
        unsafe { boolean_property(self.reference, kTISPropertyInputSourceIsEnabled) }
    }

    /// Whether TIS may select it (enabled or not). The caller holds the lock
    /// on the main thread.
    pub(super) fn select_capable(&self) -> bool {
        // SAFETY: the live TIS source owns its properties.
        unsafe { boolean_property(self.reference, kTISPropertyInputSourceIsSelectCapable) }
    }

    /// Selects it; false when macOS refuses. The caller holds the lock on the
    /// main thread.
    pub(super) fn select(&self) -> bool {
        // SAFETY: the caller runs on the main thread under the lock.
        unsafe { TISSelectInputSource(self.reference) == 0 }
    }

    /// Enables it, so it can be selected and listed; false when macOS
    /// refuses (a mode whose parent input method is not enabled). The caller
    /// holds the lock on the main thread.
    pub(super) fn enable(&self) -> bool {
        // SAFETY: the caller runs on the main thread under the lock.
        unsafe { TISEnableInputSource(self.reference) == 0 }
    }
}

impl Drop for Source {
    fn drop(&mut self) {
        // SAFETY: `retained` took the +1 this releases.
        unsafe { CFRelease(self.reference) };
    }
}

/// The selected input source, when TIS reports one. The caller holds the
/// lock on the main thread.
pub(super) fn current() -> Option<Source> {
    // SAFETY: the copy is +1 and released here by `Owned`.
    unsafe {
        let source = Owned(TISCopyCurrentKeyboardInputSource());
        Source::retained(source.0)
    }
}

/// Every source TIS knows: the enabled ones, or with `include_all` every
/// installed one (private layouts and disabled modes included). The caller
/// holds the lock on the main thread.
pub(super) fn sources(include_all: bool) -> Vec<Source> {
    // SAFETY: TIS calls run on the main thread under the shared layout
    // lock; the array retains its source objects and is released here.
    unsafe {
        let sources = Owned(TISCreateInputSourceList(
            std::ptr::null(),
            u8::from(include_all),
        ));
        if sources.0.is_null() {
            return Vec::new();
        }
        (0..CFArrayGetCount(sources.0))
            .map(|index| CFArrayGetValueAtIndex(sources.0, index))
            .filter_map(Source::retained)
            .collect()
    }
}

/// Registers the input method bundle at `path` so TIS lists its modes at
/// once; false when macOS refuses. The caller holds the lock on the main
/// thread.
pub(super) fn register(path: &Path) -> bool {
    use std::os::unix::ffi::OsStrExt;
    let bytes = path.as_os_str().as_bytes();
    // SAFETY: the URL is +1 and released here by `Owned`; the buffer outlives
    // the call. A trailing slash is dropped so the URL names the bundle.
    let url = unsafe {
        Owned(CFURLCreateFromFileSystemRepresentation(
            std::ptr::null(),
            bytes.as_ptr(),
            bytes.len() as isize,
            1,
        ))
    };
    if url.0.is_null() {
        return false;
    }
    // SAFETY: the caller runs on the main thread under the lock.
    unsafe { TISRegisterInputSource(url.0) == 0 }
}

/// Whether a password field or the login window holds the keyboard, so an
/// input method could never show text. Dictations paste normally then.
pub(super) fn secure_input_active() -> bool {
    // SAFETY: reads a global HIToolbox flag on the main thread.
    on_main(|| unsafe { IsSecureEventInputEnabled() != 0 })
}
