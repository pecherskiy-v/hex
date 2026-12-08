import Foundation

/// Hex RU: translation on the person's own home server — the Ollama beside the dictation server
/// (`ministral-3:3b`, port 11434), reached only on the iPhone's own network over plain http.
/// The host is `translation.serverHost` in the shared defaults, set by the person; unset, nothing
/// leaves the iPhone (no built-in address: another network may have the same one).
/// Nil whenever it can't answer in time, so Apple's on-iPhone translation takes over.
enum HomeTranslationServer {
    static let hostKey = "translation.serverHost"
    static let port = 11434
    static let model = "ministral-3:3b"

    static var host: String? {
        let saved = UserDefaults(suiteName: KeyboardBridge.appGroup)?.string(forKey: hostKey)
            ?? UserDefaults.standard.string(forKey: hostKey)
        guard let host = saved?.trimmingCharacters(in: .whitespaces), !host.isEmpty else { return nil }
        return isPrivate(host) ? host : nil
    }

    /// Only a private IPv4 address or a .local/.lan name: never the internet over cleartext.
    static func isPrivate(_ host: String) -> Bool {
        if host.hasSuffix(".local") || host.hasSuffix(".lan") { return true }
        let p = host.split(separator: ".").compactMap { Int($0) }
        guard p.count == 4, host.split(separator: ".").count == 4 else { return false }
        return p[0] == 10 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && (16...31).contains(p[1]))
    }

    static func request(_ text: String, from: String, to: String) -> [String: Any] {
        [
            "model": model, "stream": false, "keep_alive": "30m", "options": ["temperature": 0],
            "messages": [
                ["role": "system", "content": "Translate the user's text from \(from) to \(to). Output only the translation: no quotes, no markdown, no notes. Keep the tone and punctuation."],
                ["role": "user", "content": text],
            ],
        ]
    }

    static func clean(_ reply: String) -> String {
        var t = reply.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "**", with: "").replacingOccurrences(of: "__", with: "")
        for (open, close) in [("\"", "\""), ("«", "»"), ("“", "”")]
        where t.count >= 2 && t.hasPrefix(open) && t.hasSuffix(close) {
            t = String(t.dropFirst().dropLast()).trimmingCharacters(in: .whitespaces)
        }
        return t
    }

    private static func english(_ language: Locale.Language) -> String {
        let code = language.languageCode?.identifier ?? language.minimalIdentifier
        return Locale(identifier: "en").localizedString(forLanguageCode: code) ?? code
    }

    static func translate(_ text: String, from source: Locale.Language, to target: Locale.Language,
                          host: String, timeout: TimeInterval = 5) async -> String? {
        guard let url = URL(string: "http://\(host):\(port)/api/chat"),
              let body = try? JSONSerialization.data(withJSONObject: request(text, from: english(source), to: english(target)))
        else { return nil }
        var req = URLRequest(url: url, timeoutInterval: timeout)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = body
        guard let (data, response) = try? await URLSession.shared.data(for: req),
              (response as? HTTPURLResponse)?.statusCode == 200,
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let content = (json["message"] as? [String: Any])?["content"] as? String
        else { return nil }
        let cleaned = clean(content)
        return cleaned.isEmpty ? nil : cleaned
    }
}
