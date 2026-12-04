/// Settings › Keyboard › Word suggestions: whether the strip shows words. Off, or in a password,
/// email or web address field, only the chip that puts back a correction (`.revert`) stays, so
/// Delete after a corrected word can still undo it. Autocorrect reads the engine's own list,
/// never this one.
nonisolated enum WordSuggestionsGate {
    static func allowed(enabled: Bool, field: KeyboardFieldKind, secure: Bool) -> Bool {
        enabled && field.takesWords && !secure
    }

    static func shown(_ suggestions: [KeyboardSuggestion], enabled: Bool, field: KeyboardFieldKind,
                      secure: Bool) -> [KeyboardSuggestion] {
        allowed(enabled: enabled, field: field, secure: secure) ? suggestions : suggestions.filter { $0.kind == .revert }
    }
}
