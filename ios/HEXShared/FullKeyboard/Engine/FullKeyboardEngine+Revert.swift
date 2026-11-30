import UIKit

/// Delete after an autocorrection, as on Apple's keyboard (black box, iOS 27.2): delete takes
/// only the space or mark after the corrected words, and Apple's text view then shows what you
/// typed in a bubble with an undo arrow. A keyboard can't draw in the text, so the strip's left
/// slot offers it instead, highlighted with the same arrow (`KeyboardSuggestion.Kind.revert`);
/// tapping it puts back what you typed, without the space, and space after that keeps it. The
/// offer comes back whenever the cursor is at the end of the latest autocorrection again
/// (deleting back to it), as Apple's bubble does, and goes once a newer one replaces it.
@MainActor
extension FullKeyboardEngine {
    /// `suggestions` with the revert in the left slot, in place of the word as it reads (which
    /// space keeps anyway), while the cursor is right after the latest autocorrection.
    func offeringRevert(_ suggestions: [KeyboardSuggestion]) -> [KeyboardSuggestion] {
        // A held space (`spacePending`) stands for the one delete takes first.
        guard !spacePending, let correction = autocorrect.revertibleCorrection(before: textBefore) else {
            return suggestions
        }
        let revert = KeyboardSuggestion(displayText: correction.original, replacement: correction.original, kind: .revert)
        let others = suggestions.filter {
            $0.kind != .keepLiteral && $0.replacement.caseInsensitiveCompare(correction.original) != .orderedSame
        }
        return [revert] + others.prefix(2)
    }

    /// The strip's revert: what you typed back in place of the latest autocorrection, without
    /// the space or mark delete took, as Apple's bubble puts it back; space then keeps it.
    /// Learn how I type and Adaptive touch take it as an undone autocorrection.
    func revertCorrection() {
        guard let correction = autocorrect.revertibleCorrection(before: textBefore) else {
            return refreshSuggestions()
        }
        autocorrect.forgetCorrection()
        typingLog?.edit("autocorrect_undo", [
            TypingLogField("deleted", .string(correction.corrected)),
            TypingLogField("inserted", .string(correction.original)),
            TypingLogField("src", .string("strip")),
        ])
        rememberTypingContext(
            before: textBefore.map { String($0.dropLast(correction.corrected.count)) },
            inserted: correction.original
        )
        for _ in 0..<correction.corrected.count {
            target.deleteBackward()
        }
        tokenTaps.removeAll()
        finishedWord = nil
        adaptiveLearning?.undone(original: correction.original)
        target.insertText(smartened(correction.original))
        for change in correction.changes {
            autocorrect.suppressAndKeep(change.from)
            learning?.record(.undone, typed: change.to, final: change.from, language: change.language?.rawValue)
        }
        lastSpaceAt = nil
        didEdit()
        typingLog?.context("revert")
    }

    /// Records any dismantled-and-retyped autocorrection in `TypingJournal` so Learn how I type
    /// treats erasing a correction with Backspace and retyping the original word like tapping Revert.
    func recordRetypedUndoIfNeeded() {
        for change in autocorrect.takeLastRetypedUndoChanges() {
            learning?.record(.undone, typed: change.to, final: change.from, language: change.language?.rawValue)
        }
    }

    static func singleDictationWords(from fixes: [DictationCorrection]) -> [String] {
        var seen = Set<String>()
        var out: [String] = []
        for fix in fixes {
            let word = fix.meant.trimmingCharacters(in: .whitespacesAndNewlines)
            guard word.count >= 2, !word.contains(" "),
                  seen.insert(word.lowercased()).inserted else { continue }
            out.append(word)
        }
        return out
    }
}

extension AutocorrectEngine {
    /// The latest autocorrection, which the strip offers to revert while the cursor is right
    /// after it, as Apple's keyboard offers its bubble (black box, iOS 27.2): delete takes only
    /// the space or mark after it, and the cursor may come back to it later.
    struct AppliedCorrection: Equatable {
        /// One word the revert puts back as typed (`from`), and what autocorrect made it.
        struct Change: Equatable {
            let from: String
            let to: String
            /// The language the fix was made in, for what the keys learn from reverting it.
            var language: KeyboardLanguage? = nil
        }

        /// What you typed ("teh", "well see", "ofthe").
        let original: String
        /// What autocorrect put in its place, without the space or mark after it.
        let corrected: String
        /// The words in `original` that autocorrect changed; the revert keeps each as typed.
        let changes: [Change]
        /// The text before the cursor right after `corrected`.
        let anchor: String

        /// How much of the text before the cursor must read as `anchor`: hosts give a window of
        /// it, which may start elsewhere once the text is long.
        static let anchorTail = 64

        var prefixAnchor: String {
            anchor.hasSuffix(corrected) ? String(anchor.dropLast(corrected.count)) : ""
        }

        /// Whether the cursor is right after `corrected`, with the same text before it.
        func isAtEnd(of before: String?) -> Bool {
            guard let before, before.hasSuffix(corrected) else { return false }
            guard anchor.count >= Self.anchorTail, before.count >= Self.anchorTail else { return before == anchor }
            return before.suffix(Self.anchorTail) == anchor.suffix(Self.anchorTail)
        }

        /// Whether `before` sits at the exact text prefix right before `corrected` began.
        func isAtPrefix(of before: String) -> Bool {
            let prefix = prefixAnchor
            guard prefix.count >= Self.anchorTail, before.count >= Self.anchorTail else { return before == prefix }
            return before.suffix(Self.anchorTail) == prefix.suffix(Self.anchorTail)
        }

        /// Whether `before` was inside `corrected` (or right after its trailing space/mark) on the way back to `prefixAnchor`.
        func wasInsideCorrectedSpan(_ before: String) -> Bool {
            let prefix = prefixAnchor
            guard before.count > prefix.count, before.count <= prefix.count + corrected.count + 2 else { return false }
            if prefix.isEmpty {
                return corrected.hasPrefix(before.prefix(min(before.count, corrected.count)))
            }
            let tailLen = min(Self.anchorTail, prefix.count)
            let expectedTail = prefix.suffix(tailLen)
            guard before.count >= tailLen else { return false }
            let headEnd = before.index(before.startIndex, offsetBy: before.count - (before.count - prefix.count))
            return String(before[..<headEnd]).hasSuffix(expectedTail)
        }
    }
}
