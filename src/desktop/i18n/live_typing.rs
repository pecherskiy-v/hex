//! Labs › Live typing's Set up card on macOS: the button that installs
//! Hex's keyboards, what it found, where macOS's own Caps Lock switching is
//! turned on, and the card's note while the keyboards are missing. Kept
//! beside the main table so it and the one-language tables stay under the
//! source cap, like `layout_switch`. The macOS checkbox is named as macOS
//! names it in each language.
//!
//! Not yet reviewed by native speakers, like their neighbouring tables.

/// Columns: Polish, Chinese (Simplified), Japanese, German, Spanish, Ukrainian.
#[rustfmt::skip]
pub(super) const TRANSLATIONS: &[(&str, [&str; 6])] = &[
    ("Hex — Russian and Hex — English aren't set up yet: click Set up, then log out and in if macOS doesn't list them. Until then dictations paste normally", ["Hex — Russian i Hex — English nie są jeszcze skonfigurowane: kliknij Konfiguruj, a jeśli macOS ich nie pokazuje, wyloguj się i zaloguj ponownie. Do tego czasu dyktowania wklejają się normalnie", "尚未设置 Hex — Russian 和 Hex — English：点按“设置”，如果 macOS 尚未列出它们，请注销并重新登录。在此之前，听写会照常粘贴", "Hex — Russian と Hex — English はまだ設定されていません：「設定」をクリックし、macOS に表示されない場合はログアウトしてから再ログインしてください。それまで音声入力は通常どおり貼り付けられます", "Hex — Russian und Hex — English sind noch nicht eingerichtet: klicke Einrichten und melde dich ab und wieder an, falls macOS sie nicht führt. Bis dahin werden Diktate normal eingefügt", "Hex — Russian y Hex — English aún no están configurados: pulsa Configurar y, si macOS no los muestra, cierra la sesión y vuelve a iniciarla. Hasta entonces, los dictados se pegan normalmente", "Hex — Russian і Hex — English ще не налаштовано: натисніть «Налаштувати», а якщо macOS їх не показує, вийдіть із системи та увійдіть знову. Доти диктування вставляються як звичайно"]),
    ("Set up Hex — Russian and Hex — English", ["Konfiguruj Hex — Russian i Hex — English", "设置 Hex — Russian 和 Hex — English", "Hex — Russian と Hex — English を設定", "Hex — Russian und Hex — English einrichten", "Configurar Hex — Russian y Hex — English", "Налаштувати Hex — Russian і Hex — English"]),
    ("Setting up…", ["Konfigurowanie…", "正在设置…", "設定中…", "Wird eingerichtet…", "Configurando…", "Налаштовування…"]),
    ("Couldn't set up Hex's keyboards: {}", ["Nie udało się skonfigurować klawiatur Hexa: {}", "无法设置 Hex 的键盘：{}", "Hex のキーボードを設定できませんでした：{}", "Hexs Tastaturen konnten nicht eingerichtet werden: {}", "No se pudieron configurar los teclados de Hex: {}", "Не вдалося налаштувати клавіатури Hex: {}"]),
    ("Updated the earlier HexInput", ["Zaktualizowano wcześniejszy HexInput", "已更新先前的 HexInput", "以前の HexInput を更新しました", "Das frühere HexInput wurde aktualisiert", "Se actualizó el HexInput anterior", "Попередній HexInput оновлено"]),
    ("Installed HexInput", ["Zainstalowano HexInput", "已安装 HexInput", "HexInput をインストールしました", "HexInput wurde installiert", "HexInput instalado", "HexInput встановлено"]),
    ("HexInput is up to date", ["HexInput jest aktualny", "HexInput 已是最新", "HexInput は最新です", "HexInput ist auf dem neuesten Stand", "HexInput está actualizado", "HexInput актуальний"]),
    ("Both Hex — Russian and Hex — English are on", ["Hex — Russian i Hex — English są włączone", "Hex — Russian 和 Hex — English 均已开启", "Hex — Russian と Hex — English の両方がオンです", "Hex — Russian und Hex — English sind eingeschaltet", "Hex — Russian y Hex — English están activados", "Hex — Russian і Hex — English увімкнено"]),
    ("Only Hex — Russian is on", ["Włączona jest tylko Hex — Russian", "仅开启了 Hex — Russian", "Hex — Russian のみオンです", "Nur Hex — Russian ist eingeschaltet", "Solo Hex — Russian está activado", "Увімкнено лише Hex — Russian"]),
    ("Only Hex — English is on", ["Włączona jest tylko Hex — English", "仅开启了 Hex — English", "Hex — English のみオンです", "Nur Hex — English ist eingeschaltet", "Solo Hex — English está activado", "Увімкнено лише Hex — English"]),
    ("Neither is on yet", ["Żadna nie jest jeszcze włączona", "两者都尚未开启", "どちらもまだオフです", "Noch keine von beiden ist eingeschaltet", "Ninguna está activada todavía", "Жодну ще не увімкнено"]),
    ("macOS doesn't list them yet: log out and in, then add them under System Settings › Keyboard › Input Sources", ["macOS nie pokazuje ich jeszcze: wyloguj się i zaloguj ponownie, a potem dodaj je w Ustawieniach systemowych › Klawiatura › Źródła wprowadzania", "macOS 尚未列出它们：请注销并重新登录，然后在“系统设置 › 键盘 › 输入法”中添加", "macOS にはまだ表示されていません。ログアウトしてから再ログインし、「システム設定 › キーボード › 入力ソース」で追加してください", "macOS führt sie noch nicht auf: melde dich ab und wieder an und füge sie dann unter Systemeinstellungen › Tastatur › Eingabequellen hinzu", "macOS aún no las muestra: cierra la sesión y vuelve a iniciarla, después añádelas en Ajustes del Sistema › Teclado › Fuentes de entrada", "macOS їх ще не показує: вийдіть із системи та увійдіть знову, потім додайте їх у Системних параметрах › Клавіатура › Джерела вводу"]),
    ("Add the missing one under System Settings › Keyboard › Input Sources", ["Dodaj brakującą w Ustawieniach systemowych › Klawiatura › Źródła wprowadzania", "在“系统设置 › 键盘 › 输入法”中添加缺少的那个", "足りない方を「システム設定 › キーボード › 入力ソース」で追加してください", "Füge die fehlende unter Systemeinstellungen › Tastatur › Eingabequellen hinzu", "Añade la que falta en Ajustes del Sistema › Teclado › Fuentes de entrada", "Додайте відсутню в Системних параметрах › Клавіатура › Джерела вводу"]),
    ("Caps Lock switches between them once “Use the Caps Lock key to switch to and from …” is on under System Settings › Keyboard › Input Sources › Edit…", ["Klawisz Caps Lock przełącza je, gdy w Ustawieniach systemowych › Klawiatura › Źródła wprowadzania › Edycja… włączono „Włączaj i wyłączaj układ …, używając klawisza Caps Lock.”", "在“系统设置 › 键盘 › 输入法 › 编辑…”中开启“使用大写锁定键切换“…”输入法”后，大写锁定键即可在它们之间切换", "「システム設定 › キーボード › 入力ソース › 編集…」で「Caps Lockキーで…入力モードと切り替える」をオンにすると、Caps Lockキーで切り替えられます", "Die Feststelltaste wechselt zwischen ihnen, sobald unter Systemeinstellungen › Tastatur › Eingabequellen › Bearbeiten … „Verwende die Feststelltaste, um zu und von … zu wechseln“ eingeschaltet ist", "La tecla de bloqueo de mayúsculas cambia entre ellas cuando en Ajustes del Sistema › Teclado › Fuentes de entrada › Editar… está activado «Usar la tecla de bloqueo de mayúsculas para activar o desactivar …»", "Caps Lock перемикає між ними, коли в Системних параметрах › Клавіатура › Джерела вводу › Змінити… увімкнено «Вмикати і вимикати розкладку «…» клавішею Caps Lock»"]),
];

