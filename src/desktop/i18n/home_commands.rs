//! Labs › Home Assistant commands' strings: the card that turns the lab on,
//! and the History kind its entries carry. Kept beside the main table so it
//! stays under the source cap, like `middle_mouse`.
//!
//! Not yet reviewed by native speakers, like their neighbouring tables.

/// Columns: Polish, Chinese (Simplified), Japanese, German, Spanish, Ukrainian.
#[rustfmt::skip]
pub(super) const TRANSLATIONS: &[(&str, [&str; 6])] = &[
    ("Home Assistant commands", ["Polecenia Home Assistant", "Home Assistant 命令", "Home Assistant コマンド", "Home-Assistant-Befehle", "Comandos de Home Assistant", "Команди Home Assistant"]),
    ("Say \"Алёша\" and a command, or just a short phrase, and Hex sends it to Home Assistant instead of pasting", ["Powiedz „Алёша” i polecenie albo po prostu krótką frazę, a Hex wyśle ją do Home Assistant zamiast wklejać", "说“Алёша”加命令，或只说一个短句，Hex 会把它发送给 Home Assistant 而不是粘贴", "「Алёша」とコマンドを続けて話す、または短いフレーズだけを話すと、Hex は貼り付けずに Home Assistant へ送信します", "Sag „Алёша“ und einen Befehl oder nur eine kurze Phrase, und Hex schickt sie statt einzufügen an Home Assistant", "Di «Алёша» y un comando, o solo una frase corta, y Hex la envía a Home Assistant en lugar de pegarla", "Скажіть «Алёша» і команду або просто коротку фразу, і Hex надішле її до Home Assistant замість вставлення"]),
    ("Command", ["Polecenie", "命令", "コマンド", "Befehl", "Comando", "Команда"]),
];

pub(super) const FRENCH: &[(&str, &str)] = &[
    ("Home Assistant commands", "Commandes Home Assistant"),
    (
        "Say \"Алёша\" and a command, or just a short phrase, and Hex sends it to Home Assistant instead of pasting",
        "Dites « Алёша » puis une commande, ou juste une phrase courte, et Hex l'envoie à Home Assistant au lieu de la coller",
    ),
    ("Command", "Commande"),
];

pub(super) const PORTUGUESE: &[(&str, &str)] = &[
    ("Home Assistant commands", "Comandos do Home Assistant"),
    (
        "Say \"Алёша\" and a command, or just a short phrase, and Hex sends it to Home Assistant instead of pasting",
        "Diga «Алёша» e um comando, ou apenas uma frase curta, e o Hex a envia para o Home Assistant em vez de colar",
    ),
    ("Command", "Comando"),
];

pub(super) const RUSSIAN: &[(&str, &str)] = &[
    ("Home Assistant commands", "Команды Home Assistant"),
    (
        "Say \"Алёша\" and a command, or just a short phrase, and Hex sends it to Home Assistant instead of pasting",
        "Скажите «Алёша» и команду или просто короткую фразу, и Hex отправит её в Home Assistant вместо вставки",
    ),
    ("Command", "Команда"),
];

pub(super) const HUNGARIAN: &[(&str, &str)] = &[
    ("Home Assistant commands", "Home Assistant parancsok"),
    (
        "Say \"Алёша\" and a command, or just a short phrase, and Hex sends it to Home Assistant instead of pasting",
        "Mondjon ki egy „Алёша” utáni parancsot, vagy csak egy rövid kifejezést, és a Hex a beillesztés helyett a Home Assistantnek küldi",
    ),
    ("Command", "Parancs"),
];
