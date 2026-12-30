// Hex's two keyboards. HexInput is one InputMethodKit input method with two
// modes, "Hex — Русский" and "Hex — Английский" ("Hex — Russian" and "Hex —
// English" in English), each listed under its own language, switched by a
// short Caps Lock press through macOS itself (System Settings › Keyboard ›
// Input Sources › Edit… has the checkbox; TICapsLockLanguageSwitchCapable in
// Info.plist is what lets it apply), and never switched by Hex. Keys are
// typed by an ordinary keyboard layout: each mode hands its client the
// layout this bundle carries (HexRussian.keylayout, HexEnglish.keylayout,
// Strata Markdown's), so nothing depends on a layout installed on the Mac,
// and every key event passes through to the field. Hex's Live typing talks
// to it over a private socket in Hex's application-support folder: a
// dictation's provisional words become marked text (setMarkedText, underlined
// by the field) and its final text is committed (insertText) in place of a
// paste. It touches no other files or the network beyond that socket.

import Carbon
import Foundation
import InputMethodKit
import os

private let log = Logger(subsystem: "anomaly.inputmethod.Hex", category: "keyboard")

/// The keyboard a mode types with: the layout the bundle carries, by the
/// name IMK looks it up (`<keyboard name="…">` in the .keylayout, which is
/// also the file's name), and the installed layout to fall back to when the
/// bundle does not carry it, so the person can always type.
struct HexKeyboard {
    let layout: String
    let fallback: String

    static let russian = HexKeyboard(layout: "HexRussian", fallback: "com.apple.keylayout.Russian")
    static let english = HexKeyboard(layout: "HexEnglish", fallback: "com.apple.keylayout.ABC")

    /// The keyboard for `mode`: an input source or mode ID ending in `.en`
    /// types English, anything else (`.ru`, an unknown or absent ID) types
    /// Russian, the language this fork is made for.
    static func forMode(_ mode: String?) -> HexKeyboard {
        let suffix = mode?.split(separator: ".").last.map(String.init) ?? "ru"
        return suffix == "en" ? .english : .russian
    }
}

/// The keyboard layouts this bundle carries, as IMK finds them: by name.
enum HexLayouts {
    /// The name of the keyboard a .keylayout file declares, or nil when it
    /// declares none.
    static func keyboardName(in xml: String) -> String? {
        guard let open = xml.range(of: "<keyboard "), let end = xml[open.upperBound...].firstIndex(of: ">") else {
            return nil
        }
        let tag = xml[open.lowerBound..<end]
        guard let name = tag.range(of: "name=\"") else {
            return nil
        }
        let rest = tag[name.upperBound...]
        guard let close = rest.firstIndex(of: "\"") else {
            return nil
        }
        let value = String(rest[..<close])
        return value.isEmpty ? nil : value
    }

    /// Whether this bundle carries a keyboard named `name` that the client
    /// can be asked for.
    static func carries(_ name: String, bundle: Bundle = .main) -> Bool {
        guard let url = bundle.url(forResource: name, withExtension: "keylayout"),
              let xml = try? String(contentsOf: url, encoding: .utf8)
        else {
            return false
        }
        return keyboardName(in: xml) == name
    }
}

/// The one controller Hex's messages reach: the input method server makes a
/// controller for the focused text field, and the newest active one owns
/// the marked text.
@objc(HexInputController)
final class HexInputController: IMKInputController {
    override func activateServer(_ sender: Any!) {
        HexInputCenter.shared.activate(self)
        // The override lasts only while the input method is active, so it is
        // asked for again on every activation.
        overrideKeyboard(forMode: HexInputCenter.shared.currentMode())
    }

    override func deactivateServer(_ sender: Any!) {
        HexInputCenter.shared.deactivate(self)
    }

    /// Every key is the field's: the keyboard layout types it.
    override func handle(_ event: NSEvent!, client sender: Any!) -> Bool {
        false
    }

