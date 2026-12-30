//! Italian and Dutch for the strings only this fork has, and the languages
//! whose own tables are at the source cap for the longest of them.
//!
//! Not yet reviewed by native speakers, like their neighbouring tables.

#[rustfmt::skip]
pub(super) const ITALIAN: &[(&str, &str)] = &[
    ("Show your words in the text box as you speak, then Hex types the text there (Wayland, or macOS with Hex's input method added)", "Mostra le tue parole nella casella di testo mentre parli, poi Hex vi digita il testo (Wayland, o macOS con il metodo di immissione di Hex aggiunto)"),
    ("Say \"Алёша\" and a command, or a short phrase that sounds like one, and Hex sends it to Home Assistant instead of pasting", "Di' «Алёша» e un comando, o una breve frase che gli somigli, e Hex lo invia a Home Assistant invece di incollarlo"),
    ("Local rewrite is off in Labs: rewrites use OpenCode until you turn it on", "La riscrittura locale è disattivata in Labs: le riscritture usano OpenCode finché non la attivi"),
    ("Default model", "Modello predefinito"),
    ("Record a shortcut that switches to the next keyboard layout, and each app remembers its own", "Registra una scorciatoia che passa al layout di tastiera successivo; ogni app ricorda il proprio"),
    ("Local fallback model", "Modello locale di riserva"),
    ("No models installed in Ollama", "Nessun modello installato in Ollama"),
    ("Remember layout per app", "Ricorda il layout per app"),
    ("Russian for developers: IT terms in Latin script", "Russo per sviluppatori: termini IT in caratteri latini"),
    ("Describe how Ollama should rewrite your dictation…", "Descrivi come Ollama deve riscrivere la dettatura…"),
    ("Transcribe complete recordings on your network server, with an optional local fallback", "Trascrivi le registrazioni complete sul tuo server di rete, con un modello locale di riserva facoltativo"),
    ("Allow dictation rewrites through a configured Ollama server", "Consenti di riscrivere le dettature con un server Ollama configurato"),
    ("Network server", "Server di rete"),
    ("Caps Lock can only switch layouts", "Bloc Maiusc può solo cambiare layout"),
    ("Hex's input method isn't added yet: copy HexInput from Hex.app into ~/Library/Input Methods, then add Hex from the Russian list under System Settings › Keyboard › Input Sources (no logout needed). Until then dictations paste normally", "Il metodo di immissione di Hex non è ancora stato aggiunto: copia HexInput da Hex.app in ~/Library/Input Methods, poi aggiungi Hex dall'elenco Russo in Impostazioni di Sistema › Tastiera › Sorgenti di input (senza uscire dalla sessione). Fino ad allora le dettature vengono incollate normalmente"),
    ("Server address", "Indirizzo del server"),
    ("Server timeout (ms)", "Timeout del server (ms)"),
    ("Local rewrite", "Riscrittura locale"),
    ("Switch shortcut", "Scorciatoia di cambio"),
    ("Quick layout switch", "Cambio rapido del layout"),
    ("Save and refresh", "Salva e aggiorna"),
    ("Very small: Russian, English, Ukrainian, text as you speak", "Molto piccolo: russo, inglese, ucraino, testo mentre parli"),
    ("Server timeout must be between 1 and 60000 ms", "Il timeout del server deve essere tra 1 e 60000 ms"),
    ("Rewrite with Ollama", "Riscrivi con Ollama"),
    ("Home Assistant commands", "Comandi di Home Assistant"),
    ("Home command", "Comando"),
    ("Server model", "Modello del server"),
    ("Any shortcut chord, with or without a key; Caps Lock may be its key", "Qualsiasi combinazione, con o senza un tasto; il tasto può essere Bloc Maiusc"),
    ("Rewrite provider", "Servizio di riscrittura"),
    ("Loading Ollama models…", "Caricamento dei modelli Ollama…"),
    ("Caps Lock dictation is on, so it takes Caps Lock. Record another shortcut, or turn that lab off", "La dettatura con Bloc Maiusc è attiva e usa quel tasto. Registra un'altra scorciatoia o disattiva quel lab"),
    ("Could not load Ollama models. Check the server address and refresh.", "Impossibile caricare i modelli Ollama. Controlla l'indirizzo del server e aggiorna."),
    ("Russian for developers: IT terms in Latin script. Experimental, with more technical spellings", "Russo per sviluppatori: termini IT in caratteri latini. Sperimentale, con più grafie tecniche"),
    ("Nothing switches until a shortcut is recorded", "Non cambia nulla finché non registri una scorciatoia"),
];

