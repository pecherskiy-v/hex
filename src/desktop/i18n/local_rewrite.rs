//! Strings for the Ollama provider settings.

#[rustfmt::skip]
pub(super) const TRANSLATIONS: &[(&str, [&str; 6])] = &[
    ("Rewrite provider", ["Usługa przeredagowania", "改写服务", "書き換えプロバイダー", "Anbieter fürs Umschreiben", "Proveedor de reescritura", "Провайдер переписування"]),
    ("Default model", ["Model domyślny", "默认模型", "既定のモデル", "Standardmodell", "Modelo predeterminado", "Типова модель"]),
    ("Save and refresh", ["Zapisz i odśwież", "保存并刷新", "保存して更新", "Speichern und aktualisieren", "Guardar y actualizar", "Зберегти й оновити"]),
    ("Rewrite with Ollama", ["Przeredaguj przez Ollama", "使用 Ollama 改写", "Ollama で書き換える", "Mit Ollama umschreiben", "Reescribir con Ollama", "Переписувати через Ollama"]),
    ("Describe how Ollama should rewrite your dictation…", ["Opisz, jak Ollama ma przeredagować dyktowany tekst…", "描述 Ollama 应如何改写听写文本…", "Ollama による書き換え方を指定…", "Beschreibe, wie Ollama das Diktat umschreiben soll…", "Describe cómo debe reescribir Ollama tu dictado…", "Опишіть, як Ollama має переписувати диктований текст…"]),
    ("Local rewrite is off in Labs: rewrites use OpenCode until you turn it on", ["Lokalne przeredagowanie jest wyłączone w Labs: przeredagowanie używa OpenCode, dopóki go nie włączysz.", "本地改写已在 Labs 中关闭：开启前，改写使用 OpenCode。", "Labs のローカル書き換えがオフです。オンにするまで書き換えには OpenCode を使います。", "Lokales Umschreiben ist in Labs aus, daher schreibt OpenCode um, bis du es einschaltest.", "La reescritura local está desactivada en Labs: se reescribe con OpenCode hasta que la actives.", "Локальне переписування вимкнено в Labs: поки ви його не увімкнете, переписування йде через OpenCode."]),
    ("Loading Ollama models…", ["Wczytywanie modeli Ollama…", "正在加载 Ollama 模型…", "Ollama のモデルを読み込み中…", "Ollama-Modelle werden geladen…", "Cargando modelos de Ollama…", "Завантаження моделей Ollama…"]),
    ("Could not load Ollama models. Check the server address and refresh.", ["Nie udało się wczytać modeli Ollama. Sprawdź adres serwera i odśwież listę.", "无法加载 Ollama 模型。请检查服务器地址并刷新。", "Ollama のモデルを読み込めませんでした。サーバーアドレスを確認して更新してください。", "Ollama-Modelle konnten nicht geladen werden. Prüfe die Serveradresse und aktualisiere die Liste.", "No se pudieron cargar los modelos de Ollama. Comprueba la dirección del servidor y actualiza la lista.", "Не вдалося завантажити моделі Ollama. Перевірте адресу сервера й оновіть список."]),
    ("No models installed in Ollama", ["W Ollama nie zainstalowano modeli", "Ollama 中未安装模型", "Ollama にインストール済みのモデルがありません", "In Ollama sind keine Modelle installiert", "No hay modelos instalados en Ollama", "В Ollama немає встановлених моделей"]),
];

// Columns: French, Portuguese, Russian, Hungarian, Turkish.
#[rustfmt::skip]
const EXTRA: &[(&str, [&str; 5])] = &[
    ("Rewrite provider", ["Fournisseur de réécriture", "Provedor de reescrita", "Провайдер переписывания", "Átfogalmazási szolgáltató", "Yeniden yazma sağlayıcısı"]),
    ("Default model", ["Modèle par défaut", "Modelo padrão", "Модель по умолчанию", "Alapértelmezett modell", "Varsayılan model"]),
    ("Save and refresh", ["Enregistrer et actualiser", "Salvar e atualizar", "Сохранить и обновить", "Mentés és frissítés", "Kaydet ve yenile"]),
    ("Rewrite with Ollama", ["Réécrire avec Ollama", "Reescrever com Ollama", "Переписывать через Ollama", "Átfogalmazás Ollamával", "Ollama ile yeniden yaz"]),
    ("Describe how Ollama should rewrite your dictation…", ["Indiquez comment Ollama doit réécrire votre dictée…", "Descreva como o Ollama deve reescrever seu ditado…", "Опишите, как Ollama должен переписывать диктовку…", "Írd le, hogyan fogalmazza át az Ollama a diktálást…", "Ollama’nın diktenizi nasıl yeniden yazacağını açıklayın…"]),
    ("Local rewrite is off in Labs: rewrites use OpenCode until you turn it on", ["La réécriture locale est désactivée dans Labs : OpenCode réécrit le texte jusqu’à son activation.", "A reescrita local está desativada no Labs: o OpenCode reescreve até você ativá-la.", "Локальное переписывание выключено в Labs: пока вы его не включите, переписывание идёт через OpenCode.", "A helyi átfogalmazás ki van kapcsolva a Labsban: amíg be nem kapcsolod, az OpenCode fogalmaz át.", "Yerel yeniden yazma Labs’te kapalı: siz açana kadar yeniden yazmayı OpenCode yapar."]),
    ("Loading Ollama models…", ["Chargement des modèles Ollama…", "Carregando modelos do Ollama…", "Загрузка списка моделей Ollama…", "Ollama-modellek betöltése…", "Ollama modelleri yükleniyor…"]),
    ("Could not load Ollama models. Check the server address and refresh.", ["Impossible de charger les modèles Ollama. Vérifiez l’adresse du serveur et actualisez la liste.", "Não foi possível carregar os modelos do Ollama. Confira o endereço do servidor e atualize a lista.", "Не удалось загрузить список моделей Ollama. Проверьте адрес сервера и обновите список.", "Az Ollama-modellek betöltése sikertelen. Ellenőrizd a szerver címét, és frissítsd a listát.", "Ollama modelleri yüklenemedi. Sunucu adresini kontrol edip listeyi yenileyin."]),
    ("No models installed in Ollama", ["Aucun modèle installé dans Ollama", "Nenhum modelo instalado no Ollama", "В Ollama нет установленных моделей", "Nincs telepített modell az Ollamában", "Ollama’da kurulu model yok"]),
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
