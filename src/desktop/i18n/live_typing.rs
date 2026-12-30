//! Labs › Live typing's Set up card on macOS: the button that installs
//! Hex's keyboards, what it found, and where macOS's own Caps Lock switching
//! is turned on. Kept
//! beside the main table so it and the one-language tables stay under the
//! source cap. The macOS checkbox is named as macOS
//! names it in each language.
//!
//! Not yet reviewed by native speakers, like their neighbouring tables.

/// Columns: Polish, Chinese (Simplified), Japanese, German, Spanish, Ukrainian.
#[rustfmt::skip]
pub(super) const TRANSLATIONS: &[(&str, [&str; 6])] = &[
    ("Set up Russian — HexRU and English — HexRU", ["Konfiguruj Russian — HexRU i English — HexRU", "设置 Russian — HexRU 和 English — HexRU", "Russian — HexRU と English — HexRU を設定", "Russian — HexRU und English — HexRU einrichten", "Configurar Russian — HexRU y English — HexRU", "Налаштувати Russian — HexRU і English — HexRU"]),
    ("Setting up…", ["Konfigurowanie…", "正在设置…", "設定中…", "Wird eingerichtet…", "Configurando…", "Налаштовування…"]),
    ("Couldn't set up Hex's keyboards: {}", ["Nie udało się skonfigurować klawiatur Hexa: {}", "无法设置 Hex 的键盘：{}", "Hex のキーボードを設定できませんでした：{}", "Hexs Tastaturen konnten nicht eingerichtet werden: {}", "No se pudieron configurar los teclados de Hex: {}", "Не вдалося налаштувати клавіатури Hex: {}"]),
    ("Both Russian — HexRU and English — HexRU are on", ["Russian — HexRU i English — HexRU są włączone", "Russian — HexRU 和 English — HexRU 均已开启", "Russian — HexRU と English — HexRU の両方がオンです", "Russian — HexRU und English — HexRU sind eingeschaltet", "Russian — HexRU y English — HexRU están activados", "Russian — HexRU і English — HexRU увімкнено"]),
    ("Only Russian — HexRU is on", ["Włączona jest tylko Russian — HexRU", "仅开启了 Russian — HexRU", "Russian — HexRU のみオンです", "Nur Russian — HexRU ist eingeschaltet", "Solo Russian — HexRU está activado", "Увімкнено лише Russian — HexRU"]),
    ("Only English — HexRU is on", ["Włączona jest tylko English — HexRU", "仅开启了 English — HexRU", "English — HexRU のみオンです", "Nur English — HexRU ist eingeschaltet", "Solo English — HexRU está activado", "Увімкнено лише English — HexRU"]),
    ("Neither is on yet", ["Żadna nie jest jeszcze włączona", "两者都尚未开启", "どちらもまだオフです", "Noch keine von beiden ist eingeschaltet", "Ninguna está activada todavía", "Жодну ще не увімкнено"]),
    ("macOS doesn't list them yet: log out and in, then add them under System Settings › Keyboard › Input Sources", ["macOS nie pokazuje ich jeszcze: wyloguj się i zaloguj ponownie, a potem dodaj je w Ustawieniach systemowych › Klawiatura › Źródła wprowadzania", "macOS 尚未列出它们：请注销并重新登录，然后在“系统设置 › 键盘 › 输入法”中添加", "macOS にはまだ表示されていません。ログアウトしてから再ログインし、「システム設定 › キーボード › 入力ソース」で追加してください", "macOS führt sie noch nicht auf: melde dich ab und wieder an und füge sie dann unter Systemeinstellungen › Tastatur › Eingabequellen hinzu", "macOS aún no las muestra: cierra la sesión y vuelve a iniciarla, después añádelas en Ajustes del Sistema › Teclado › Fuentes de entrada", "macOS їх ще не показує: вийдіть із системи та увійдіть знову, потім додайте їх у Системних параметрах › Клавіатура › Джерела вводу"]),
    ("Add the missing one under System Settings › Keyboard › Input Sources", ["Dodaj brakującą w Ustawieniach systemowych › Klawiatura › Źródła wprowadzania", "在“系统设置 › 键盘 › 输入法”中添加缺少的那个", "足りない方を「システム設定 › キーボード › 入力ソース」で追加してください", "Füge die fehlende unter Systemeinstellungen › Tastatur › Eingabequellen hinzu", "Añade la que falta en Ajustes del Sistema › Teclado › Fuentes de entrada", "Додайте відсутню в Системних параметрах › Клавіатура › Джерела вводу"]),
    ("Caps Lock switches between them once “Use the Caps Lock key to switch to and from …” is on under System Settings › Keyboard › Input Sources › Edit…", ["Klawisz Caps Lock przełącza je, gdy w Ustawieniach systemowych › Klawiatura › Źródła wprowadzania › Edycja… włączono „Włączaj i wyłączaj układ …, używając klawisza Caps Lock.”", "在“系统设置 › 键盘 › 输入法 › 编辑…”中开启“使用大写锁定键切换“…”输入法”后，大写锁定键即可在它们之间切换", "「システム設定 › キーボード › 入力ソース › 編集…」で「Caps Lockキーで…入力モードと切り替える」をオンにすると、Caps Lockキーで切り替えられます", "Die Feststelltaste wechselt zwischen ihnen, sobald unter Systemeinstellungen › Tastatur › Eingabequellen › Bearbeiten … „Verwende die Feststelltaste, um zu und von … zu wechseln“ eingeschaltet ist", "La tecla de bloqueo de mayúsculas cambia entre ellas cuando en Ajustes del Sistema › Teclado › Fuentes de entrada › Editar… está activado «Usar la tecla de bloqueo de mayúsculas para activar o desactivar …»", "Caps Lock перемикає між ними, коли в Системних параметрах › Клавіатура › Джерела вводу › Змінити… увімкнено «Вмикати і вимикати розкладку «…» клавішею Caps Lock»"]),
];

