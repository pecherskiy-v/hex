//! Labs › Quick layout switch's strings: the card that turns the lab on and
//! the rows under it (the key choice, the per-app memory, and the recorded
//! chord). Kept beside the main table so it stays under the source cap, like
//! `middle_mouse`.
//!
//! Not yet reviewed by native speakers, like their neighbouring tables.

/// Columns: Polish, Chinese (Simplified), Japanese, German, Spanish, Ukrainian.
#[rustfmt::skip]
pub(super) const TRANSLATIONS: &[(&str, [&str; 6])] = &[
    ("Quick layout switch", ["Szybkie przełączanie układu", "快速切换键盘布局", "クイックレイアウト切り替え", "Schneller Tastaturlayout-Wechsel", "Cambio rápido de teclado", "Швидке перемикання розкладки"]),
    ("Press a key you choose to switch to the next keyboard layout, and each app remembers its own", ["Naciśnij wybrany klawisz, aby przełączyć na następny układ klawiatury, a każda aplikacja zapamiętuje własny", "按下你选择的按键即可切换到下一个键盘布局，每个应用都会记住自己的布局", "選んだキーを押すと次のキーボードレイアウトに切り替わります。各アプリは自分のレイアウトを覚えています", "Drücke eine Taste deiner Wahl, um zum nächsten Tastaturlayout zu wechseln; jede App merkt sich ihres", "Pulsa una tecla que elijas para cambiar a la siguiente distribución de teclado, y cada app recuerda la suya", "Натисніть вибрану клавішу, щоб перейти до наступної розкладки клавіатури, а кожен додаток пам'ятає свою"]),
    ("Switch key", ["Klawisz przełączania", "切换按键", "切り替えキー", "Wechseltaste", "Tecla de cambio", "Клавіша перемикання"]),
    ("Caps Lock", ["Caps Lock", "Caps Lock", "Caps Lock", "Feststelltaste", "Bloq Mayús", "Caps Lock"]),
    ("Right ⌘", ["Prawy ⌘", "右 ⌘", "右側の ⌘", "Rechtes ⌘", "⌘ derecho", "Правий ⌘"]),
    ("Right ⌥", ["Prawy ⌥", "右 ⌥", "右側の ⌥", "Rechte Wahltaste ⌥", "⌥ derecho", "Правий ⌥"]),
    ("A chord", ["Kombinacja klawiszy", "组合键", "同時押し", "Eine Tastenkombination", "Una combinación", "Комбінація клавіш"]),
    ("Press and release; Caps Lock stays off", ["Naciśnij i puść; Caps Lock pozostaje wyłączony", "按下并松开；Caps Lock 保持关闭", "押して離します。Caps Lock はオンになりません", "Drücken und loslassen; die Feststelltaste bleibt aus", "Pulsa y suelta; Bloq Mayús sigue desactivado", "Натисніть і відпустіть; Caps Lock залишається вимкненим"]),
    ("Tap it alone, no other key between", ["Naciśnij go samodzielnie, bez innych klawiszy", "单独轻点它，中间不按其他键", "他のキーを挟まずに単独でタップします", "Tippe ihn allein, ohne andere Taste dazwischen", "Tócala sola, sin otra tecla entremedias", "Торкніться її окремо, без інших клавіш між"]),
    ("Any shortcut chord, with or without a key", ["Dowolna kombinacja skrótu, z klawiszem lub bez", "任意快捷键组合，可含或不含按键", "キーの有無を問わない任意のショートカットの同時押し", "Ein beliebiges Kürzel, mit oder ohne Taste", "Cualquier combinación de atajo, con o sin tecla", "Будь-яка комбінація клавіш, з клавішею або без неї"]),
    ("Remember layout per app", ["Zapamiętuj układ dla każdej aplikacji", "为每个应用记住布局", "アプリごとにレイアウトを記憶", "Layout pro App merken", "Recordar la distribución por app", "Запам'ятовувати розкладку для кожного додатка"]),
    ("Chord", ["Kombinacja", "组合键", "同時押し", "Kombination", "Combinación", "Комбінація"]),
    ("Caps Lock dictation is on, so it takes Caps Lock. Choose another key, or turn that lab off", ["Dyktowanie Caps Lockiem jest włączone i zajmuje Caps Lock. Wybierz inny klawisz albo wyłącz tę funkcję", "Caps Lock 听写已开启并占用了 Caps Lock。请选择其他按键，或关闭该功能", "Caps Lock 音声入力がオンで、Caps Lock を使っています。別のキーを選ぶか、その機能をオフにしてください", "Das Caps-Lock-Diktat ist an und belegt die Feststelltaste. Wähle eine andere Taste oder schalte das Lab aus", "El dictado con Bloq Mayús está activado y se queda con Caps Lock. Elige otra tecla o desactiva esa función", "Диктування Caps Lock увімкнене й займає Caps Lock. Виберіть іншу клавішу або вимкніть цю функцію"]),
];

