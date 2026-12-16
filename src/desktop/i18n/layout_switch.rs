//! Labs › Quick layout switch's strings: the card that turns the lab on and
//! the rows under it (the recorded chord and the per-app memory). Kept beside
//! the main table so it stays under the source cap, like `middle_mouse`.
//!
//! Not yet reviewed by native speakers, like their neighbouring tables.

/// Columns: Polish, Chinese (Simplified), Japanese, German, Spanish, Ukrainian.
#[rustfmt::skip]
pub(super) const TRANSLATIONS: &[(&str, [&str; 6])] = &[
    ("Quick layout switch", ["Szybkie przełączanie układu", "快速切换键盘布局", "クイックレイアウト切り替え", "Schneller Tastaturlayout-Wechsel", "Cambio rápido de teclado", "Швидке перемикання розкладки"]),
    ("Record a shortcut that switches to the next keyboard layout, and each app remembers its own", ["Nagraj skrót, który przełącza na następny układ klawiatury, a każda aplikacja zapamiętuje własny", "录制一个快捷键来切换到下一个键盘布局，每个应用都会记住自己的布局", "次のキーボードレイアウトに切り替えるショートカットを登録します。各アプリは自分のレイアウトを覚えています", "Nimm ein Kürzel auf, das zum nächsten Tastaturlayout wechselt; jede App merkt sich ihres", "Graba un atajo que cambia a la siguiente distribución de teclado, y cada app recuerda la suya", "Запишіть сполучення клавіш, щоб переходити до наступної розкладки клавіатури, а кожен додаток пам'ятає свою"]),
    ("Switch shortcut", ["Skrót przełączania", "切换快捷键", "切り替えショートカット", "Wechsel-Kürzel", "Atajo de cambio", "Сполучення перемикання"]),
    ("Nothing switches until a shortcut is recorded", ["Nic nie przełącza się, dopóki nie zostanie nagrany skrót", "在录制快捷键之前不会切换任何内容", "ショートカットを登録するまで何も切り替わりません", "Nichts wechselt, bis ein Kürzel aufgenommen ist", "Nada cambia hasta que se grabe un atajo", "Нічого не перемикається, доки не записано сполучення клавіш"]),
    ("Any shortcut chord, with or without a key; Caps Lock may be its key", ["Dowolna kombinacja skrótu, z klawiszem lub bez; Caps Lock może być jego klawiszem", "任意快捷键组合，可含或不含按键；Caps Lock 也可以作为其中的按键", "キーの有無を問わない任意のショートカットの同時押し。Caps Lock をキーにすることもできます", "Ein beliebiges Kürzel, mit oder ohne Taste; Caps Lock darf die Taste sein", "Cualquier combinación de atajo, con o sin tecla; Caps Lock puede ser la tecla", "Будь-яка комбінація клавіш, з клавішею або без; Caps Lock може бути її клавішею"]),
    ("Remember layout per app", ["Zapamiętuj układ dla każdej aplikacji", "为每个应用记住布局", "アプリごとにレイアウトを記憶", "Layout pro App merken", "Recordar la distribución por app", "Запам'ятовувати розкладку для кожного додатка"]),
    ("Caps Lock dictation is on, so it takes Caps Lock. Record another shortcut, or turn that lab off", ["Dyktowanie Caps Lockiem jest włączone i zajmuje Caps Lock. Nagraj inny skrót albo wyłącz tę funkcję", "Caps Lock 听写已开启并占用了 Caps Lock。请录制其他快捷键，或关闭该功能", "Caps Lock 音声入力がオンで、Caps Lock を使っています。別のショートカットを登録するか、その機能をオフにしてください", "Das Caps-Lock-Diktat ist an und belegt die Feststelltaste. Nimm ein anderes Kürzel auf oder schalte das Lab aus", "El dictado con Bloq Mayús está activado y se queda con Caps Lock. Graba otro atajo o desactiva esa función", "Диктування Caps Lock увімкнене й займає Caps Lock. Запишіть інше сполучення або вимкніть цю функцію"]),
    ("Caps Lock can only switch layouts", ["Caps Lock może tylko przełączać układy", "Caps Lock 只能用于切换布局", "Caps Lock はレイアウトの切り替えにしか使えません", "Caps Lock kann nur Layouts wechseln", "Bloq Mayús solo puede cambiar de teclado", "Caps Lock може лише перемикати розкладки"]),
];

pub(super) const FRENCH: &[(&str, &str)] = &[
    ("Quick layout switch", "Changement de clavier rapide"),
    (
        "Record a shortcut that switches to the next keyboard layout, and each app remembers its own",
        "Enregistrez un raccourci qui passe à la disposition clavier suivante, et chaque app retient la sienne",
    ),
    ("Switch shortcut", "Raccourci de changement"),
    (
        "Nothing switches until a shortcut is recorded",
        "Rien ne change tant qu'aucun raccourci n'est enregistré",
    ),
    (
        "Any shortcut chord, with or without a key; Caps Lock may be its key",
        "N'importe quel raccourci, avec ou sans touche ; Caps Lock peut en être la touche",
    ),
    ("Remember layout per app", "Retenir la disposition par app"),
    (
        "Caps Lock dictation is on, so it takes Caps Lock. Record another shortcut, or turn that lab off",
        "La dictée avec Verr. Maj est activée et s'en réserve la touche. Enregistrez un autre raccourci ou désactivez cette fonction",
    ),
    (
        "Caps Lock can only switch layouts",
        "Verr. Maj ne peut servir qu'à changer de clavier",
    ),
];

