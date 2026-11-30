//! Labs › Home Assistant commands' short-phrase classifier: the pure
//! signals that make a transcript — one already short enough — look like a
//! command to a smart home, so only command-shaped dictations reach Home
//! Assistant's conversation API and everything else pastes as a normal
//! dictation (`crate::dictation::home_command` decides with it). A phrase
//! that looks like no command ("привет", "сейчас закину задание, соберём",
//! "да, ставь") never asks Home Assistant at all.
//!
//! Text is matched as the classifier sees it: lowercase, ё as е, each
//! word's edge punctuation gone. A phrase looks like a command when it
//! - opens with a command verb ("включи свет", "выключите кондиционер",
//!   "включить люстру"),
//! - names a smart-home thing anywhere ("свет", "чайник", "жалюзи"),
//! - says the climate in a word or two ("жарко", "потеплее", "душно"),
//! - or sets a number against «градус» or «процент» ("22 градуса", "на
//!   двадцать процентов").
//!
//! Or, given Home Assistant's own area and device names, it names one of
//! those beside a verb or object ("на кухне поставь чай"); a place alone
//! ("кухня", "поехали на кухню") never does. Russian inflection is matched
//! by stem, as the room switch matches areas: a word names an entry when
//! it is the entry or opens with the entry less its last one or two
//! characters, so "лампу" names "лампа" and "спальне" names "спальня".

/// The verbs a command opens with, in the forms a person says one in:
/// the imperative ("включи"), the infinitive ("включить"), and the polite
/// imperative ("включите").
const VERBS: &[&str] = &[
    "включи",
    "включить",
    "включите",
    "выключи",
    "выключить",
    "выключите",
    "сделай",
    "сделать",
    "сделайте",
    "поставь",
    "поставить",
    "поставьте",
    "установи",
    "установить",
    "установите",
    "открой",
    "открыть",
    "откройте",
    "закрой",
    "закрыть",
    "закройте",
    "убавь",
    "убавить",
    "убавьте",
    "прибавь",
    "прибавить",
    "прибавьте",
    "добавь",
    "добавить",
    "добавьте",
    "подними",
    "поднять",
    "поднимите",
    "опусти",
    "опустить",
    "опустите",
    "зажги",
    "зажечь",
    "зажгите",
    "погаси",
    "погасить",
    "погасите",
    "запусти",
    "запустить",
    "запустите",
    "останови",
    "остановить",
    "остановите",
    "переключи",
    "переключить",
    "переключите",
];

/// The things a smart home holds, as a person names them: a word anywhere
/// in the phrase ("выключи споты", "кондиционер в спальне", "жалюзи").
const OBJECTS: &[&str] = &[
    "свет",
    "лампа",
    "лампочка",
    "светильник",
    "люстра",
    "споты",
    "лента",
    "подсветка",
    "ночник",
    "яркость",
    "кондиционер",
    "кондер",
    "климат",
    "температура",
    "градус",
    "отопление",
    "батарея",
    "обогрев",
    "пол",
    "штора",
    "жалюзи",
    "розетка",
    "чайник",
    "кофемашина",
    "пылесос",
    "музыка",
    "громкость",
    "телевизор",
    "телик",
    "вентилятор",
    "вытяжка",
    "увлажнитель",
];

/// The short words that say the climate — or ask for one change of it —
/// without naming a thing ("жарко", "потеплее", "проветри комнату"), with
/// the spoken brightness and volume steps such a phrase may come down to
/// ("ярче", "потемнее", "погромче", "потише").
const CLIMATE: &[&str] = &[
    "теплее",
    "потеплее",
    "похолоднее",
    "холоднее",
    "прохладнее",
    "жарко",
    "холодно",
    "зябко",
    "душно",
    "проветри",
    "проветрить",
    "проветрите",
    "поярче",
    "потемнее",
    "ярче",
    "темнее",
    "погромче",
    "потише",
    "громче",
    "тише",
];

/// The numerals a speech model may write out instead of digits, for a
/// number beside «градус» or «процент» ("двадцать два градуса").
const NUMERALS: &[&str] = &[
    "ноль",
    "один",
    "одна",
    "одно",
    "два",
    "две",
    "три",
    "четыре",
    "пять",
    "шесть",
    "семь",
    "восемь",
    "девять",
    "десять",
    "одиннадцать",
    "двенадцать",
    "тринадцать",
    "четырнадцать",
    "пятнадцать",
    "шестнадцать",
    "семнадцать",
    "восемнадцать",
    "девятнадцать",
    "двадцать",
    "тридцать",
    "сорок",
    "пятьдесят",
    "шестьдесят",
    "семьдесят",
    "восемьдесят",
    "девяносто",
    "сто",
    "двести",
    "триста",
    "четыреста",
    "пятьсот",
    "шестьсот",
    "семьсот",
    "восемьсот",
    "девятьсот",
];