pub(super) const FRENCH: &[(&str, &str)] = &[
    (
        "Set up Russian — HexRU and English — HexRU",
        "Configurer Russian — HexRU et English — HexRU",
    ),
    ("Setting up…", "Configuration…"),
    (
        "Couldn't set up Hex's keyboards: {}",
        "Impossible de configurer les claviers de Hex : {}",
    ),
    (
        "Both Russian — HexRU and English — HexRU are on",
        "Russian — HexRU et English — HexRU sont activés",
    ),
    (
        "Only Russian — HexRU is on",
        "Seul Russian — HexRU est activé",
    ),
    (
        "Only English — HexRU is on",
        "Seul English — HexRU est activé",
    ),
    ("Neither is on yet", "Aucune n'est encore activée"),
    (
        "macOS doesn't list them yet: log out and in, then add them under System Settings › Keyboard › Input Sources",
        "macOS ne les liste pas encore : déconnectez-vous et reconnectez-vous, puis ajoutez-les dans Réglages Système › Clavier › Méthodes de saisie",
    ),
    (
        "Add the missing one under System Settings › Keyboard › Input Sources",
        "Ajoutez la manquante dans Réglages Système › Clavier › Méthodes de saisie",
    ),
    (
        "Caps Lock switches between them once “Use the Caps Lock key to switch to and from …” is on under System Settings › Keyboard › Input Sources › Edit…",
        "Verrouillage des majuscules bascule entre elles une fois « Utiliser la touche Verrouillage des majuscules pour activer ou désactiver … » activé sous Réglages Système › Clavier › Méthodes de saisie › Modifier…",
    ),
];

pub(super) const PORTUGUESE: &[(&str, &str)] = &[
    (
        "Set up Russian — HexRU and English — HexRU",
        "Configurar Russian — HexRU e English — HexRU",
    ),
    ("Setting up…", "Configurando…"),
    (
        "Couldn't set up Hex's keyboards: {}",
        "Não foi possível configurar os teclados do Hex: {}",
    ),
    (
        "Both Russian — HexRU and English — HexRU are on",
        "Russian — HexRU e English — HexRU estão ativados",
    ),
    (
        "Only Russian — HexRU is on",
        "Apenas Russian — HexRU está ativado",
    ),
    (
        "Only English — HexRU is on",
        "Apenas English — HexRU está ativado",
    ),
    ("Neither is on yet", "Nenhuma está ativada ainda"),
    (
        "macOS doesn't list them yet: log out and in, then add them under System Settings › Keyboard › Input Sources",
        "O macOS ainda não as lista: saia da sessão e entre de novo, depois adicione-as em Ajustes do Sistema › Teclado › Layouts de Teclado",
    ),
    (
        "Add the missing one under System Settings › Keyboard › Input Sources",
        "Adicione a que falta em Ajustes do Sistema › Teclado › Layouts de Teclado",
    ),
    (
        "Caps Lock switches between them once “Use the Caps Lock key to switch to and from …” is on under System Settings › Keyboard › Input Sources › Edit…",
        "A tecla Caps Lock alterna entre elas quando “Usar a tecla Caps Lock para alternar com …” está ativado em Ajustes do Sistema › Teclado › Layouts de Teclado › Editar…",
    ),
];