    /// The mode changed under the same field (a short Caps Lock press, the
    /// input menu): the new mode's keyboard. The marked text stays where it
    /// is; the next preedit or the commit replaces it.
    override func setValue(_ value: Any!, forTag tag: Int, client sender: Any!) {
        guard tag == kTextServiceInputModePropertyTag, let mode = value as? String else {
            return
        }
        HexInputCenter.shared.modeChanged(mode)
        overrideKeyboard(forMode: mode)
    }

    /// Hands the client the keyboard `mode` types with: the layout this
    /// bundle carries, else the installed one, with a log line saying so.
    private func overrideKeyboard(forMode mode: String?) {
        let keyboard = HexKeyboard.forMode(mode)
        let name: String
        if HexLayouts.carries(keyboard.layout) {
            name = keyboard.layout
        } else {
            name = keyboard.fallback
            log.error("HexInput carries no \(keyboard.layout, privacy: .public) layout; typing with \(name, privacy: .public) instead")
        }
        client()?.overrideKeyboard(withKeyboardNamed: name)
        log.debug("mode \(mode ?? "none", privacy: .public) types with \(name, privacy: .public)")
        // For the log only, a turn later: whether TIS sees an override for the
        // selected input method. Nothing is decided from it, since the
        // override lives in the client's text session and may not show here.
        DispatchQueue.main.async {
            let visible = TISCopyInputMethodKeyboardLayoutOverride() != nil
            log.debug("the keyboard override is \(visible ? "set" : "not visible to TIS", privacy: .public)")
        }
    }
}

/// Routes Hex's socket messages to the active controller on the main queue,
/// and remembers what the field shows of the dictation so a mode change in
/// the middle of it never leaves a second copy behind.
final class HexInputCenter {
    static let shared = HexInputCenter()

    private weak var controller: HexInputController?
    /// Bumped by every activation, so a deactivation that is at once
    /// followed by an activation (a mode change under the same field) never
    /// clears the controller it would clear.
    private var generation = 0
    /// The mode the person last picked, for the activation that comes
    /// before any mode is announced.
    private var lastMode: String?
    /// The marked text the field shows for the dictation, nil once cleared
    /// or committed.
    private var shown: String?
    private let link = HexLink()

    private init() {
        link.onMessage = { [weak self] message in
            DispatchQueue.main.async {
                self?.handle(message)
            }
        }
        link.start()
    }

    func activate(_ controller: HexInputController) {
        generation += 1
        self.controller = controller
    }

    func deactivate(_ controller: HexInputController) {
        guard self.controller === controller else { return }
        // The same or another controller may be activated right after this
        // (a mode change), so the controller is let go only on a later turn
        // of the run loop if nothing took its place.
        let generation = self.generation
        DispatchQueue.main.async { [weak self] in
            guard let self, self.generation == generation, self.controller === controller else {
                return
            }
            self.controller = nil
        }
    }

    func modeChanged(_ mode: String) {
        lastMode = mode
    }

    /// The mode to type with now: the one TIS says is selected when it is
    /// one of this input method's, else the last one announced, else none
    /// (Russian).
    func currentMode() -> String? {
        if let source = TISCopyCurrentKeyboardInputSource() {
            let id = TISGetInputSourceProperty(source.takeRetainedValue(), kTISPropertyInputSourceID)
            if let id = id.map({ Unmanaged<AnyObject>.fromOpaque($0).takeUnretainedValue() }) as? String,
               id == Bundle.main.bundleIdentifier || id.hasPrefix((Bundle.main.bundleIdentifier ?? "") + ".") {
                return id
            }
        }
        return lastMode
    }

    /// The focused field HexInput would type into, if it takes marked text.
    private var field: (IMKTextInput & NSObjectProtocol)? {
        controller?.client()
    }

