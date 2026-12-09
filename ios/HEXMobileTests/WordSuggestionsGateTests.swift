import XCTest
@testable import HEX

/// Settings › Keyboard › Word suggestions: on by default, the old Labs switch inverted, and no
/// words in password, email or web address fields.
final class WordSuggestionsGateTests: XCTestCase {
    private let revert = KeyboardSuggestion(displayText: "teh", replacement: "teh", kind: .revert)
    private let words = [KeyboardSuggestion(displayText: "привет", replacement: "привет", kind: .secondary)]

    @MainActor func testOnByDefaultAndStoredAsTheOldSwitchInverted() throws {
        let defaults = try XCTUnwrap(UserDefaults(suiteName: "WordSuggestionsGateTests"))
        defaults.removePersistentDomain(forName: "WordSuggestionsGateTests")
        let settings = FullKeyboardSettings(defaults: defaults)
        XCTAssertTrue(settings.wordSuggestions)
        settings.wordSuggestions = false
        XCTAssertEqual(defaults.object(forKey: "experiments.hideWordSuggestions") as? Bool, true)
    }

    func testWordsShowOnlyInWordFieldsWhileOn() {
        XCTAssertEqual(WordSuggestionsGate.shown(words, enabled: true, field: .text, secure: false), words)
        XCTAssertEqual(WordSuggestionsGate.shown(words, enabled: true, field: .text, secure: true), [])
        XCTAssertEqual(WordSuggestionsGate.shown(words, enabled: true, field: .email, secure: false), [])
        XCTAssertEqual(WordSuggestionsGate.shown(words, enabled: true, field: .url, secure: false), [])
        XCTAssertEqual(WordSuggestionsGate.shown(words, enabled: false, field: .text, secure: false), [])
        // Undoing a correction stays either way.
        XCTAssertEqual(WordSuggestionsGate.shown(words + [revert], enabled: false, field: .text, secure: false), [revert])
    }
}
