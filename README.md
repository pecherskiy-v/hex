<div align="center">

<img src="docs/hex-ru/hero.webp" alt="Живой ввод: фраза «Я приеду в 21:05, встретимся у третьего подъезда» появляется в поле вместе с голосом" width="100%">

# Hex RU

**Говоришь — и слова сразу появляются в поле.**<br>
Диктовка на русском для Android и Mac. Речь распознаётся на твоём устройстве.

<a href="https://github.com/pecherskiy-v/hex/releases"><img src="https://img.shields.io/badge/%D0%A1%D0%BA%D0%B0%D1%87%D0%B0%D1%82%D1%8C%20APK-ff6b3d?style=for-the-badge" alt="Скачать APK для Android"></a>&nbsp;
<a href="#сборка-на-macos"><img src="https://img.shields.io/badge/%D0%A1%D0%BE%D0%B1%D1%80%D0%B0%D1%82%D1%8C%20%D0%BD%D0%B0%20Mac-1d1d22?style=for-the-badge" alt="Собрать на Mac"></a>&nbsp;
<a href="#hex-ru-1"><img src="https://img.shields.io/badge/English-1d1d22?style=for-the-badge" alt="Read in English"></a>

<sub>форк <a href="https://github.com/anomalyco/hex">Hex</a> &nbsp;·&nbsp; бесплатно, MIT &nbsp;·&nbsp; ветка <a href="https://github.com/pecherskiy-v/hex/tree/hexru"><code>hexru</code></a></sub>

</div>

## Живой ввод: что это за режим

<a href="https://cdn.jsdelivr.net/gh/pecherskiy-v/hex@76ad1f4ce4311beb7cdae743d47ced6412e569f2/docs/hex-ru/live-typing.mp4"><img src="docs/hex-ru/live-typing.webp" alt="Ролик: сначала обычная диктовка, где текст приходит в конце, потом живой ввод, где слова появляются вместе с голосом" width="100%"></a>