pub(super) const RUSSIAN: &[(&str, &str)] = &[
    (
        "Set up Russian — HexRU and English — HexRU",
        "Настроить Русская — HexRU и Английская — HexRU",
    ),
    ("Setting up…", "Настройка…"),
    (
        "Couldn't set up Hex's keyboards: {}",
        "Не удалось настроить клавиатуры Hex: {}",
    ),
    (
        "Both Russian — HexRU and English — HexRU are on",
        "Включены обе раскладки: Русская — HexRU и Английская — HexRU",
    ),
    (
        "Only Russian — HexRU is on",
        "Включена только Русская — HexRU",
    ),
    (
        "Only English — HexRU is on",
        "Включена только Английская — HexRU",
    ),
    ("Neither is on yet", "Ни одна ещё не включена"),
    (
        "macOS doesn't list them yet: log out and in, then add them under System Settings › Keyboard › Input Sources",
        "macOS их ещё не показывает: выйдите из системы и войдите снова, затем добавьте их в Системных настройках › Клавиатура › Источники ввода",
    ),
    (
        "Add the missing one under System Settings › Keyboard › Input Sources",
        "Добавьте недостающую в Системных настройках › Клавиатура › Источники ввода",
    ),
    (
        "Caps Lock switches between them once “Use the Caps Lock key to switch to and from …” is on under System Settings › Keyboard › Input Sources › Edit…",
        "Caps Lock переключает между ними, когда в Системных настройках › Клавиатура › Источники ввода › «Изменить…» включено «Использовать клавишу Caps Lock для переключения на … и обратно»",
    ),
];

pub(super) const HUNGARIAN: &[(&str, &str)] = &[
    (
        "Set up Russian — HexRU and English — HexRU",
        "A Russian — HexRU és a English — HexRU beállítása",
    ),
    ("Setting up…", "Beállítás…"),
    (
        "Couldn't set up Hex's keyboards: {}",
        "A Hex billentyűzetei nem állíthatók be: {}",
    ),
    (
        "Both Russian — HexRU and English — HexRU are on",
        "A Russian — HexRU és a English — HexRU is be van kapcsolva",
    ),
    (
        "Only Russian — HexRU is on",
        "Csak a Russian — HexRU van bekapcsolva",
    ),
    (
        "Only English — HexRU is on",
        "Csak a English — HexRU van bekapcsolva",
    ),
    ("Neither is on yet", "Még egy sincs bekapcsolva"),
    (
        "macOS doesn't list them yet: log out and in, then add them under System Settings › Keyboard › Input Sources",
        "A macOS még nem listázza őket: jelentkezz ki és vissza, majd add hozzá őket a Rendszerbeállítások › Billentyűzet › Beviteli források alatt",
    ),
    (
        "Add the missing one under System Settings › Keyboard › Input Sources",
        "Add hozzá a hiányzót a Rendszerbeállítások › Billentyűzet › Beviteli források alatt",
    ),
    (
        "Caps Lock switches between them once “Use the Caps Lock key to switch to and from …” is on under System Settings › Keyboard › Input Sources › Edit…",
        "A Caps Lock billentyűvel váltogathatsz köztük, ha a Rendszerbeállítások › Billentyűzet › Beviteli források › Szerkesztés… alatt be van kapcsolva „A Caps Lock billentyűvel válthat a következőről és a következőre: …”",
    ),
];

pub(super) const TURKISH: &[(&str, &str)] = &[
    (
        "Set up Russian — HexRU and English — HexRU",
        "Russian — HexRU ve English — HexRU'i ayarla",
    ),
    ("Setting up…", "Ayarlanıyor…"),
    (
        "Couldn't set up Hex's keyboards: {}",
        "Hex'in klavyeleri ayarlanamadı: {}",
    ),
    (
        "Both Russian — HexRU and English — HexRU are on",
        "Russian — HexRU ve English — HexRU ikisi de açık",
    ),
    (
        "Only Russian — HexRU is on",
        "Yalnızca Russian — HexRU açık",
    ),
    (
        "Only English — HexRU is on",
        "Yalnızca English — HexRU açık",
    ),
    ("Neither is on yet", "Henüz hiçbiri açık değil"),
    (
        "macOS doesn't list them yet: log out and in, then add them under System Settings › Keyboard › Input Sources",
        "macOS bunları henüz listelemiyor: oturumu kapatıp açın, sonra Sistem Ayarları › Klavye › Giriş Kaynakları bölümüne ekleyin",
    ),
    (
        "Add the missing one under System Settings › Keyboard › Input Sources",
        "Eksik olanı Sistem Ayarları › Klavye › Giriş Kaynakları bölümüne ekleyin",
    ),
    (
        "Caps Lock switches between them once “Use the Caps Lock key to switch to and from …” is on under System Settings › Keyboard › Input Sources › Edit…",
        "Sistem Ayarları › Klavye › Giriş Kaynakları › Düzenle… bölümünde “… ile etkin giriş kaynağı arasında geçiş için Büyük Harf Kilidi tuşunu kullan” açıkken Büyük Harf Kilidi aralarında geçiş yapar",
    ),
];