    /// Where `text` goes in the field: over the marked text when there is
    /// one (NSNotFound lets the field choose); over the plain text a mode
    /// change left behind when the field unmarked what HexInput showed and
    /// the caret sits right after it; else at the caret. Pure, for tests.
    static func replacement(
        shown: String?,
        marked: NSRange,
        selected: NSRange,
        before: String?
    ) -> NSRange {
        let anywhere = NSRange(location: NSNotFound, length: NSNotFound)
        guard marked.location == NSNotFound || marked.length == 0 else { return anywhere }
        guard let shown, !shown.isEmpty, before == shown,
              selected.length == 0, selected.location != NSNotFound,
              selected.location >= shown.utf16.count
        else { return anywhere }
        return NSRange(location: selected.location - shown.utf16.count, length: shown.utf16.count)
    }

    private func replace(_ text: String) -> NSRange {
        let anywhere = NSRange(location: NSNotFound, length: NSNotFound)
        guard let field, let shown, !shown.isEmpty else {
            return anywhere
        }
        let selected = field.selectedRange()
        let marked = field.markedRange()
        guard marked.location == NSNotFound || marked.length == 0,
              selected.length == 0, selected.location != NSNotFound,
              selected.location >= shown.utf16.count
        else { return anywhere }
        // The text right before the caret, which is the preedit a mode
        // change left as plain text when it reads the same.
        let before = field.attributedSubstring(
            from: NSRange(location: selected.location - shown.utf16.count, length: shown.utf16.count)
        )?.string
        return Self.replacement(shown: shown, marked: marked, selected: selected, before: before)
    }

    private func handle(_ message: HexMessage) {
        switch message.type {
        case "begin":
            // Nothing to show yet; HexInput is selected and listening. What
            // an earlier dictation showed is no longer this one's to replace.
            shown = nil
        case "preedit":
            guard let field else { return }
            let range = replace(message.text)
            field.setMarkedText(message.text, selectionRange: NSRange(location: (message.text as NSString).length, length: 0), replacementRange: range)
            shown = message.text
        case "cancel":
            if let field {
                field.setMarkedText("", selectionRange: NSRange(location: 0, length: 0), replacementRange: NSRange(location: NSNotFound, length: NSNotFound))
            }
            shown = nil
        case "commit":
            // The field replaces its marked text with the commit; an absent
            // field tells Hex to paste instead.
            guard let field else {
                link.ack(message.id, ok: false)
                return
            }
            field.insertText(message.text, replacementRange: replace(message.text))
            shown = nil
            link.ack(message.id, ok: true)
        default:
            break
        }
    }
}

/// One line Hex sent: `{"v":1,"t":"preedit","id":4,"s":"so the plan"}`.
struct HexMessage {
    var type: String
    var id: UInt64
    var text: String
}

/// The socket side: connects to Hex, reads newline-delimited JSON forever,
/// reconnecting with a pause when Hex is away, and writes acks.
final class HexLink {
    var onMessage: ((HexMessage) -> Void)?

    private var socket: FileHandle?
    private let writes = NSLock()
    private var running = false

    /// Where Hex listens: its application-support folder, the test build's
    /// for the test bundle. An env override points somewhere else entirely.
    private static func path() -> String {
        if let override = ProcessInfo.processInfo.environment["HEX_APPLICATION_SUPPORT_DIR"] {
            return (override as NSString).appendingPathComponent("live-typing.sock")
        }
        let support = FileManager
            .default
            .urls(for: .applicationSupportDirectory, in: .userDomainMask)
            .first
            .map(\.path)
            ?? NSHomeDirectory() + "/Library/Application Support"
        // The test build's bundle ID, which scripts/build-hex-input.sh writes
        // into the plist; the same ID as TEST_BUNDLE_ID in ipc.rs.
        let test = Bundle.main.bundleIdentifier == "anomaly.inputmethod.HexTest"
        return ((support as NSString).appendingPathComponent(test ? "hex-test" : "hex")
            as NSString).appendingPathComponent("live-typing.sock")
    }

    func start() {
        running = true
        let queue = DispatchQueue(label: "hex-input.link", qos: .utility)
        queue.async { [weak self] in
            self?.run()
        }
    }