/// `text` as the classifier (and the room switch) sees it: lowercase, ё as
/// е, each word's edge punctuation gone, single spaces between words.
pub(super) fn normalize(text: &str) -> String {
    text.to_lowercase()
        .replace('ё', "е")
        .split_whitespace()
        .map(|word| word.trim_matches(|c: char| !c.is_alphanumeric()))
        .filter(|word| !word.is_empty())
        .collect::<Vec<_>>()
        .join(" ")
}

/// Whether a short `text` looks like a command to a smart home: it opens
/// with a command verb, names a smart-home thing, says the climate, or
/// sets a number of degrees or percent. A phrase with none of these —
/// "привет", "спасибо", "сейчас закину задание, соберём" — is an ordinary
/// dictation, whatever its word count. (The sending side works through
/// [`looks_like_home_command_with`], with the names it cached.)
#[cfg_attr(not(test), allow(dead_code))]
pub(crate) fn looks_like_home_command(text: &str) -> bool {
    looks_like_home_command_with(text, &[])
}

/// [`looks_like_home_command`] with Home Assistant's own area and device
/// names to match, as the caller cached them: one of those names beside a
/// verb or object also reads as a command ("на кухне поставь чай"), while
/// a place alone never does ("кухня", "поехали на кухню"). `names` may be
/// empty — a Home Assistant that couldn't be read leaves the classifier on
/// its built-in words alone.
pub(crate) fn looks_like_home_command_with(text: &str, names: &[String]) -> bool {
    let normalized = normalize(text);
    let words: Vec<&str> = normalized
        .split(' ')
        .filter(|word| !word.is_empty())
        .collect();
    let Some(first) = words.first() else {
        return false;
    };
    if is_any(first, VERBS) {
        return true;
    }
    let names_a_thing = words.iter().any(|word| is_any(word, OBJECTS));
    if names_a_thing || words.iter().any(|word| is_any(word, CLIMATE)) || names_a_setting(&words) {
        return true;
    }
    // A known area or device counts only beside a verb or object.
    names_a_place(&words, names) && (names_a_thing || words.iter().any(|word| is_any(word, VERBS)))
}

/// Whether the spoken `word` is the dictionary `entry`, or an inflected
/// form of it: Russian case endings change a word's tail, so the word also
/// names the entry when it opens with the entry itself (while the entry is
/// at least four characters, so "положи" never names "пол") or with the
/// entry less its last one or two characters, each stem only while at
/// least four characters remain — "лампу" names "лампа", "спальне" names
/// "спальня", "закрыл" names "закрой".
fn is_word(word: &str, entry: &str) -> bool {
    if word == entry {
        return true;
    }
    let characters: Vec<char> = entry.chars().collect();
    let stem = |drop: usize| {
        (characters.len() >= drop + 4).then(|| {
            characters[..characters.len() - drop]
                .iter()
                .collect::<String>()
        })
    };
    (characters.len() >= 4 && word.starts_with(entry))
        || [stem(1), stem(2)]
            .into_iter()
            .flatten()
            .any(|stem| word.starts_with(&stem))
}

/// Whether `word` names any of `entries`.
fn is_any(word: &str, entries: &[&str]) -> bool {
    entries.iter().any(|entry| is_word(word, entry))
}

/// Whether a number sits beside «градус» or «процент», in either order:
/// the shape of a climate or brightness setting ("22 градуса", "поставь на
/// двадцать градусов", "убавь на десять процентов").
fn names_a_setting(words: &[&str]) -> bool {
    words.windows(2).any(|pair| {
        (is_number(pair[0]) && is_unit(pair[1])) || (is_unit(pair[0]) && is_number(pair[1]))
    })
}

/// Whether `word` writes a number: any digits, or a spoken numeral.
fn is_number(word: &str) -> bool {
    word.chars().any(|c| c.is_ascii_digit()) || NUMERALS.contains(&word)
}

/// Whether `word` is «градус» or «процент», in any case ending.
fn is_unit(word: &str) -> bool {
    word.starts_with("градус") || word.starts_with("процент")
}