pub(super) const FRENCH: &[(&str, &str)] = &[
    (
        "Hex — Russian and Hex — English aren't set up yet: click Set up, then log out and in if macOS doesn't list them. Until then dictations paste normally",
        "Hex — Russian et Hex — English ne sont pas encore configurés : cliquez sur Configurer, puis déconnectez-vous et reconnectez-vous si macOS ne les liste pas. D'ici là, les dictées sont collées normalement",
    ),
    (
        "Set up Hex — Russian and Hex — English",
        "Configurer Hex — Russian et Hex — English",
    ),
    ("Setting up…", "Configuration…"),
    (
        "Couldn't set up Hex's keyboards: {}",
        "Impossible de configurer les claviers de Hex : {}",
    ),
    (
        "Updated the earlier HexInput",
        "L'ancien HexInput a été mis à jour",
    ),
    ("Installed HexInput", "HexInput est installé"),
    ("HexInput is up to date", "HexInput est à jour"),
    (
        "Both Hex — Russian and Hex — English are on",
        "Hex — Russian et Hex — English sont activés",
    ),
    ("Only Hex — Russian is on", "Seul Hex — Russian est activé"),
    ("Only Hex — English is on", "Seul Hex — English est activé"),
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
        "Hex — Russian and Hex — English aren't set up yet: click Set up, then log out and in if macOS doesn't list them. Until then dictations paste normally",
        "Hex — Russian e Hex — English ainda não foram configurados: clique em Configurar e, se o macOS não os listar, saia da sessão e entre de novo. Até lá, os ditados são colados normalmente",
    ),
    (
        "Set up Hex — Russian and Hex — English",
        "Configurar Hex — Russian e Hex — English",
    ),
    ("Setting up…", "Configurando…"),
    (
        "Couldn't set up Hex's keyboards: {}",
        "Não foi possível configurar os teclados do Hex: {}",
    ),
    (
        "Updated the earlier HexInput",
        "O HexInput anterior foi atualizado",
    ),
    ("Installed HexInput", "HexInput instalado"),
    ("HexInput is up to date", "O HexInput está atualizado"),
    (
        "Both Hex — Russian and Hex — English are on",
        "Hex — Russian e Hex — English estão ativados",
    ),
    (
        "Only Hex — Russian is on",
        "Apenas Hex — Russian está ativado",
    ),
    (
        "Only Hex — English is on",
        "Apenas Hex — English está ativado",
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
        "Hex — Russian and Hex — English aren't set up yet: click Set up, then log out and in if macOS doesn't list them. Until then dictations paste normally",
        "Hex — Русский и Hex — Английский ещё не настроены: нажмите «Настроить», а если macOS их не показывает, выйдите из системы и войдите снова. До тех пор диктовки вставляются как обычно",
    ),
    (
        "Set up Hex — Russian and Hex — English",
        "Настроить Hex — Русский и Hex — Английский",
    ),
    ("Setting up…", "Настройка…"),
    (
        "Couldn't set up Hex's keyboards: {}",
        "Не удалось настроить клавиатуры Hex: {}",
    ),
    (
        "Updated the earlier HexInput",
        "Ранее установленный HexInput обновлён",
    ),
    ("Installed HexInput", "HexInput установлен"),
    (
        "HexInput is up to date",
        "HexInput обновлён до последней версии",
    ),
    (
        "Both Hex — Russian and Hex — English are on",
        "Включены обе раскладки: Hex — Русский и Hex — Английский",
    ),
    ("Only Hex — Russian is on", "Включена только Hex — Русский"),
    (
        "Only Hex — English is on",
        "Включена только Hex — Английский",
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
        "Hex — Russian and Hex — English aren't set up yet: click Set up, then log out and in if macOS doesn't list them. Until then dictations paste normally",
        "A Hex — Russian és a Hex — English még nincs beállítva: kattints a Beállítás gombra, és ha a macOS nem listázza őket, jelentkezz ki és vissza. Addig a diktálások a szokásos módon illeszkednek be",
    ),
    (
        "Set up Hex — Russian and Hex — English",
        "A Hex — Russian és a Hex — English beállítása",
    ),
    ("Setting up…", "Beállítás…"),
    (
        "Couldn't set up Hex's keyboards: {}",
        "A Hex billentyűzetei nem állíthatók be: {}",
    ),
    (
        "Updated the earlier HexInput",
        "A korábbi HexInput frissítve",
    ),
    ("Installed HexInput", "A HexInput telepítve"),
    ("HexInput is up to date", "A HexInput naprakész"),
    (
        "Both Hex — Russian and Hex — English are on",
        "A Hex — Russian és a Hex — English is be van kapcsolva",
    ),
    (
        "Only Hex — Russian is on",
        "Csak a Hex — Russian van bekapcsolva",
    ),
    (
        "Only Hex — English is on",
        "Csak a Hex — English van bekapcsolva",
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
        "Hex — Russian and Hex — English aren't set up yet: click Set up, then log out and in if macOS doesn't list them. Until then dictations paste normally",
        "Hex — Russian ve Hex — English henüz ayarlanmadı: Ayarla düğmesine tıklayın; macOS bunları listelemiyorsa oturumu kapatıp açın. O zamana kadar dikteler normal şekilde yapıştırılır",
    ),
    (
        "Set up Hex — Russian and Hex — English",
        "Hex — Russian ve Hex — English'i ayarla",
    ),
    ("Setting up…", "Ayarlanıyor…"),
    (
        "Couldn't set up Hex's keyboards: {}",
        "Hex'in klavyeleri ayarlanamadı: {}",
    ),
    (
        "Updated the earlier HexInput",
        "Önceki HexInput güncellendi",
    ),
    ("Installed HexInput", "HexInput yüklendi"),
    ("HexInput is up to date", "HexInput güncel"),
    (
        "Both Hex — Russian and Hex — English are on",
        "Hex — Russian ve Hex — English ikisi de açık",
    ),
    ("Only Hex — Russian is on", "Yalnızca Hex — Russian açık"),
    ("Only Hex — English is on", "Yalnızca Hex — English açık"),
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
