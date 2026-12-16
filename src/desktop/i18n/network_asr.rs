//! New fork-only strings; existing translation keys remain untouched.

#[rustfmt::skip]
pub(super) const TRANSLATIONS: &[(&str, [&str; 6])] = &[
    ("Network server", ["Serwer sieciowy", "网络服务器", "ネットワークサーバー", "Netzwerkserver", "Servidor de red", "Сервер у мережі"]),
    ("Transcribe complete recordings on your network server, with an optional local fallback", ["Transkrybuj nagrania na swoim serwerze z opcjonalnym modelem lokalnym", "在网络服务器上转录完整录音，可选本地备用模型", "録音全体をネットワークサーバーで文字起こしし、必要に応じてローカルモデルを使用", "Ganze Aufnahmen auf Ihrem Netzwerkserver transkribieren, mit optionalem lokalem Ersatzmodell", "Transcribe grabaciones completas en tu servidor, con un modelo local de respaldo opcional", "Розпізнавайте повні записи на своєму сервері з необов’язковою локальною запасною моделлю"]),
    ("Server address", ["Adres serwera", "服务器地址", "サーバーアドレス", "Serveradresse", "Dirección del servidor", "Адреса сервера"]),
    ("Server model", ["Model serwera", "服务器模型", "サーバーモデル", "Servermodell", "Modelo del servidor", "Модель сервера"]),
    ("API key", ["Klucz API", "API 密钥", "API キー", "API-Schlüssel", "Clave API", "Ключ API"]),
    ("Server timeout (ms)", ["Limit czasu serwera (ms)", "服务器超时（毫秒）", "サーバーのタイムアウト（ミリ秒）", "Server-Zeitlimit (ms)", "Tiempo de espera del servidor (ms)", "Таймаут сервера (мс)"]),
    ("Local fallback model", ["Lokalny model zapasowy", "本地备用模型", "ローカル予備モデル", "Lokales Ersatzmodell", "Modelo local de respaldo", "Локальна запасна модель"]),
    ("Server timeout must be between 1 and 60000 ms", ["Limit czasu musi wynosić od 1 do 60000 ms", "超时必须介于 1 到 60000 毫秒之间", "タイムアウトは 1〜60000 ミリ秒で指定してください", "Das Zeitlimit muss zwischen 1 und 60000 ms liegen", "El tiempo de espera debe estar entre 1 y 60000 ms", "Таймаут має бути від 1 до 60000 мс"]),
];

// Columns: French, Portuguese, Russian, Hungarian, Turkish.
#[rustfmt::skip]
const EXTRA: &[(&str, [&str; 5])] = &[
    ("Network server", ["Serveur réseau", "Servidor na rede", "Сервер в сети", "Hálózati szerver", "Ağ sunucusu"]),
    ("Transcribe complete recordings on your network server, with an optional local fallback", ["Transcrire les enregistrements complets sur votre serveur, avec un modèle local de secours facultatif", "Transcreva gravações completas no seu servidor, com um modelo local de reserva opcional", "Распознавайте целые записи на своём сервере с необязательной запасной локальной моделью", "Teljes felvételek átírása saját szerveren, opcionális helyi tartalék modellel", "Kayıtların tamamını ağ sunucunuzda yazıya dökün; isteğe bağlı yerel yedek modelle"]),
    ("Server address", ["Adresse du serveur", "Endereço do servidor", "Адрес сервера", "Szerver címe", "Sunucu adresi"]),
    ("Server model", ["Modèle du serveur", "Modelo do servidor", "Модель сервера", "Szerver modellje", "Sunucu modeli"]),
    ("API key", ["Clé API", "Chave de API", "Ключ API", "API-kulcs", "API anahtarı"]),
    ("Server timeout (ms)", ["Délai du serveur (ms)", "Tempo limite do servidor (ms)", "Таймаут сервера (мс)", "Szerver időkorlátja (ms)", "Sunucu zaman aşımı (ms)"]),
    ("Local fallback model", ["Modèle local de secours", "Modelo local de reserva", "Запасная локальная модель", "Helyi tartalék modell", "Yerel yedek model"]),
    ("Server timeout must be between 1 and 60000 ms", ["Le délai doit être compris entre 1 et 60000 ms", "O tempo limite deve estar entre 1 e 60000 ms", "Таймаут должен быть от 1 до 60000 мс", "Az időkorlátnak 1 és 60000 ms között kell lennie", "Sunucu zaman aşımı 1 ile 60000 ms arasında olmalı"]),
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