/// Whether any word of the phrase names one of Home Assistant's `names`,
/// any word of a name matching — "в спальне" names "Спальня", and
/// "поставь чай" names an area called "Кухня" once the verb beside it
/// makes the phrase a command.
fn names_a_place(words: &[&str], names: &[String]) -> bool {
    names.iter().any(|name| {
        normalize(name)
            .split(' ')
            .filter(|word| !word.is_empty())
            .any(|part| words.iter().any(|word| is_word(word, part)))
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The phrase table: what a person dictates, and whether it should
    /// reach Home Assistant without the wake word.
    #[test]
    fn phrases_sort_into_commands_and_ordinary_dictations() {
        for (text, command) in [
            // A command verb opens each of these.
            ("включи свет", true),
            ("Выключи кондиционер", true),
            ("включить люстру", true),
            ("выключите споты, пожалуйста", true),
            ("сделай потише", true),
            ("поставь музыку", true),
            ("установи температуру двадцать два", true),
            ("открой шторы", true),
            ("закрой жалюзи", true),
            ("убавь яркость", true),
            ("прибавь громкость", true),
            ("добавь немного света", true),
            ("подними температуру", true),
            ("опусти ленту", true),
            ("зажги свет", true),
            ("погаси лампу", true),
            ("запусти пылесос", true),
            ("останови музыку", true),
            ("переключи телевизор", true),
            ("включи вентилятор в ванной", true),
            ("выключи отопление", true),
            ("выключи розетку", true),
            ("включи ленту за телевизором", true),
            // A smart-home thing anywhere in the phrase.
            ("свет на кухне", true),
            ("чайник выключи", true),
            ("кондиционер в спальне", true),
            ("жалюзи", true),
            ("пылесос", true),
            ("тёплый пол", true),
            ("лампочку поменять", true),
            ("включи климат", true),
            ("кондер", true),
            // The climate, said shortly.
            ("жарко", true),
            ("холодно", true),
            ("душно, проветри", true),
            ("потеплее", true),
            ("прохладнее, пожалуйста", true),
            ("теплее", true),
            ("похолоднее", true),
            ("холоднее", true),
            ("проветри комнату", true),
            ("зябко", true),
            // A number against «градус» or «процент».
            ("22 градуса", true),
            ("поставь на двадцать градусов", true),
            ("убавь на десять процентов", true),
            ("двадцать два градуса", true),
            ("градусов двадцать", true),
            ("на 50 процентов", true),
            // None of the signals: ordinary dictations, whatever their
            // word count.
            ("привет", false),
            ("сейчас закину задание, соберём", false),
            ("да, ставь", false),
            ("спасибо", false),
            ("ок", false),
            ("хорошо, идёт", false),
            ("как дела", false),
            ("напиши письмо маме", false),
            ("отправь сообщение в чат", false),
            ("напомни позвонить маме", false),
            ("закину денег на телефон", false),
            ("один два три четыре пять шесть", false),
            ("двадцать два", false),
            ("полчаса подожди", false),
            ("положи трубку", false),
            ("поехали обедать в час", false),
            ("", false),
            ("   ", false),
        ] {
            assert_eq!(looks_like_home_command(text), command, "{text}");
        }
    }

    /// The signals survive the casing, ё, and punctuation a speech model
    /// writes around them.
    #[test]
    fn signals_survive_case_spelling_and_punctuation() {
        for text in [
            "Включи свет!",
            "ВКЛЮЧИ СВЕТ",
            "ёлка, включи ленту",
            "выключи, пожалуйста, кондиционер.",
            "Жарко.",
            "поставь 22 градуса,",
        ] {
            assert!(looks_like_home_command(text), "{text}");
        }
    }

    /// A known area or device names a command only beside a verb or
    /// object; a place alone — or with neither — stays a dictation, and an
    /// empty name list leaves the classifier on its built-in words.
    #[test]
    fn a_known_place_needs_a_verb_or_object_beside_it() {
        let names = ["Спальня", "Кухня", "Робот-пылесос"]
            .into_iter()
            .map(str::to_owned)
            .collect::<Vec<_>>();
        for (text, command) in [
            ("на кухне поставь чай", true),
            ("в спальне выключи торшер", true),
            ("кухня", false),
            ("поехали на кухню", false),
            ("я на кухне", false),
            ("спальня, пора спать", false),
        ] {
            assert_eq!(
                looks_like_home_command_with(text, &names),
                command,
                "{text}"
            );
        }
        // Without the names, only a verb or object decides: "поставь"
        // doesn't open the phrase, and "чай" names no thing.
        assert!(!looks_like_home_command_with("на кухне поставь чай", &[]));
        // A device name works the same way.
        assert!(looks_like_home_command_with(
            "робот-пылесос останови",
            &names
        ));
        assert!(!looks_like_home_command_with(
            "робот-пылесос молодец",
            &names
        ));
    }

    /// Inflected forms match by stem, and short entries don't match words
    /// that merely open like them.
    #[test]
    fn words_match_through_case_endings_but_not_every_prefix() {
        for (word, entry, matches) in [
            ("лампу", "лампа", true),
            ("спальне", "спальня", true),
            ("закрыл", "закрой", true),
            ("градусов", "градус", true),
            ("шторы", "штора", true),
            ("включил", "включи", true),
            // "пол" is too short to match by prefix: "положи" and
            // "полчаса" stay ordinary words.
            ("положи", "пол", false),
            ("полчаса", "пол", false),
            ("полу", "пол", false),
            ("пол", "пол", true),
        ] {
            assert_eq!(is_word(word, entry), matches, "{word} vs {entry}");
        }
    }

    /// The setting signal needs the unit beside the number, in either
    /// order.
    #[test]
    fn a_number_alone_is_no_setting() {
        assert!(looks_like_home_command("поставь 22 градуса"));
        assert!(looks_like_home_command("двадцать процентов"));
        assert!(!looks_like_home_command("двадцать два"));
        assert!(!looks_like_home_command("проценты выполнения"));
    }
}
