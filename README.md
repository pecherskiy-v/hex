> **Hex RU** — a Russian build of [Hex](https://github.com/anomalyco/hex) by [pecherskiy-v](https://github.com/pecherskiy-v).
> The fork's changes live in the [`hexru`](https://github.com/pecherskiy-v/hex/tree/hexru) branch, described below.
>
> **Hex RU** — русская сборка [Hex](https://github.com/anomalyco/hex) от [pecherskiy-v](https://github.com/pecherskiy-v).
> Изменения этого форка лежат в ветке [`hexru`](https://github.com/pecherskiy-v/hex/tree/hexru), описание ниже.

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
  If macOS or another shortcut uses ⌘⇧4, choose a different shortcut in
  the Lab. Press your shortcut and drag to select an area, or press Space
  and click a window. Click the thumbnail to edit. To hide details,
  select **Redact** and drag over them, then use
  **Copy**, **Save** or **Send to…** in the editor. The original file and
  the initial clipboard copy still contain those details.
  In macOS dev builds, the Lab brings screenshots and Annotate together
  under **Capture** in the sidebar. **History** lists both. Use the
  **Screenshots** and **Annotate** tabs to configure each separately.
  Choose lossless PNG or set the quality for JPEG. Both default to native
  pixels. **Scale Retina to 1x** under Image saves one pixel per point
  without changing recording resolution. **Copy only** skips the file,
  thumbnail and History entry, so paste the image directly instead of
  opening it in the editor. For window shots, choose a wallpaper or transparent
  background, padding and shadow. Use PNG to keep transparency.
  Area and full-display shots freeze the screens before the picker opens,
  so you can select a tooltip or an open menu. Window shots capture just
  the selected window when you click. In dev builds, turn off **Freeze
  screen** to capture the live display at selection time instead.
  Shots are instant unless you click the timer in the picker. It counts
  down after selection, then captures the live screen. Press Escape to
  cancel. Under **Capture → Screenshots**, set **Timer delay** to 2s
  (default), 3s, 5s, or 10s. **Off** hides the timer button.
  On stable, Unified capture and
  Auto-close screenshot cards remain separate Labs.
  To copy text in a macOS dev build, press ⌘⇧2 or choose **Text** in
  the picker, then drag across the text. Apple Vision recognizes it on
  your Mac without a separate installation. Hex copies the text without
  saving an image or adding it to History.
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
- Fast keyboard layout switch on a shortcut you record (e.g. Shift+Caps Lock),
  remembering the layout per app (Labs).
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
- Быстрое переключение раскладки по записанному сочетанию (например Shift+Caps Lock)
  с памятью раскладки по приложениям (Лаборатория).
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
