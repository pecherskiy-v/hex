//! What Live typing has put into the focused field so far, and the edits
//! that turn it into the newest words: Backspaces over the end that changed
//! and the new end typed after them. Nothing before the first typed
//! character is ever deleted, and the person's own input ends the typing
//! unless the field can show that the words still sit before its cursor.

use unicode_segmentation::UnicodeSegmentation;

/// How often a field is read again while its app still draws the last edit.
const READS: usize = 6;

/// The field a session types into.
pub(super) trait Field {
    /// Whether it still has the keyboard.
    fn focused(&self) -> bool;
    /// Changes when the person types, clicks, or switches windows.
    fn revision(&self) -> u64;
    /// The `units` UTF-16 units before its cursor; `None` when it doesn't
    /// say or text is selected.
    fn before_cursor(&self, units: usize) -> Option<String>;
    /// Waits for the app to catch up before another read.
    fn wait(&self);
    /// Presses Backspace `deletes` times, then types `text`.
    fn edit(&mut self, deletes: usize, text: &str) -> bool;
}

pub(super) struct Typist<F> {
    field: F,
    typed: String,
    revision: u64,
    /// The words can no longer be found at the cursor: nothing more is
    /// typed or deleted.
    lost: bool,
}

impl<F: Field> Typist<F> {
    pub(super) fn new(field: F) -> Self {
        let revision = field.revision();
        Self {
            field,
            typed: String::new(),
            revision,
            lost: false,
        }
    }

    /// Makes the typed words read `text`; false when it can't.
    pub(super) fn show(&mut self, text: &str) -> bool {
        if self.lost || !self.field.focused() {
            return false;
        }
        let (deletes, insert) = change(&self.typed, text);
        if !self.still_mine() {
            self.lost = true;
            return false;
        }
        if deletes == 0 && insert.is_empty() {
            return true;
        }
        if !self.field.edit(deletes, insert) {
            self.lost = true;
            return false;
        }
        self.typed = text.to_owned();
        true
    }

    /// Whether the cursor still follows the typed words. Without input from
    /// the person it does; after some, only the field's own text can tell.
    fn still_mine(&mut self) -> bool {
        let revision = self.field.revision();
        if revision == self.revision {
            return true;
        }
        if self.typed.is_empty() {
            // Nothing is in the field yet, so the words start at the cursor
            // wherever the person put it.
            self.revision = revision;
            return true;
        }
        let units = self.typed.encode_utf16().count();
        for read in 0..READS {
            if read > 0 {
                self.field.wait();
            }
            match self.field.before_cursor(units) {
                None => return false,
                Some(before) if before == self.typed => {
                    self.revision = revision;
                    return true;
                }
                Some(_) => {}
            }
        }
        false
    }
}

/// The Backspaces and the text that turn `from` into `to`, one Backspace per
/// character as a person sees it.
fn change<'a>(from: &str, to: &'a str) -> (usize, &'a str) {
    let kept: usize = from
        .graphemes(true)
        .zip(to.graphemes(true))
        .take_while(|(before, after)| before == after)
        .map(|(same, _)| same.len())
        .sum();
    (from[kept..].graphemes(true).count(), &to[kept..])
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::{Cell, RefCell};
    use std::rc::Rc;

    /// A field with a cursor at its end, as an app would keep it.
    #[derive(Clone, Default)]
    struct Fake {
        text: Rc<RefCell<String>>,
        revision: Rc<Cell<u64>>,
        away: Rc<Cell<bool>>,
        unreadable: Rc<Cell<bool>>,
        edits: Rc<Cell<usize>>,
    }

    impl Field for Fake {
        fn focused(&self) -> bool {
            !self.away.get()
        }
        fn revision(&self) -> u64 {
            self.revision.get()
        }
        fn before_cursor(&self, units: usize) -> Option<String> {
            if self.unreadable.get() {
                return None;
            }
            let all: Vec<u16> = self.text.borrow().encode_utf16().collect();
            let start = all.len().saturating_sub(units);
            Some(String::from_utf16_lossy(&all[start..]))
        }
        fn wait(&self) {}
        fn edit(&mut self, deletes: usize, text: &str) -> bool {
            let mut field = self.text.borrow_mut();
            for _ in 0..deletes {
                let last = field.graphemes(true).next_back().map_or(0, str::len);
                let end = field.len() - last;
                field.truncate(end);
            }
            field.push_str(text);
            self.edits.set(self.edits.get() + 1);
            true
        }
    }

    fn typing(before: &str) -> (Fake, Typist<Fake>) {
        let field = Fake::default();
        field.text.borrow_mut().push_str(before);
        (field.clone(), Typist::new(field))
    }

    #[test]
    fn only_the_changed_end_is_retyped() {
        assert_eq!(change("", "привет"), (0, "привет"));
        assert_eq!(change("привет мир", "привет миру"), (0, "у"));
        assert_eq!(change("привет мир", "привет, мир"), (4, ", мир"));
        assert_eq!(change("same", "same"), (0, ""));
        assert_eq!(change("words", ""), (5, ""));
        // A joined emoji and a letter with a combining mark are one
        // Backspace each, and are never split.
        assert_eq!(change("a👩‍💻", "a"), (1, ""));
        assert_eq!(change("e\u{301}", "e"), (1, "e"));
    }

    #[test]
    fn words_grow_and_change_after_the_text_already_there() {
        let (field, mut typist) = typing("Было: ");
        assert!(typist.show("привет"));
        assert!(typist.show("привет мир"));
        assert!(typist.show("Привет, мир."));
        assert_eq!(*field.text.borrow(), "Было: Привет, мир.");
        assert!(typist.show("Привет, мир."));
        assert_eq!(field.edits.get(), 3, "unchanged words are not retyped");
        assert!(typist.show(""));
        assert_eq!(*field.text.borrow(), "Было: ", "a cancel leaves the rest");
    }

    #[test]
    fn a_field_out_of_focus_is_left_alone_and_picked_up_again() {
        let (field, mut typist) = typing("");
        assert!(typist.show("one"));
        field.away.set(true);
        assert!(!typist.show("one two"));
        assert_eq!(*field.text.borrow(), "one");
        field.away.set(false);
        assert!(typist.show("one two three"));
        assert_eq!(*field.text.borrow(), "one two three");
    }

    #[test]
    fn the_persons_own_typing_ends_the_session() {
        let (field, mut typist) = typing("");
        assert!(typist.show("one"));
        field.text.borrow_mut().push('!');
        field.revision.set(1);
        assert!(!typist.show("won"));
        assert!(!typist.show(""), "nothing is deleted after that");
        assert_eq!(*field.text.borrow(), "one!");
    }

    #[test]
    fn a_click_that_left_the_cursor_after_the_words_changes_nothing() {
        let (field, mut typist) = typing("> ");
        assert!(typist.show("one"));
        field.revision.set(1);
        assert!(typist.show("one two"));
        assert_eq!(*field.text.borrow(), "> one two");
        field.revision.set(2);
        field.unreadable.set(true);
        assert!(!typist.show("one"), "a field that can't say is not edited");
        assert_eq!(*field.text.borrow(), "> one two");
    }

    #[test]
    fn a_click_before_the_first_word_only_moves_where_it_starts() {
        let (field, mut typist) = typing("");
        field.revision.set(4);
        field.unreadable.set(true);
        assert!(typist.show("one"));
        assert_eq!(*field.text.borrow(), "one");
    }
}
