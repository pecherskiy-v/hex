// Hex's Live typing input method. Hex selects it while a hotkey capture
// records; over a private socket in Hex's application-support folder Hex
// asks it to show the dictation's provisional words as marked text
// (setMarkedText, underlined by the field) and to commit the final text
// (insertText) in place of a paste. It never touches keys, files, or the
// network beyond that socket, and it passes every key event through.

import Foundation
import InputMethodKit

/// The one controller Hex's messages reach: the input method server makes a
/// controller for the focused text field, and the newest active one owns
/// the marked text.
@objc(HexInputController)
final class HexInputController: IMKInputController {
    override func activateServer(_ sender: Any!) {
        HexInputCenter.shared.activate(self)
    }

    override func deactivateServer(_ sender: Any!) {
        HexInputCenter.shared.deactivate(self)
    }
}

/// Routes Hex's socket messages to the active controller on the main queue.
final class HexInputCenter {
    static let shared = HexInputCenter()

    private weak var controller: HexInputController?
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
        self.controller = controller
    }

    func deactivate(_ controller: HexInputController) {
        if self.controller === controller {
            self.controller = nil
        }
    }

    /// The focused field HexInput would type into, if it takes marked text.
    private var field: (IMKTextInput & NSObjectProtocol)? {
        controller?.client()
    }

    private func handle(_ message: HexMessage) {
        switch message.type {
        case "begin":
            // Nothing to show yet; HexInput is selected and listening.
            break
        case "preedit":
            field?.setMarkedText(
                message.text,
                selectionRange: NSRange(location: (message.text as NSString).length, length: 0),
                replacementRange: NSRange(location: NSNotFound, length: NSNotFound)
            )
        case "cancel":
            field?.setMarkedText(
                "",
                selectionRange: NSRange(location: 0, length: 0),
                replacementRange: NSRange(location: NSNotFound, length: NSNotFound)
            )
        case "commit":
            // The field replaces its marked text with the commit; an absent
            // field tells Hex to paste instead.
            let ok = field != nil
            if ok {
                field!.insertText(
                    message.text,
                    replacementRange: NSRange(location: NSNotFound, length: NSNotFound)
                )
            }
            link.ack(message.id, ok: ok)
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