pub(super) const FRENCH: &[(&str, &str)] = &[
    ("Quick layout switch", "Changement de clavier rapide"),
    (
        "Press a key you choose to switch to the next keyboard layout, and each app remembers its own",
        "Appuyez sur la touche de votre choix pour passer à la disposition clavier suivante, et chaque app retient la sienne",
    ),
    ("Switch key", "Touche de changement"),
    ("Caps Lock", "Verr. Maj"),
    ("Right ⌘", "⌘ droit"),
    ("Right ⌥", "⌥ droit"),
    ("A chord", "Une combinaison"),
    (
        "Press and release; Caps Lock stays off",
        "Appuyez puis relâchez ; Verr. Maj reste désactivé",
    ),
    (
        "Tap it alone, no other key between",
        "Touchez-la seule, sans autre touche entre-temps",
    ),
    (
        "Any shortcut chord, with or without a key",
        "N'importe quel raccourci, avec ou sans touche",
    ),
    ("Remember layout per app", "Retenir la disposition par app"),
    ("Chord", "Combinaison"),
    (
        "Caps Lock dictation is on, so it takes Caps Lock. Choose another key, or turn that lab off",
        "La dictée avec Verr. Maj est activée et s'en réserve la touche. Choisissez une autre touche ou désactivez cette fonction",
    ),
];

pub(super) const PORTUGUESE: &[(&str, &str)] = &[
    ("Quick layout switch", "Troca rápida de teclado"),
    (
        "Press a key you choose to switch to the next keyboard layout, and each app remembers its own",
        "Pressione uma tecla que você escolher para mudar para a próxima disposição de teclado, e cada app lembra a sua",
    ),
    ("Switch key", "Tecla de troca"),
    ("Caps Lock", "Caps Lock"),
    ("Right ⌘", "⌘ direito"),
    ("Right ⌥", "⌥ direito"),
    ("A chord", "Uma combinação"),
    (
        "Press and release; Caps Lock stays off",
        "Pressione e solte; o Caps Lock continua desativado",
    ),
    (
        "Tap it alone, no other key between",
        "Toque nele sozinho, sem outra tecla no meio",
    ),
    (
        "Any shortcut chord, with or without a key",
        "Qualquer combinação de atalho, com ou sem tecla",
    ),
    ("Remember layout per app", "Lembrar a disposição por app"),
    ("Chord", "Combinação"),
    (
        "Caps Lock dictation is on, so it takes Caps Lock. Choose another key, or turn that lab off",
        "O ditado com Caps Lock está ativado e fica com o Caps Lock. Escolha outra tecla ou desative essa função",
    ),
];

pub(super) const RUSSIAN: &[(&str, &str)] = &[
    ("Quick layout switch", "Быстрое переключение раскладки"),
    (
        "Press a key you choose to switch to the next keyboard layout, and each app remembers its own",
        "Нажмите выбранную клавишу, чтобы переключиться на следующую раскладку клавиатуры, а каждое приложение запоминает свою",
    ),
    ("Switch key", "Клавиша переключения"),
    ("Caps Lock", "Caps Lock"),
    ("Right ⌘", "Правая ⌘"),
    ("Right ⌥", "Правая ⌥"),
    ("A chord", "Сочетание клавиш"),
    (
        "Press and release; Caps Lock stays off",
        "Нажмите и отпустите; Caps Lock остаётся выключенным",
    ),
    (
        "Tap it alone, no other key between",
        "Нажмите её отдельно, без других клавиш между",
    ),
    (
        "Any shortcut chord, with or without a key",
        "Любое сочетание клавиш, с клавишей или без",
    ),
    (
        "Remember layout per app",
        "Запоминать раскладку для каждого приложения",
    ),
    ("Chord", "Сочетание"),
    (
        "Caps Lock dictation is on, so it takes Caps Lock. Choose another key, or turn that lab off",
        "Диктовка Caps Lock включена и занимает Caps Lock. Выберите другую клавишу или выключите эту функцию",
    ),
];

pub(super) const HUNGARIAN: &[(&str, &str)] = &[
    ("Quick layout switch", "Gyors billentyűzetváltás"),
    (
        "Press a key you choose to switch to the next keyboard layout, and each app remembers its own",
        "Nyomd meg a választott billentyűt a következő billentyűzetkiosztásra váltáshoz, és minden app megjegyzi a sajátját",
    ),
    ("Switch key", "Váltóbillentyű"),
    ("Caps Lock", "Caps Lock"),
    ("Right ⌘", "Jobb ⌘"),
    ("Right ⌥", "Jobb ⌥"),
    ("A chord", "Egy kombináció"),
    (
        "Press and release; Caps Lock stays off",
        "Nyomd le és engedd fel; a Caps Lock kikapcsolva marad",
    ),
    (
        "Tap it alone, no other key between",
        "Érintsd meg egyedül, közben más billentyű nélkül",
    ),
    (
        "Any shortcut chord, with or without a key",
        "Bármely parancsbillentyű-kombináció, billentyűvel vagy anélkül",
    ),
    (
        "Remember layout per app",
        "Kiosztás megjegyzése alkalmazásonként",
    ),
    ("Chord", "Kombináció"),
    (
        "Caps Lock dictation is on, so it takes Caps Lock. Choose another key, or turn that lab off",
        "A Caps Lock diktálás be van kapcsolva, és lefoglalja a Caps Lockot. Válassz másik billentyűt, vagy kapcsold ki ezt a funkciót",
    ),
];
