---
license: mit
language:
  - ru
pipeline_tag: automatic-speech-recognition
base_model:
  - alesha-pro/GigaAM-Dev-GGUF
  - ai-sage/GigaAM-v4
tags:
  - onnx
  - gigaam
  - hex
  - asr
  - speech-recognition
  - speech-to-text
  - russian
  - rnnt
  - int8
  - android
  - coding
  - developer
library_name: onnx
---

# GigaAM-Dev ONNX

ONNX files of [alesha-pro/GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF) — **alesha-pro's fine-tune of the GigaAM v4 E2E RNN-T head for developer terminology**, made from ai-sage/GigaAM-v4 — packaged for [Hex RU](https://github.com/pecherskiy-v/hex) on Android: Russian dictation where IT and AI terms, model names and CLI tools come out in Latin script ("Claude Code", "GitHub Actions", "vLLM") instead of mangled Cyrillic, running on the phone in ONNX Runtime. The encoder's MatMuls are int8, the decoder and joint networks are fp32; 242 MiB in all.

In Hex RU it is the model that Settings › Dictation › Model on the phone lists as **GigaAM-Dev — Russian, developer terms in Latin script**, beside the stock [GigaAM v4](https://huggingface.co/Valeriy-P/gigaam-v4-onnx) and the experimental [GigaAM-Dev 10K](https://huggingface.co/Valeriy-P/gigaam-dev-10k-onnx).

This repository is only a conversion of the fine-tune to ONNX. The fine-tune itself — the training data, the method and its benchmarks — is alesha-pro's work; the summary below is quoted from the author's card, and the author's card remains the authoritative description.

## Files

| File | Bytes | SHA-256 |
|---|---:|---|
| `encoder.int8.onnx` | 246,693,030 | `7d9a91d04c996e65f18faeaf3e8d9290b0a9e0fe1a75585b3741c3bdb687eed9` |
| `decoder.onnx` | 4,604,445 | `5e3b500594b98b787a0dcb3c81863ab41567cc3ea6c27ccc619f7063cd02af36` |
| `joint.onnx` | 2,714,634 | `cfb85e0b0813825d0e6b29faa63fece0239e99c90fac5cb87f21cf0344c24445` |
| `vocab.txt` | 9,982 | `4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923` |
| `config.json` | 135 | `24fff75ee57b1c33364279eb1187fdc3efe04cdfb4dfdd491dcfcafefacf7068` |
| **Total** | **254,022,226** (242.3 MiB) | |

`encoder.int8.onnx`, `vocab.txt` and `config.json` are the same bytes as in the GigaAM v4 and GigaAM-Dev 10K repositories (the fine-tune changed only the decoder and joint), so Hex RU copies a file it already has under another model instead of downloading it again. `manifest.json`, when present, is the list the Hex RU APK bundles (names, sizes and SHA-256 of the files); informational.

## Layout

The files follow the GigaAM RNN-T layout of [onnx-asr](https://github.com/istupakov/onnx-asr) (MIT, Ilya Stupakov), opset 20:

| File | Inputs | Outputs |
|---|---|---|
| `encoder.int8.onnx` | `audio_signal` f32 `[B, 64, T]`, `length` i64 `[B]` | `encoded` f32 `[B, 768, T']`, `encoded_len` i32 `[B]` |
| `decoder.onnx` | `x` i64 `[B, 1]`, `h.1` / `c.1` f32 `[1, B, 320]` | `dec` f32 `[B, 1, 320]`, `h` / `c` f32 `[1, B, 320]` |
| `joint.onnx` | `enc` f32 `[B, 768, 1]`, `dec` f32 `[B, 320, 1]` | `joint` f32 `[B, 1, 1, 1025]` |

`vocab.txt` is in onnx-asr's format (1024 SentencePiece pieces with `▁` for a space, then `<blk>` 1024); `config.json` names `features_size` 64, `subsampling_factor` 4 and `max_tokens_per_step` 10. The feature preprocessor is not among the files: onnx-asr's 44 KB `gigaam_v4.onnx` is bundled in the Hex RU APK and copied beside the weights. Hex RU runs the three graphs with a Kotlin port of onnx-asr's `GigaamV2Rnnt` greedy decoding.

## How it was built

`tools/gigaam-dev-onnx/convert.py --variant dev` in [github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex) builds it from two pinned GGUF files: the fine-tune `GigaAM-Dev-Q8_0.gguf` from alesha-pro/GigaAM-Dev-GGUF (revision `102584fc`, SHA-256 `058bf20a7e3ad2184b25178aa4ec00fcaf6f7622d4563641521d0e98f6b7448b`) and the stock `gigaam-v4-e2e-rnnt-Q8_0.gguf` from handy-computer it was made from (revision `442d9ac7`, SHA-256 `debd6179b9948beba5c60c0944285e577f732610dd50dee1233884e4b46e3e29`):

1. The stock model is loaded from the `v4_rnnt` PyTorch checkpoint of ai-sage/GigaAM-v4 (`gigaam.load_model`, CPU, fp32 encoder).
2. The two GGUFs are compared tensor by tensor. Exactly the 8 tensors alesha-pro trained must differ — the prediction network's embedding and LSTM, and the joint network's two projections (`pred.embed.weight`, `pred.lstm.0.Wx`, `pred.lstm.0.Wh`, `pred.lstm.0.bias`, `joint.pred.weight`, `joint.pred.bias`, `joint.out.weight`, `joint.out.bias`); the script aborts if anything else differs or if any of the eight is unchanged.
3. Those 8 tensors are dequantized from Q8_0 to fp32 and substituted into the PyTorch model; nothing else is touched, and the encoder, the acoustic projection and the tokenizer are the stock v4 ones.
4. The encoder, decoder and joint are exported with `torch.onnx.export(..., dynamo=True, opset_version=20)`; the exporter's per-node debug metadata is dropped.
5. The encoder is quantized with `onnxruntime.quantization.quantize_dynamic(weight_type=QUInt8, op_types_to_quantize=["MatMul"], per_channel=True)` — the same structure as [istupakov/gigaam-v4-onnx](https://huggingface.co/istupakov/gigaam-v4-onnx). The decoder and joint, the parts the fine-tune changed, stay fp32.
6. `vocab.txt`, `config.json` and `manifest.json` are written.

Because the encoder is untouched, it comes out byte-identical to the GigaAM v4 and GigaAM-Dev 10K exports (the SHA-256 above); `convert.py --verify-shared-encoder` checks this.

## What the fine-tune is (from alesha-pro's card)

- Only 8 tensors in the RNN-T prediction network and joint projections were trained — 1,581,505 parameters — with RNN-T loss plus KL regularization toward the frozen v4 head, followed by weight-delta scaling. The acoustic encoder, the acoustic projection and the SentencePiece tokenizer were frozen.
- The training speech is 100% synthetic: 18,016 utterances (about 21 hours) generated with Silero V5 CIS Base across 18 synthetic voices, mixing IT/AI terminology, Russian inflections and everyday Russian speech.
- alesha-pro's benchmarks, run through the Hex CLI in Russian mode on raw model output: real IT podcasts (Podlodka + DevZen, exact term mentions of 293) 211 vs 75 for stock v4; additional DevZen episodes (strict terms of 95) 52 vs 40; short technical phrases (core of 320) 270 vs 191; everyday Russian FLEURS WER 3.66% vs 3.47% for stock v4.
- The author's known trade-off: *"GigaAM-Dev occasionally prefers the tech spelling for ambiguous Russian nouns (for example, 'мой сосед докер' can transcribe as 'мой сосед Docker')."*

## Validation

Five short Russian clips with developer terms (16 kHz, synthesized speech; under `tests/fixtures/gigaam-dev` in Hex's source). The PyTorch model with the fine-tuned tensors, this int8 ONNX through onnx-asr's own `GigaamV2Rnnt`, and alesha-pro's Q8_0 GGUF through transcribe.cpp all wrote the same text on all five clips (5/5). Not checked: running on a phone (ONNX Runtime for Android, XNNPACK), long or noisy audio, and anything beyond these five clips.

## Attribution

- **The fine-tune**: [alesha-pro/GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF) by **alesha-pro**, **MIT** — an independent community fine-tune, not affiliated with or endorsed by the upstream authors. The "License & Attributions" section of the author's card is reproduced in `licenses/GigaAM-Dev-GGUF-NOTICE.txt`; the MIT texts shipped under `licenses/` are carried unmodified in `licenses/alesha-pro-GigaAM-Dev-GGUF/`.
- **Base model**: [ai-sage/GigaAM-v4](https://huggingface.co/ai-sage/GigaAM-v4) by the GigaAM authors — SberDevices' GigaChat team ([salute-developers/GigaAM](https://github.com/salute-developers/GigaAM)) — **MIT**. Licence text: `licenses/GigaAM-v4-MIT.txt`.
- **Base GGUF conversion**: [handy-computer/gigaam-v4-e2e-rnnt-gguf](https://huggingface.co/handy-computer/gigaam-v4-e2e-rnnt-gguf), MIT.
- **Synthetic speech the fine-tune was trained on**: [Silero V5 CIS Base](https://github.com/snakers4/silero-models), MIT (per the author's card).
- **ONNX layout and the feature preprocessor**: [onnx-asr](https://github.com/istupakov/onnx-asr) by Ilya Stupakov, **MIT**. Licence text: `licenses/onnx-asr-MIT.txt`.
- **Conversion script and these ONNX files**: Hex RU ([github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex), `tools/gigaam-dev-onnx`), MIT.

The ONNX files are published under MIT, as the fine-tune and the base model are.

---

# GigaAM-Dev ONNX

[GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF) от **alesha-pro** — **дообучение alesha-pro головы GigaAM v4 E2E RNN-T под термины разработчика**, сделанное поверх ai-sage/GigaAM-v4, — в виде ONNX-файлов для [Hex RU](https://github.com/pecherskiy-v/hex) на Android: русская диктовка, в которой IT- и AI-термины, названия моделей и консольных инструментов выходят латиницей («Claude Code», «GitHub Actions», «vLLM»), а не искажённой кириллицей, прямо на телефоне в ONNX Runtime. MatMul энкодера в int8, декодер и joint в fp32; всего 242 МиБ.

В Hex RU это модель, которую Настройки › Диктовка › Модель на телефоне показывают как **«GigaAM-Dev — русский, термины разработчика латиницей»**, рядом с исходным [GigaAM v4](https://huggingface.co/Valeriy-P/gigaam-v4-onnx) и экспериментальным [GigaAM-Dev 10K](https://huggingface.co/Valeriy-P/gigaam-dev-10k-onnx).

Этот репозиторий — только конвертация дообучения в ONNX. Само дообучение — данные, метод и его бенчмарки — работа alesha-pro; ниже — пересказ карточки автора, а карточка автора остаётся основным описанием.

## Файлы

| Файл | Байт | SHA-256 |
|---|---:|---|
| `encoder.int8.onnx` | 246 693 030 | `7d9a91d04c996e65f18faeaf3e8d9290b0a9e0fe1a75585b3741c3bdb687eed9` |
| `decoder.onnx` | 4 604 445 | `5e3b500594b98b787a0dcb3c81863ab41567cc3ea6c27ccc619f7063cd02af36` |
| `joint.onnx` | 2 714 634 | `cfb85e0b0813825d0e6b29faa63fece0239e99c90fac5cb87f21cf0344c24445` |
| `vocab.txt` | 9 982 | `4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923` |
| `config.json` | 135 | `24fff75ee57b1c33364279eb1187fdc3efe04cdfb4dfdd491dcfcafefacf7068` |
| **Всего** | **254 022 226** (242,3 МиБ) | |

`encoder.int8.onnx`, `vocab.txt` и `config.json` — те же байты, что в репозиториях GigaAM v4 и GigaAM-Dev 10K (дообучение меняло только декодер и joint), поэтому Hex RU не скачивает файл повторно, если он уже есть у другой модели на телефоне. `manifest.json`, если он есть, — список, который приложение Hex RU несёт с собой (имена, размеры и SHA-256 файлов); справочный.

## Раскладка

Файлы следуют раскладке GigaAM RNN-T из [onnx-asr](https://github.com/istupakov/onnx-asr) (MIT, Илья Ступаков), opset 20:

| Файл | Входы | Выходы |
|---|---|---|
| `encoder.int8.onnx` | `audio_signal` f32 `[B, 64, T]`, `length` i64 `[B]` | `encoded` f32 `[B, 768, T']`, `encoded_len` i32 `[B]` |
| `decoder.onnx` | `x` i64 `[B, 1]`, `h.1` / `c.1` f32 `[1, B, 320]` | `dec` f32 `[B, 1, 320]`, `h` / `c` f32 `[1, B, 320]` |
| `joint.onnx` | `enc` f32 `[B, 768, 1]`, `dec` f32 `[B, 320, 1]` | `joint` f32 `[B, 1, 1, 1025]` |

`vocab.txt` — в формате onnx-asr (1024 кусочка SentencePiece с `▁` вместо пробела, затем `<blk>` 1024); `config.json` задаёт `features_size` 64, `subsampling_factor` 4 и `max_tokens_per_step` 10. Предобработчик признаков среди файлов отсутствует: `gigaam_v4.onnx` из onnx-asr (44 КБ) лежит в APK Hex RU и копируется рядом с весами. Три графа Hex RU прогоняет портом жадного декодирования `GigaamV2Rnnt` из onnx-asr на Kotlin.

## Как собрано

`tools/gigaam-dev-onnx/convert.py --variant dev` в [github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex) собирает её из двух закреплённых GGUF: дообучения `GigaAM-Dev-Q8_0.gguf` из alesha-pro/GigaAM-Dev-GGUF (ревизия `102584fc`, SHA-256 `058bf20a7e3ad2184b25178aa4ec00fcaf6f7622d4563641521d0e98f6b7448b`) и исходного `gigaam-v4-e2e-rnnt-Q8_0.gguf` от handy-computer, на котором оно сделано (ревизия `442d9ac7`, SHA-256 `debd6179b9948beba5c60c0944285e577f732610dd50dee1233884e4b46e3e29`):

1. Исходная модель грузится из PyTorch-чекпоинта `v4_rnnt` модели ai-sage/GigaAM-v4 (`gigaam.load_model`, CPU, энкодер в fp32).
2. Два GGUF сравниваются тензор за тензором. Должны отличаться ровно 8 тензоров, которые обучал alesha-pro, — эмбеддинг и LSTM сети предсказания и две проекции joint (`pred.embed.weight`, `pred.lstm.0.Wx`, `pred.lstm.0.Wh`, `pred.lstm.0.bias`, `joint.pred.weight`, `joint.pred.bias`, `joint.out.weight`, `joint.out.bias`); скрипт останавливается, если отличается что-то ещё или если хоть один из восьми не изменился.
3. Эти 8 тензоров деквантизируются из Q8_0 в fp32 и подставляются в PyTorch-модель; больше ничего не трогается — энкодер, акустическая проекция и токенизатор остаются от исходной v4.
4. Энкодер, декодер и joint экспортируются через `torch.onnx.export(..., dynamo=True, opset_version=20)`; отладочные метаданные узлов экспортёра удаляются.
5. Энкодер квантуется функцией `onnxruntime.quantization.quantize_dynamic(weight_type=QUInt8, op_types_to_quantize=["MatMul"], per_channel=True)` — та же структура, что у [istupakov/gigaam-v4-onnx](https://huggingface.co/istupakov/gigaam-v4-onnx). Декодер и joint — то, что меняло дообучение, — остаются в fp32.
6. Пишутся `vocab.txt`, `config.json` и `manifest.json`.

Энкодер не тронут, поэтому он получается побайтово одинаковым с экспортами GigaAM v4 и GigaAM-Dev 10K (SHA-256 выше); это проверяет `convert.py --verify-shared-encoder`.

## Что такое дообучение (по карточке alesha-pro)

- Обучались только 8 тензоров в сети предсказания и проекциях joint — 1 581 505 параметров — с RNN-T-лоссом и KL-регуляризацией к замороженной голове v4, затем масштабированием дельты весов. Акустический энкодер, акустическая проекция и токенизатор SentencePiece были заморожены.
- Речь для обучения на 100% синтетическая: 18 016 фраз (около 21 часа), сгенерированных Silero V5 CIS Base на 18 синтетических голосах, — смесь IT/AI-терминологии, русских склонений и обычной русской речи.
- Бенчмарки alesha-pro (через Hex CLI в русском режиме, сырой вывод модели): реальные IT-подкасты (Podlodka + DevZen, точные упоминания терминов из 293) — 211 против 75 у исходной v4; дополнительные выпуски DevZen (строгие термины из 95) — 52 против 40; короткие технические фразы (ядро из 320) — 270 против 191; WER на повседневном русском FLEURS — 3,66% против 3,47% у исходной v4.
- Слово автора об ограничениях: *«GigaAM-Dev occasionally prefers the tech spelling for ambiguous Russian nouns (for example, 'мой сосед докер' can transcribe as 'мой сосед Docker')»* — то есть изредка предпочитает техническое написание для неоднозначных русских слов.

## Проверка

Пять коротких русских клипов с терминами разработчика (16 кГц, синтезированная речь; лежат в исходниках Hex под `tests/fixtures/gigaam-dev`). PyTorch-модель с дообученными тензорами, этот int8 ONNX через собственный `GigaamV2Rnnt` onnx-asr и GGUF Q8_0 от alesha-pro через transcribe.cpp написали одинаковый текст на всех пяти клипах (5/5). Не проверялось: работа на телефоне (ONNX Runtime для Android, XNNPACK), длинный или зашумлённый звук и что-либо за пределами этих пяти клипов.

## Атрибуция

- **Дообучение**: [alesha-pro/GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF) — **alesha-pro**, **MIT**; независимое дообучение от участника сообщества, не связанное с авторами исходной модели и не одобренное ими. Раздел «License & Attributions» карточки автора воспроизведён в `licenses/GigaAM-Dev-GGUF-NOTICE.txt`; MIT-тексты, которые автор кладёт в `licenses/`, перенесены без изменений в `licenses/alesha-pro-GigaAM-Dev-GGUF/`.
- **Исходная модель**: [ai-sage/GigaAM-v4](https://huggingface.co/ai-sage/GigaAM-v4) от авторов GigaAM — команды GigaChat компании SberDevices ([salute-developers/GigaAM](https://github.com/salute-developers/GigaAM)), — **MIT**. Текст лицензии: `licenses/GigaAM-v4-MIT.txt`.
- **Исходная GGUF-конвертация**: [handy-computer/gigaam-v4-e2e-rnnt-gguf](https://huggingface.co/handy-computer/gigaam-v4-e2e-rnnt-gguf), MIT.
- **Синтетическая речь, на которой обучалось дообучение**: [Silero V5 CIS Base](https://github.com/snakers4/silero-models), MIT (по карточке автора).
- **Раскладка ONNX и предобработчик признаков**: [onnx-asr](https://github.com/istupakov/onnx-asr) Ильи Ступакова, **MIT**. Текст лицензии: `licenses/onnx-asr-MIT.txt`.
- **Скрипт конвертации и эти ONNX-файлы**: Hex RU ([github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex), `tools/gigaam-dev-onnx`), MIT.

ONNX-файлы публикуются под MIT — как дообучение и исходная модель.
