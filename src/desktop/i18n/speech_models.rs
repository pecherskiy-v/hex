//! The speech-model picker's blurbs for the fork's own catalog models
//! (GigaAM-Dev, TinyASR), kept here so the language tables stay under the
//! source cap. Columns as in `network_asr`: six for the main table, then
//! French, Portuguese, Russian, Hungarian, and Turkish.

#[rustfmt::skip]
pub(super) const TRANSLATIONS: &[(&str, [&str; 6])] = &[
    ("Russian for developers: IT terms in Latin script", ["Rosyjski dla programistów: terminy IT alfabetem łacińskim", "面向开发者的俄语：IT 术语用拉丁字母书写", "開発者向けのロシア語。IT 用語はラテン文字で", "Russisch für Entwickler: IT-Begriffe in lateinischer Schrift", "Ruso para desarrolladores: términos de TI en letras latinas", "Російська для розробників: IT-терміни латиницею"]),
    ("Russian for developers: IT terms in Latin script. Experimental, with more technical spellings", ["Rosyjski dla programistów: terminy IT alfabetem łacińskim. Eksperymentalny, z większą liczbą zapisów technicznych", "面向开发者的俄语：IT 术语用拉丁字母书写。实验性，包含更多技术拼法", "開発者向けのロシア語。IT 用語はラテン文字で。実験的で、技術用語の綴りをより多く収録", "Russisch für Entwickler: IT-Begriffe in lateinischer Schrift. Experimentell, mit mehr technischen Schreibweisen", "Ruso para desarrolladores: términos de TI en letras latinas. Experimental, con más grafías técnicas", "Російська для розробників: IT-терміни латиницею. Експериментальна, з більшою кількістю технічних написань"]),
    ("Very small: Russian, English, Ukrainian, text as you speak", ["Bardzo mała: rosyjski, angielski, ukraiński, tekst w trakcie mówienia", "非常小：俄语、英语、乌克兰语，边说边出文字", "とても小さい：ロシア語、英語、ウクライナ語、話しながら文字に", "Sehr klein: Russisch, Englisch, Ukrainisch, Text beim Sprechen", "Muy pequeña: ruso, inglés, ucraniano, texto mientras hablas", "Дуже маленька: російська, англійська, українська, текст під час мовлення"]),
];

// Columns: French, Portuguese, Russian, Hungarian, Turkish.
#[rustfmt::skip]
const EXTRA: &[(&str, [&str; 5])] = &[
    ("Russian for developers: IT terms in Latin script", ["Russe pour les développeurs : termes IT en lettres latines", "Russo para desenvolvedores: termos de TI em letras latinas", "Русский для разработчиков: IT-термины латиницей", "Orosz fejlesztőknek: IT-kifejezések latin betűkkel", "Geliştiriciler için Rusça: IT terimleri Latin harfleriyle"]),
    ("Russian for developers: IT terms in Latin script. Experimental, with more technical spellings", ["Russe pour les développeurs : termes IT en lettres latines. Expérimental, avec davantage de graphies techniques", "Russo para desenvolvedores: termos de TI em letras latinas. Experimental, com mais grafias técnicas", "Русский для разработчиков: IT-термины латиницей. Экспериментальная, с большим числом технических написаний", "Orosz fejlesztőknek: IT-kifejezések latin betűkkel. Kísérleti, több műszaki írásmóddal", "Geliştiriciler için Rusça: IT terimleri Latin harfleriyle. Deneysel, daha fazla teknik yazımla"]),
    ("Very small: Russian, English, Ukrainian, text as you speak", ["Très petit : russe, anglais, ukrainien, texte au fil de la parole", "Muito pequeno: russo, inglês, ucraniano, texto enquanto você fala", "Очень маленькая: русский, английский, украинский, текст по ходу речи", "Nagyon kicsi: orosz, angol, ukrán, szöveg beszéd közben", "Çok küçük: Rusça, İngilizce, Ukraynaca, konuşurken metin"]),
];

pub(super) fn extra(
    language: super::screenshots::Language,
) -> impl Iterator<Item = (&'static str, &'static str)> {
    use super::screenshots::Language;
    let column = match language {
        Language::French => 0,
        Language::Portuguese => 1,
        Language::Russian => 2,
        Language::Hungarian => 3,
        Language::Turkish => 4,
    };
    EXTRA
        .iter()
        .map(move |(key, values)| (*key, values[column]))
}