**[▶ Смотреть со звуком, 31 секунда](https://cdn.jsdelivr.net/gh/pecherskiy-v/hex@76ad1f4ce4311beb7cdae743d47ced6412e569f2/docs/hex-ru/live-typing.mp4)**

ASR — это распознавание речи: ты говоришь, программа пишет текст. Работать оно может двумя способами:

| | Обычная диктовка | Живой ввод (streaming ASR) |
|---|---|---|
| **Когда виден текст** | когда договоришь | пока говоришь |
| **Что происходит** | модель слушает всю запись и отвечает один раз | модель пишет догадку и исправляет её, когда слышит продолжение |
| **Что это даёт** | ошибку видно только в конце | видно, что тебя слышат, ошибку замечаешь сразу |

Вот как догадка превращается в правильный ответ:

<img src="docs/hex-ru/guess.webp" alt="Догадка уточняется: «сюда», «в 2:30», «в 2:10», «в 21:05»" width="100%">

<sub>Настоящие промежуточные ответы TinyASR на фразу «Я приеду в двадцать один ноль пять…»; голос синтезирован.</sub>

В Hex RU живой ввод делает [TinyASR](https://huggingface.co/TelegramMessenger/TinyASR) от команды Telegram: 33 МБ, работает на процессоре. Чтобы попробовать, выбери TinyASR и включи «Ввод в реальном времени» в настройках. Живой ввод и TinyASR пока есть только в исходниках, в готовый APK они ещё не вошли.

## Модель на выбор

<img align="right" width="300" src="docs/hex-ru/models.webp" alt="Экран выбора модели на телефоне с размерами">

| Модель | Чем хороша | Размер |
|---|---|---|
| **TinyASR** | Живой ввод, русский и английский | 33 МБ |
| **GigaAM-Dev** | Термины разработчиков латиницей | ~250 МБ |
| **GigaAM v4** | Русский с пунктуацией | ~250 МБ |
| **Fluid Speech Pro** | Русский и английский | ~600 МБ |

Есть и другие, в том числе своя модель по ссылке. Размеры указаны для телефона.

Модель скачивается один раз, дальше интернет для распознавания не нужен.

<br clear="both">

## И ещё

- **Android.** Русская ЙЦУКЕН с подсказками, переводчик в клавиатуре, плавающая кнопка диктовки, темы и свой фон.
- **Mac.** Живой ввод там, где печатаешь, раскладки «Русская — HexRU» и «Английская — HexRU», команды умному дому.
- **Свой сервер.** Распознавать может домашний компьютер, а без него — само устройство.

Подробнее: [Hex RU по-русски](#hex-ru-по-русски). Нашёл ошибку — [напиши нам](https://github.com/pecherskiy-v/hex/issues).

---

<sub>Ниже — описание оригинального Hex.</sub>

# Hex

<a href="https://opencode.ai"><picture><source media="(prefers-color-scheme: dark)" srcset="https://opencode.ai/brand/badges/opencode-built-with-g-dark-20.svg"><img alt="Built with OpenCode" src="https://opencode.ai/brand/badges/opencode-built-with-g-light-20.svg" height="20" /></picture></a>

Hex is local voice dictation for Mac, Windows and Linux. Hold a key, speak, and
it pastes.

## How it works

- hold the shortcut, speak, then let go
- Hex transcribes on your device and pastes into whatever app you're in
- the first run downloads a speech model; after that nothing leaves your machine
- experimental features live in Labs, at the bottom of the sidebar

## What it does

- hold the shortcut to dictate, or set Shortcut mode to Tap to start and stop
  with a press
- the text lands at the cursor in whatever app you're in
- Option-Shift-V pastes the last dictation again (Ctrl-Alt-V on Windows and Linux)
- History keeps your dictations, searchable, for 7 days by default
- Output runs every dictation through steps you choose (word replacements,
  built-in cleanups, your own scripts, an optional OpenCode rewrite), with
  different steps per app or website
- Vocabulary is one list of names Hex should know; Whisper and Qwen3-ASR read
  it while transcribing, Parakeet models read it with Labs › Vocabulary help
  on, and the OpenCode rewrite uses it
- Annotate records the screen while you draw and talk, on macOS, Linux and
  Windows (GNOME Wayland needs Labs › Annotate on GNOME)
- Turn on Labs › Screenshots on macOS to save and copy a still image.
  In stable builds, press ⌘⇧4 and drag to select an area, or press Space
  and click a window. If macOS uses that shortcut, choose another in the Lab.
  In macOS dev builds, **Open capture toolbar** defaults to ⌃⌥⌘1.
  To skip the toolbar, press ⌃⌥⌘2 and drag to **Capture area**, ⌃⌥⌘4
  and click to **Capture window**, or ⌃⌥⌘5 to **Capture full screen**
  on the display under the pointer. **Copy text** (⌃⌥⌘3) also skips the
  toolbar and shows only **OCR** beside the pointer. Press Escape to cancel
  a selection. Hex keeps your saved shortcuts.

  To use Apple's keys instead, go to **Capture → Screenshots → Shortcuts**
  and choose **Set up…** beside **Use macOS screenshot shortcuts**.
  Confirm to use ⇧⌘3 for full screen, ⇧⌘4 for area and ⇧⌘5 for the toolbar.
  The matching macOS shortcuts stay off when Hex quits. Choose **Restore…**
  in the same row to bring back your previous macOS and Hex bindings.
  Hex keeps any shortcuts you changed after setup.

  Click the thumbnail to edit. To hide
  details, select **Redact** and drag over them, then use **Copy**,
  **Send to…**, or **Save as…** (⌘S or the canvas context menu; stills no
  longer show a **Save** button in the toolbar). Still tools also have
  single-key shortcuts: **P** Pen, **A** Arrow, **B** Box, **T** Text,
  **R** Redact, and **C** Crop. **Annotate** on a card or history entry
  opens markup and never starts recording; choose **Narrate** in the editor
  when you want a live narrated Annotate capture of the canvas. The
  original file and the initial clipboard copy still contain the details
  you redact.
  In macOS dev builds, the Lab brings screenshots and Annotate together
  under **Capture** in the sidebar. **History** lists both. Use the
  **Screenshots** and **Annotate** tabs to configure each separately.
  Under **Screenshots → After capture**, choose **Save file**, **Copy
  file**, **Show quick access**, and **Open automatically** (**None**,
  **Markup**, or **Pin**); at least one action must stay on. Saving,
  copying and showing quick access are on by default, and **Open
  automatically** is off. **Copy file** puts the image (and its saved file)
  on the clipboard; with **Save file** off, Hex keeps a private temporary
  file alive while the clipboard references it. **Copy only** skips the
  saved file, quick-access card and history, copying just the image bytes.
  Choose lossless PNG or set the quality for JPEG. Both default to native
  pixels. **Scale Retina to 1x** under Image saves one pixel per point
  without changing recording resolution. For window shots, choose a
  wallpaper or transparent background, padding and shadow. Use PNG to keep
  transparency.
  Area and full-display shots freeze the screens before the picker opens,
  so you can select a tooltip or an open menu. Window shots capture just
  the selected window when you click. In dev builds, turn off **Freeze
  screen** to capture the live display at selection time instead.
  Shots are instant unless you click the timer in the picker. It counts
  down after selection, then captures the live screen. Press Escape to
  cancel. Under **Capture → Screenshots**, set **Timer delay** to 2s
  (default), 3s, 5s, or 10s. **Off** hides the timer button.
  In dev builds, **Toolbar position** puts the capture toolbar at **Top**
  (default), **Bottom**, **Center**, or **None** (**None** hides it while
  dragging an area or picking a window still works). **Show cursor
  coordinates and selection size** adds display-local coordinates in
  points and drag dimensions to the picker, and **Hide desktop icons**
  leaves Finder desktop icons out of still area and display captures
  (window captures and recordings are unchanged; your live desktop is
  untouched). Both are off by default. On stable, Unified capture and
  Auto-close screenshot cards remain separate Labs.
- In macOS dev builds, quick-access cards stack from **Quick access
  corner** (**Bottom left** by default, or another corner) and show
  **Copy**, **Delete…**, **Dismiss**, **Annotate** (or **Open video
  editor** for movies), and **Pin to screen** for stills when hovered or
  focused. **Dismiss** hides the card and preserves saved exports and history.
  A temporary file can expire once the clipboard and other views release it.
  **Delete…** asks before moving the card's file to the Trash, keeping any
  private history copy; **Pin to screen** opens a movable, resizable,
  always-on-top still (movies cannot be pinned).
- In macOS dev builds, **Keep screenshot history** is off by default. When
  on, Hex keeps private local copies and previews of still screenshots, for
  **7 days** by default (**Keep for** 1, 3, 7, or 30 days). Hex removes
  the oldest items first when history exceeds 500 screenshots or 512 MiB. Saved exports
  are separate and are never deleted when history expires or is cleared.
  History covers stills only, not text recognition, recordings, or narrated
  Annotate captures. **Show screenshot history** (⌃⌥⌘6 by default)
  opens a floating panel with the newest screenshot selected:
  arrow keys navigate, Return opens markup, Esc or ⌘W closes, and **Copy**,
  **Annotate**, and the **More** menu offer **Pin to screen**, **Save
  as…**, and **Remove from history…**. Shortening retention asks before
  removing older items; turning history off stops collecting and offers to
  clear private history without touching saved files.
- On macOS, Labs › Screen recording (off by default) records the screen with
  its own **Record screen** shortcut (⌃⌥⌘7 in dev builds, ⇧⌘5 in stable)
  and settings, independent of
  Screenshots and Annotate. Upgrades where recording was already available
  under Screenshots keep it on with the saved shortcut and preferences;
  otherwise it starts off. In dev builds, **After recording** offers **Save
  file** and **Show quick access** by default, plus **Copy file** (copies the
  movie file) and **Open video editor**; at least one must stay on.
  Choose a microphone and whether to record computer audio in the Lab,
  even with the toolbar hidden. Recording settings also cover **Scale Retina
  to 1x**, **Max resolution**, **Frame rate** (30 or 60 fps), **Codec**,
  and **Quality**. In dev builds the **Quick access corner** is shared
  with screenshots. **Send to…** reuses a matching saved movie or exports
  one to the configured folder so the link works after the editor closes.
  If saving or combining audio and video fails, Hex keeps the private
  recording bundle for recovery. It checks for bundles older than 24 hours
  at startup and hourly while any remain.
- On Windows and Linux, turn on Labs › Screen recording (off by default) to
  record independently of Annotate and Screenshots. Use **Start recording**
  and **Stop recording** on the Lab card, or assign a shortcut in the Lab;
  the shortcut starts unbound. On Windows, and on Linux under X11, Hex
  records the display under the pointer; on Wayland it goes through the
  desktop's ScreenCast portal to choose a screen. Hex saves the recording as
  an MP4 in **Saves to** (default `<Pictures>/Hex`). **Microphone** offers
  **None** or **Same as dictation**; with a microphone, Hex adds the audio
  to the MP4 as AAC when it can and otherwise saves a matching `.wav`
  file beside the MP4. In dev builds, **Copy file** copies the saved MP4 to
  the clipboard after saving; saving is required. Windows and Linux have no
  quick-access cards, video editor, encoding settings, or computer audio.
  If saving or adding audio fails, Hex keeps the private recording bundle
  for recovery; bundles older than 24 hours are removed at startup and
  hourly while any remain.
- To copy text in a macOS dev build, press ⌃⌥⌘3 or choose **Text** in
  the picker, then drag across the text. Apple Vision recognizes it on
  your Mac without a separate installation. Hex copies the text without
  saving an image or adding it to History. An empty or failed recognition
  leaves the clipboard unchanged; if you copy something else while Hex is
  reading, it preserves the newer clipboard and keeps the recognized text
  for 30 seconds. Press the Copy Text shortcut again during that time to
  copy the recognized text.
- an authenticated local API and the [TypeScript SDK](sdk/typescript/README.md)
  transcribe with the same model, for your own tools
- Meetings records a call and writes the transcript on macOS, Windows and Linux (off by default)

Output and History:

<img src="docs/images/output.png" width="600" alt="Hex output: the steps every dictation runs, a Try box, and different steps per app">

<img src="docs/images/history.png" width="600" alt="Hex history: past dictations, a search field, and one entry's raw transcript, app, processing and model">

## Speech models

Hex downloads one model the first time it runs and transcribes with it on your
machine from then on. On an English system that's Parakeet Unified English: it
writes while you talk, so the text is ready when you let go. Other languages
start with the model recommended for them. That model also serves meetings and
`hex transcribe`.

Settings' picker offers more, among others:

- Parakeet v3: 25 European languages, and it hears which one you speak
- Cohere Transcribe 2: the fewest wrong words, in 14 languages, with auto-detect and word timing
- Whisper large-v3-turbo: almost any language, and it reads your vocabulary
- Qwen3-ASR 0.6B: Chinese and 29 more, and it reads your vocabulary
- Nemotron 3.5 ASR: writes while you talk, in 27 languages
- Granite Speech 5.0: IBM's model, seven languages, with punctuation
- KoASR Nano 450M: Cohere 2.0 Nano, tuned for Korean mixed with English
- one-language models: ivrit.ai Whisper for Hebrew, GigaAM v3 for Russian,
  NB-Whisper for Norwegian, KB-Whisper for Swedish, QwenCleo-ASR for Egyptian
  Arabic
- more English models: Parakeet v2 and Underdog Bark 3.0

Add a GGUF model of your own with "Add model file…" in the picker.

## Downloads

Stable is the current release. Dev is the newest build of `dev` and updates
itself from the dev channel. The [changelog](https://anoma.ly/hex/changelog)
says what each release changed.

| Platform | Stable | Dev |
| --- | --- | --- |
| macOS (Apple silicon) | [DMG](https://anoma.ly/hex/download/macos-arm64-dmg) | [DMG](https://anoma.ly/hex/download/dev/macos-arm64-dmg) |
| Windows x64 | [Installer](https://anoma.ly/hex/download/windows-x64-setup) | [Installer](https://anoma.ly/hex/download/dev/windows-x64-setup) |
| Windows ARM64 | [Installer](https://anoma.ly/hex/download/windows-arm64-setup) | [Installer](https://anoma.ly/hex/download/dev/windows-arm64-setup) |
| Linux x86_64 | [Executable](https://anoma.ly/hex/download/linux-x64) | [Executable](https://anoma.ly/hex/download/dev/linux-x64) |
| Linux x86_64 (Debian, Ubuntu) | [.deb](https://anoma.ly/hex/download/linux-x64-deb) | [.deb](https://anoma.ly/hex/download/dev/linux-x64-deb) |
| Linux x86_64 (Fedora, openSUSE) | [.rpm](https://anoma.ly/hex/download/linux-x64-rpm) | [.rpm](https://anoma.ly/hex/download/dev/linux-x64-rpm) |
| Linux ARM64 | [Executable](https://anoma.ly/hex/download/linux-arm64) | [Executable](https://anoma.ly/hex/download/dev/linux-arm64) |
| Linux ARM64 (Debian, Ubuntu) | [.deb](https://anoma.ly/hex/download/linux-arm64-deb) | [.deb](https://anoma.ly/hex/download/dev/linux-arm64-deb) |
| Linux ARM64 (Fedora, openSUSE) | [.rpm](https://anoma.ly/hex/download/linux-arm64-rpm) | [.rpm](https://anoma.ly/hex/download/dev/linux-arm64-rpm) |

Or install with:

- Homebrew: `brew install --cask anomalyco/tap/hex`
- AUR: `yay -S hex-bin`
- install script (Linux): `curl -fsSL https://anoma.ly/hex/install-linux.sh | sh`
- Nix (Linux): `nix profile add github:anomalyco/hex`

## Command line

`hex transcribe meeting.m4a` prints a recording's transcript, whether or not
the app is running. It reads WAV, AIFF, CAF, FLAC, MP3, AAC, Ogg, WebM, MKV, and
MP4/M4A/MOV, including a video's soundtrack. The same `hex` controls the
running app (`hex status`, `hex dictation`, `hex settings`); see
[`docs/cli.md`](docs/cli.md).

On macOS the CLI is inside the app. Homebrew links it for you; otherwise link
it somewhere on your `PATH` that you own:

```sh
ln -s /Applications/Hex.app/Contents/MacOS/hex ~/.local/bin/hex
```

Linux and Windows installs put `hex` on your `PATH`.

## MCP server

Hex includes a built-in local Model Context Protocol (MCP) server. `hex mcp`
speaks MCP over stdio without launching the app. It serves read-only access
to the meetings Hex recorded on this machine. The meeting tools are:

- `list_meetings`: recorded meetings, newest first
- `search_transcripts`: stemmed, fuzzy, BM25-ranked search over transcripts and notes
- `get_transcript`: a meeting as You/Them turns, optionally one time range or speaker
- `get_meeting_notes`: the stored title and summary, when there is one
- `get_chapters`: the topics a meeting moved through, when it has chapters

Each meeting is also a `hex-meeting://<meeting_id>` resource holding its
metadata, notes, and transcript as Markdown. Point an MCP client at it:

```json
{
  "mcpServers": {
    "hex": { "command": "hex", "args": ["mcp"] }
  }
}
```

The meeting tools share their queries with `hex meetings`. Rewrite tools
inspect the Ollama catalog and can change rewrite settings through a running
Hex. See [the MCP tool list](docs/transcript-cli.md#mcp-server) and
[client setup](https://anoma.ly/hex/mcp).

More docs are in [`docs/`](docs/README.md).

## Hex RU

Hex RU is a Russian-first fork of Hex. What it adds:

**Android keyboard (APK in Releases)**
- Russian ЙЦУКЕН layout with long-press symbols, Russian interface.
- On-device dictation with Fluid Speech Pro (Russian + English, punctuation),
  downloaded on first launch; or a network server on your LAN.
- Translator mode: translate as you type or dictate, on the phone with
  [Google ML Kit Translation](https://developers.google.com/ml-kit/language/translation) (all of its languages,
  a model per language, downloaded over Wi-Fi only by default; [Cloud Translation](https://cloud.google.com/translate)),
  or by the network server's Ollama. THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE.
- Appearance: themes, key constructor (shape, colour, transparency), photo background,
  key sounds and vibration, separate letter and number sizes.
- Top row you arrange yourself, space-hold to dictate, space-swipe to switch language,
  Enter-hold menu, custom long-press symbols, own dictionary,
  last language remembered per app, dictation up to 10 minutes.

**macOS (build it yourself, no binaries published)**
- Home Assistant voice commands: say "Алёша, …" or a short command-shaped phrase;
  ordinary short phrases are typed as text.
- Live typing: words appear in the field while you speak (Labs).
- Russian and English HexRU keyboard layouts; macOS itself switches between them.
- Network ASR on a home PC (Fluid Speech Pro), local fallback when away.
- TinyASR speech model: very small (33 MB), Russian, English and Ukrainian,
  writes while you talk on the CPU, no GPU needed.
- Details, settings keys and checks: [`docs/hex-ru.md`](docs/hex-ru.md) and
  [`docs/network-server.md`](docs/network-server.md).

### Build on macOS

    git clone -b hexru https://github.com/pecherskiy-v/hex
    cd hex
    sh scripts/setup.sh
    HEX_TEST_BUILD=1 sh scripts/build-app.sh   # → target/app/Hex Test.app

Sign it with your own Apple Development certificate if you want macOS to keep
its microphone and Accessibility permissions across rebuilds.

### Credits
- Speech model: [Fluid Speech Pro](https://huggingface.co/FluidVoice-Labs/fluid-speech-pro)
  by FluidVoice Labs, CC BY 4.0; ONNX int8 package:
  [Valeriy-P/fluid-speech-pro-onnx](https://huggingface.co/Valeriy-P/fluid-speech-pro-onnx).
- Hex by [Anomaly](https://github.com/anomalyco/hex), MIT.
- Honest note: the fork's author wrote no code himself — he gave the ideas and tasks
  and tested everything on his own devices. All the code was written by AI models:
  - **GLM-5.3 (Z.ai)**, run through Claude Code — wrote by far the most of it:
    the Android keyboard, its appearance and settings, the macOS and Windows features;
  - **GLM-5.3-Flash (Z.ai)** — smaller fixes and investigations;
  - **Codex (OpenAI, GPT-6.1)** — a few tasks;
  - **Claude Opus 5.5 (Anthropic)** in Claude Code — split the work into tasks,
    reviewed every change, ran builds and tests on the devices, and made a handful
    of small fixes itself.

## Hex RU (по-русски)

Hex RU — русская версия Hex. Что добавлено:

**Клавиатура для Android (APK в Releases)**
- Русская раскладка ЙЦУКЕН с символами по удержанию, интерфейс на русском.
- Диктовка прямо на телефоне моделью Fluid Speech Pro (русский и английский, с пунктуацией),
  модель скачивается при первом запуске; или сервер распознавания в домашней сети.
- Режим переводчика: перевод набранного и надиктованного прямо на телефоне через
  [Google ML Kit Translation](https://developers.google.com/ml-kit/language/translation) (все его языки,
  модель на каждый язык, по умолчанию скачивается только по Wi-Fi; [Cloud Translation](https://cloud.google.com/translate)),
  или через Ollama на сервере в домашней сети. THIS SERVICE MAY CONTAIN TRANSLATIONS POWERED BY GOOGLE.
- Оформление: темы, конструктор клавиш (форма, цвет, прозрачность), фото на фоне,
  звук и вибрация, отдельные размеры букв и цифр.
- Верхняя строка настраивается, удержание пробела — диктовка, свайп по пробелу — смена языка,
  меню по удержанию Enter, свои символы на удержание, свой словарь,
  язык запоминается для каждого приложения, диктовка до 10 минут.

**macOS (собирается самостоятельно, готовых сборок нет)**
- Команды умного дома Home Assistant: «Алёша, …» или короткая фраза, похожая на команду;
  обычные короткие фразы вставляются как текст.
- Ввод в реальном времени: слова появляются в поле, пока вы говорите (Лаборатория).
- Раскладки «Русская — HexRU» и «Английская — HexRU», переключает их сама macOS.
- Распознавание на домашнем ПК (Fluid Speech Pro), вне дома — на самом Mac.
- Модель распознавания TinyASR: очень маленькая (33 МБ), русский, английский
  и украинский, пишет текст по ходу речи на процессоре, без GPU.
- Подробности, ключи настроек и проверки: [`docs/hex-ru.md`](docs/hex-ru.md) и
  [`docs/network-server.md`](docs/network-server.md).

### Сборка на macOS

    git clone -b hexru https://github.com/pecherskiy-v/hex
    cd hex
    sh scripts/setup.sh
    HEX_TEST_BUILD=1 sh scripts/build-app.sh   # → target/app/Hex Test.app

Чтобы macOS не спрашивала разрешения на микрофон и универсальный доступ после каждой
пересборки, подпишите приложение своим сертификатом Apple Development.

### Благодарности
- Модель: [Fluid Speech Pro](https://huggingface.co/FluidVoice-Labs/fluid-speech-pro),
  FluidVoice Labs, CC BY 4.0; пакет ONNX int8:
  [Valeriy-P/fluid-speech-pro-onnx](https://huggingface.co/Valeriy-P/fluid-speech-pro-onnx).
- Hex — [Anomaly](https://github.com/anomalyco/hex), MIT.
- Честно: автор форка не написал ни строчки кода — от него идеи, задачи и проверка на
  своих устройствах. Весь код написали ИИ-модели:
  - **GLM-5.3 (Z.ai)** через Claude Code — написала подавляющую часть: клавиатуру для
    Android, оформление и настройки, функции для macOS и Windows;
  - **GLM-5.3-Flash (Z.ai)** — мелкие исправления и разведка;
  - **Codex (OpenAI, GPT-6.1)** — несколько задач;
  - **Claude Opus 5.5 (Anthropic)** в Claude Code — разбивал работу на задачи, проверял
    каждое изменение, собирал и тестировал на устройствах, несколько мелких
    исправлений сделал сам.

## Contributing

We don't take pull requests. [Open an issue](https://github.com/anomalyco/hex/issues/new/choose)
describing the bug or idea, and our agents usually turn it around fast.
Diagnoses, redacted logs, or diff snippets are welcome in the issue; if your
analysis shapes the fix, we credit you in the pull request that lands it.

MIT licensed.