pub(super) const PORTUGUESE: &[(&str, &str)] = &[
    ("Quick layout switch", "Troca rápida de teclado"),
    (
        "Record a shortcut that switches to the next keyboard layout, and each app remembers its own",
        "Grave um atalho que muda para a próxima disposição de teclado, e cada app lembra a sua",
    ),
    ("Switch shortcut", "Atalho de troca"),
    (
        "Nothing switches until a shortcut is recorded",
        "Nada muda até gravar um atalho",
    ),
    (
        "Any shortcut chord, with or without a key; Caps Lock may be its key",
        "Qualquer combinação de atalho, com ou sem tecla; Caps Lock pode ser a tecla",
    ),
    ("Remember layout per app", "Lembrar a disposição por app"),
    (
        "Caps Lock dictation is on, so it takes Caps Lock. Record another shortcut, or turn that lab off",
        "O ditado com Caps Lock está ativado e fica com o Caps Lock. Grave outro atalho ou desative essa função",
    ),
    (
        "Caps Lock can only switch layouts",
        "Caps Lock só pode trocar teclados",
    ),
];

pub(super) const RUSSIAN: &[(&str, &str)] = &[
    ("Quick layout switch", "Быстрое переключение раскладки"),
    (
        "Record a shortcut that switches to the next keyboard layout, and each app remembers its own",
        "Запишите сочетание клавиш для переключения на следующую раскладку, а каждое приложение запоминает свою",
    ),
    ("Switch shortcut", "Сочетание переключения"),
    (
        "Nothing switches until a shortcut is recorded",
        "Ничего не переключается, пока не записано сочетание клавиш",
    ),
    (
        "Any shortcut chord, with or without a key; Caps Lock may be its key",
        "Любое сочетание клавиш, с клавишей или без; клавишей может быть Caps Lock",
    ),
    (
        "Remember layout per app",
        "Запоминать раскладку для каждого приложения",
    ),
    (
        "Caps Lock dictation is on, so it takes Caps Lock. Record another shortcut, or turn that lab off",
        "Диктовка Caps Lock включена и занимает Caps Lock. Запишите другое сочетание или выключите эту функцию",
    ),
    (
        "Caps Lock can only switch layouts",
        "Caps Lock может только переключать раскладки",
    ),
];

pub(super) const HUNGARIAN: &[(&str, &str)] = &[
    ("Quick layout switch", "Gyors billentyűzetváltás"),
    (
        "Record a shortcut that switches to the next keyboard layout, and each app remembers its own",
        "Rögzíts egy billentyűparancsot a következő billentyűzetkiosztásra váltáshoz, és minden app megjegyzi a sajátját",
    ),
    ("Switch shortcut", "Váltó billentyűparancs"),
    (
        "Nothing switches until a shortcut is recorded",
        "Semmi nem vált, amíg nem rögzítesz egy billentyűparancsot",
    ),
    (
        "Any shortcut chord, with or without a key; Caps Lock may be its key",
        "Bármely parancsbillentyű-kombináció, billentyűvel vagy anélkül; a Caps Lock is lehet a billentyűje",
    ),
    (
        "Remember layout per app",
        "Kiosztás megjegyzése alkalmazásonként",
    ),
    (
        "Caps Lock dictation is on, so it takes Caps Lock. Record another shortcut, or turn that lab off",
        "A Caps Lock diktálás be van kapcsolva, és lefoglalja a Caps Lockot. Rögzíts másik billentyűparancsot, vagy kapcsold ki ezt a funkciót",
    ),
    (
        "Caps Lock can only switch layouts",
        "A Caps Lock csak billentyűzetváltásra való",
    ),
];

pub(super) const TURKISH: &[(&str, &str)] = &[
    ("Quick layout switch", "Hızlı klavye düzeni değiştirme"),
    (
        "Record a shortcut that switches to the next keyboard layout, and each app remembers its own",
        "Sonraki klavye düzenine geçen bir kısayol kaydedin; her uygulama kendi düzenini hatırlar",
    ),
    ("Switch shortcut", "Geçiş kısayolu"),
    (
        "Nothing switches until a shortcut is recorded",
        "Kısayol kaydedilene kadar hiçbir şey değişmez",
    ),
    (
        "Any shortcut chord, with or without a key; Caps Lock may be its key",
        "Tuşlu veya tuşsuz herhangi bir kısayol; tuşu Caps Lock olabilir",
    ),
    ("Remember layout per app", "Düzeni uygulama başına hatırla"),
    (
        "Caps Lock dictation is on, so it takes Caps Lock. Record another shortcut, or turn that lab off",
        "Caps Lock ile dikte açık, bu nedenle Caps Lock'u o kullanıyor. Başka bir kısayol kaydedin veya bu Labs özelliğini kapatın",
    ),
    (
        "Caps Lock can only switch layouts",
        "Caps Lock yalnızca klavye düzenlerini değiştirebilir",
    ),
];