    private func run() {
        var backoff: useconds_t = 500_000
        while running {
            let descriptor = openSocket()
            guard descriptor >= 0 else {
                usleep(backoff)
                backoff = min(backoff * 2, 5_000_000)
                continue
            }
            backoff = 500_000
            let handle = FileHandle(fileDescriptor: descriptor, closeOnDealloc: true)
            writes.lock()
            socket = handle
            writes.unlock()
            readLines(from: handle)
            writes.lock()
            socket = nil
            writes.unlock()
            usleep(backoff)
        }
    }

    /// Blocks reading one line at a time until Hex closes the socket.
    ///
    /// FileHandle.read(upToCount:) is no use on this socket: it keeps
    /// waiting until the whole count has arrived or Hex closes, so Hex's
    /// short lines (begin, preedit, commit) would never be seen in time.
    /// A raw read returns whatever has arrived, as soon as it has.
    private func readLines(from handle: FileHandle) {
        var buffer = Data()
        let chunk = 4096
        var bytes = [UInt8](repeating: 0, count: chunk)
        while running {
            let count = Darwin.read(handle.fileDescriptor, &bytes, chunk)
            if count < 0 {
                if errno == EINTR {
                    continue
                }
                return
            }
            if count == 0 {
                return
            }
            buffer.append(contentsOf: bytes[..<count])
            if buffer.count > 65_536 {
                return
            }
            while let newline = buffer.firstIndex(of: UInt8(ascii: "\n")) {
                let line = buffer[buffer.startIndex..<newline]
                buffer.removeSubrange(buffer.startIndex...newline)
                if let message = HexLink.decode(String(data: Data(line), encoding: .utf8)) {
                    DispatchQueue.main.async { [weak self] in
                        self?.onMessage?(message)
                    }
                }
            }
        }
    }

    private static func decode(_ line: String?) -> HexMessage? {
        guard
            let line,
            let data = line.data(using: .utf8),
            let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
            let type = json["t"] as? String,
            let id = json["id"] as? UInt64
        else {
            return nil
        }
        return HexMessage(type: type, id: id, text: json["s"] as? String ?? "")
    }

    /// Answers Hex's commit: whether its text landed in a field.
    func ack(_ id: UInt64, ok: Bool) {
        let reply: [String: Any] = ["v": 1, "t": "ack", "id": id, "ok": ok]
        guard
            let data = try? JSONSerialization.data(withJSONObject: reply),
            var line = String(data: data, encoding: .utf8)
        else {
            return
        }
        line.append("\n")
        writes.lock()
        defer { writes.unlock() }
        guard let socket else {
            return
        }
        try? socket.write(contentsOf: Data(line.utf8))
    }

    /// Opens the Unix domain socket the way Foundation never quite does.
    private func openSocket() -> Int32 {
        let path = Array(Self.path().utf8)
        let descriptor = Darwin.socket(AF_UNIX, SOCK_STREAM, 0)
        guard descriptor >= 0, path.count < MemoryLayout<sockaddr_un>.size - 1 else {
            if descriptor >= 0 {
                close(descriptor)
            }
            return -1
        }
        var address = sockaddr_un()
        address.sun_family = sa_family_t(AF_UNIX)
        withUnsafeMutableBytes(of: &address.sun_path) { destination in
            destination.copyBytes(from: path)
        }
        let connected = withUnsafePointer(to: &address) { pointer in
            pointer.withMemoryRebound(to: sockaddr.self, capacity: 1) { sockAddress in
                connect(descriptor, sockAddress, socklen_t(MemoryLayout<sockaddr_un>.size))
            }
        }
        if connected == 0 {
            return descriptor
        }
        close(descriptor)
        return -1
    }
}

// The input method server: its connection name comes from the bundle, and
// its controller class from the bundle's principal class
// (NSPrincipalClass = HexInputController).
let connectionName = Bundle.main.object(forInfoDictionaryKey: "InputMethodConnectionName") as? String
if IMKServer(name: connectionName, bundleIdentifier: Bundle.main.bundleIdentifier) != nil {
    // The server, its controllers, and the socket link live as long as the
    // process does; this run loop never returns.
    ProcessInfo.processInfo.disableAutomaticTermination("hex-input-server")
    RunLoop.main.run()
}