#[rustfmt::skip]
pub(super) const DUTCH: &[(&str, &str)] = &[
    ("Show your words in the text box as you speak, then Hex types the text there (Wayland, or macOS with Hex's input method added)", "Toon je woorden in het tekstvak terwijl je spreekt; daarna typt Hex de tekst daar (Wayland, of macOS met de invoermethode van Hex toegevoegd)"),
    ("Say \"Алёша\" and a command, or a short phrase that sounds like one, and Hex sends it to Home Assistant instead of pasting", "Zeg ‘Алёша’ en een opdracht, of een korte zin die erop lijkt, en Hex stuurt die naar Home Assistant in plaats van te plakken"),
    ("Local rewrite is off in Labs: rewrites use OpenCode until you turn it on", "Lokaal herschrijven staat uit in Labs: herschrijven gebruikt OpenCode totdat je het aanzet"),
    ("Default model", "Standaardmodel"),
    ("Record a shortcut that switches to the next keyboard layout, and each app remembers its own", "Neem een sneltoets op die naar de volgende toetsenbordindeling gaat; elke app onthoudt zijn eigen indeling"),
    ("Local fallback model", "Lokaal reservemodel"),
    ("No models installed in Ollama", "Geen modellen geïnstalleerd in Ollama"),
    ("Remember layout per app", "Indeling per app onthouden"),
    ("Russian for developers: IT terms in Latin script", "Russisch voor ontwikkelaars: IT-termen in Latijns schrift"),
    ("Describe how Ollama should rewrite your dictation…", "Beschrijf hoe Ollama je dictatie moet herschrijven…"),
    ("Transcribe complete recordings on your network server, with an optional local fallback", "Zet volledige opnamen om op je netwerkserver, met een optioneel lokaal reservemodel"),
    ("Allow dictation rewrites through a configured Ollama server", "Sta toe dat dictaties worden herschreven via een ingestelde Ollama-server"),
    ("Network server", "Netwerkserver"),
    ("Caps Lock can only switch layouts", "Caps Lock kan alleen van indeling wisselen"),
    ("Hex's input method isn't added yet: copy HexInput from Hex.app into ~/Library/Input Methods, then add Hex from the Russian list under System Settings › Keyboard › Input Sources (no logout needed). Until then dictations paste normally", "De invoermethode van Hex is nog niet toegevoegd: kopieer HexInput uit Hex.app naar ~/Library/Input Methods en voeg daarna Hex toe uit de lijst Russisch in Systeeminstellingen › Toetsenbord › Invoerbronnen (uitloggen is niet nodig). Tot die tijd worden dictaties gewoon geplakt"),
    ("Server address", "Serveradres"),
    ("Server timeout (ms)", "Time-out van server (ms)"),
    ("Local rewrite", "Lokaal herschrijven"),
    ("Switch shortcut", "Wisselsneltoets"),
    ("Quick layout switch", "Snel van indeling wisselen"),
    ("Save and refresh", "Bewaren en vernieuwen"),
    ("Very small: Russian, English, Ukrainian, text as you speak", "Heel klein: Russisch, Engels, Oekraïens, tekst terwijl je spreekt"),
    ("Server timeout must be between 1 and 60000 ms", "De time-out van de server moet tussen 1 en 60000 ms liggen"),
    ("Rewrite with Ollama", "Herschrijven met Ollama"),
    ("Home Assistant commands", "Home Assistant-opdrachten"),
    ("Home command", "Opdracht"),
    ("Server model", "Servermodel"),
    ("Any shortcut chord, with or without a key; Caps Lock may be its key", "Elke toetscombinatie, met of zonder toets; Caps Lock mag de toets zijn"),
    ("Rewrite provider", "Herschrijfdienst"),
    ("Loading Ollama models…", "Ollama-modellen laden…"),
    ("Caps Lock dictation is on, so it takes Caps Lock. Record another shortcut, or turn that lab off", "Dicteren met Caps Lock staat aan en gebruikt Caps Lock. Neem een andere sneltoets op of zet dat lab uit"),
    ("Could not load Ollama models. Check the server address and refresh.", "Ollama-modellen laden is niet gelukt. Controleer het serveradres en vernieuw."),
    ("Russian for developers: IT terms in Latin script. Experimental, with more technical spellings", "Russisch voor ontwikkelaars: IT-termen in Latijns schrift. Experimenteel, met meer technische schrijfwijzen"),
    ("Nothing switches until a shortcut is recorded", "Er wisselt niets totdat je een sneltoets opneemt"),
];

#[rustfmt::skip]
pub(super) const FRENCH: &[(&str, &str)] = &[
    ("Hex's input method isn't added yet: copy HexInput from Hex.app into ~/Library/Input Methods, then add Hex from the Russian list under System Settings › Keyboard › Input Sources (no logout needed). Until then dictations paste normally", "La méthode de saisie de Hex n'est pas encore ajoutée : copiez HexInput de Hex.app dans ~/Library/Input Methods, puis ajoutez Hex depuis la liste « Russe » dans Réglages Système › Clavier › Sources de saisie (sans se déconnecter). D'ici là, les dictées sont collées normalement"),
];

#[rustfmt::skip]
pub(super) const PORTUGUESE: &[(&str, &str)] = &[
    ("Hex's input method isn't added yet: copy HexInput from Hex.app into ~/Library/Input Methods, then add Hex from the Russian list under System Settings › Keyboard › Input Sources (no logout needed). Until then dictations paste normally", "O método de entrada do Hex ainda não foi adicionado: copie o HexInput do Hex.app para ~/Library/Input Methods e adicione o Hex na lista «Russo» em Ajustes do Sistema › Teclado › Fontes de Entrada (sem sair da sessão). Até lá, os ditados são colados normalmente"),
];

#[rustfmt::skip]
pub(super) const RUSSIAN: &[(&str, &str)] = &[
    ("Hex's input method isn't added yet: copy HexInput from Hex.app into ~/Library/Input Methods, then add Hex from the Russian list under System Settings › Keyboard › Input Sources (no logout needed). Until then dictations paste normally", "Метод ввода Hex ещё не добавлен: скопируйте HexInput из Hex.app в ~/Library/Input Methods и добавьте Hex в списке «Русский» в Системных настройках › Клавиатура › Источники ввода (выход из системы не нужен). До тех пор диктовки вставляются как обычно"),
];
