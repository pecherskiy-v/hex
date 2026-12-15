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
  - experimental
library_name: onnx
---

# GigaAM-Dev 10K ONNX

ONNX files of the **experimental** GigaAM-Dev 10K variant of [alesha-pro/GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF) — **alesha-pro's fine-tune of the GigaAM v4 E2E RNN-T head for developer terminology, trained with 10,000 additional technical spellings**, made from ai-sage/GigaAM-v4 — packaged for [Hex RU](https://github.com/pecherskiy-v/hex) on Android: Russian dictation with a stronger recall of rare libraries, packages and CLI flags in Latin script, running on the phone in ONNX Runtime. The encoder's MatMuls are int8, the decoder and joint networks are fp32; 242 MiB in all.

In Hex RU it is the model that Settings › Dictation › Model on the phone lists as **GigaAM-Dev 10K — Experimental, more terms**, beside the stock [GigaAM v4](https://huggingface.co/Valeriy-P/gigaam-v4-onnx) and the everyday [GigaAM-Dev](https://huggingface.co/Valeriy-P/gigaam-dev-onnx). It switches to Latin script on ordinary speech more readily than GigaAM-Dev; see the trade-offs below.

This repository is only a conversion of the fine-tune to ONNX. The fine-tune itself — the training data, the method and its benchmarks — is alesha-pro's work; the summary below is quoted from the author's card, and the author's card remains the authoritative description.

## Files

| File | Bytes | SHA-256 |
|---|---:|---|
| `encoder.int8.onnx` | 246,693,030 | `7d9a91d04c996e65f18faeaf3e8d9290b0a9e0fe1a75585b3741c3bdb687eed9` |
| `decoder.onnx` | 4,604,445 | `cb3bc2416b55868192118ba6046cc377c1aca0ed3fa4e9a0654c59bf04da4d0e` |
| `joint.onnx` | 2,714,634 | `1d8c5b3060a7b1b69b70847cb252363433431a6a8848a711b7e7a96031ef12e1` |
| `vocab.txt` | 9,982 | `4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923` |
| `config.json` | 135 | `24fff75ee57b1c33364279eb1187fdc3efe04cdfb4dfdd491dcfcafefacf7068` |
| **Total** | **254,022,226** (242.3 MiB) | |

`encoder.int8.onnx`, `vocab.txt` and `config.json` are the same bytes as in the GigaAM v4 and GigaAM-Dev repositories (the fine-tune changed only the decoder and joint), so Hex RU copies a file it already has under another model instead of downloading it again. `manifest.json`, when present, is the list the Hex RU APK bundles (names, sizes and SHA-256 of the files); informational.

## Layout

The files follow the GigaAM RNN-T layout of [onnx-asr](https://github.com/istupakov/onnx-asr) (MIT, Ilya Stupakov), opset 20:

| File | Inputs | Outputs |
|---|---|---|
| `encoder.int8.onnx` | `audio_signal` f32 `[B, 64, T]`, `length` i64 `[B]` | `encoded` f32 `[B, 768, T']`, `encoded_len` i32 `[B]` |
| `decoder.onnx` | `x` i64 `[B, 1]`, `h.1` / `c.1` f32 `[1, B, 320]` | `dec` f32 `[B, 1, 320]`, `h` / `c` f32 `[1, B, 320]` |
| `joint.onnx` | `enc` f32 `[B, 768, 1]`, `dec` f32 `[B, 320, 1]` | `joint` f32 `[B, 1, 1, 1025]` |

`vocab.txt` is in onnx-asr's format (1024 SentencePiece pieces with `▁` for a space, then `<blk>` 1024); `config.json` names `features_size` 64, `subsampling_factor` 4 and `max_tokens_per_step` 10. The feature preprocessor is not among the files: onnx-asr's 44 KB `gigaam_v4.onnx` is bundled in the Hex RU APK and copied beside the weights. Hex RU runs the three graphs with a Kotlin port of onnx-asr's `GigaamV2Rnnt` greedy decoding.

## How it was built

`tools/gigaam-dev-onnx/convert.py --variant dev10k` in [github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex) builds it from two pinned GGUF files: the fine-tune `GigaAM-Dev-10K-Q8_0.gguf` from alesha-pro/GigaAM-Dev-GGUF (revision `102584fc`, SHA-256 `357dd506d0b4420600d8167e0beccdfceadc522a018622a406a3a03d9d22cc85`) and the stock `gigaam-v4-e2e-rnnt-Q8_0.gguf` from handy-computer it was made from (revision `442d9ac7`, SHA-256 `debd6179b9948beba5c60c0944285e577f732610dd50dee1233884e4b46e3e29`) — the same procedure as for GigaAM-Dev:

1. The stock model is loaded from the `v4_rnnt` PyTorch checkpoint of ai-sage/GigaAM-v4 (`gigaam.load_model`, CPU, fp32 encoder).
2. The two GGUFs are compared tensor by tensor. Exactly the 8 tensors alesha-pro trained must differ — the prediction network's embedding and LSTM, and the joint network's two projections (`pred.embed.weight`, `pred.lstm.0.Wx`, `pred.lstm.0.Wh`, `pred.lstm.0.bias`, `joint.pred.weight`, `joint.pred.bias`, `joint.out.weight`, `joint.out.bias`); the script aborts if anything else differs or if any of the eight is unchanged.
3. Those 8 tensors are dequantized from Q8_0 to fp32 and substituted into the PyTorch model; nothing else is touched, and the encoder, the acoustic projection and the tokenizer are the stock v4 ones.
4. The encoder, decoder and joint are exported with `torch.onnx.export(..., dynamo=True, opset_version=20)`; the exporter's per-node debug metadata is dropped.
5. The encoder is quantized with `onnxruntime.quantization.quantize_dynamic(weight_type=QUInt8, op_types_to_quantize=["MatMul"], per_channel=True)` — the same structure as [istupakov/gigaam-v4-onnx](https://huggingface.co/istupakov/gigaam-v4-onnx). The decoder and joint, the parts the fine-tune changed, stay fp32.
6. `vocab.txt`, `config.json` and `manifest.json` are written.

Because the encoder is untouched, it comes out byte-identical to the GigaAM v4 and GigaAM-Dev exports (the SHA-256 above); `convert.py --verify-shared-encoder` checks this.

## What the fine-tune is (from alesha-pro's card)

- As with GigaAM-Dev, only 8 tensors in the RNN-T prediction network and joint projections were trained — 1,581,505 parameters — with RNN-T loss plus KL regularization toward the frozen v4 head, followed by weight-delta scaling. The acoustic encoder, the acoustic projection and the SentencePiece tokenizer were frozen.
- The training speech is 100% synthetic: 150,121 utterances (about 128 hours) generated with Silero V5 CIS Base, adding 10,000 technical spellings plus ordinary-speech controls.
- alesha-pro's benchmarks: on the extended 10,000-term synthetic test set, 3,278 exact spellings against 1,911 for GigaAM-Dev and 936 for stock v3; 3.62% Russian FLEURS WER; 12.20% CS-FLEURS mixed WER, against 10.66% for GigaAM-Dev.
- The author's file table describes it as *"Experimental (+10,000 technical spellings). Stronger recall on rare libraries, packages, and CLI flags, but slightly more aggressive with Latin switches on mixed/ordinary speech."*
- The author's known trade-off: *"GigaAM-Dev 10K can occasionally force Latin transliteration on rare non-technical phrases when code-switching."*

## Validation

Five short Russian clips with developer terms (16 kHz, synthesized speech; under `tests/fixtures/gigaam-dev` in Hex's source). The PyTorch model with the fine-tuned tensors and alesha-pro's Q8_0 GGUF through transcribe.cpp wrote the same text on all five clips; this int8 ONNX through onnx-asr's own `GigaamV2Rnnt` agreed on four (4/5). On the fifth, a 4.6-second clip synthesized from "Модель VLM работает на VLLM." (the voice spells the Latin abbreviations out letter by letter), PyTorch and the GGUF hallucinated past the end of the speech ("Модель ВЛМ работает на vLLM-окенизатор Сент-Спис.") while the int8 ONNX stopped at "Модель ВЛМ работает на vLLM." — the quantized encoder changed the frame logits just enough to end the utterance early, and the ONNX text is the closer of the two to what was said. The fp32 ONNX export of the same encoder reproduces PyTorch's text 5/5, so the int8 quantization of the encoder is the cause; of the other quantization recipes tried on these clips, two also scored 4/5 on the same clip and the rest lost more, so the recipe used for all three variants was kept. Not checked: running on a phone (ONNX Runtime for Android, XNNPACK), long or noisy audio, and anything beyond these five clips.

## Attribution

- **The fine-tune**: [alesha-pro/GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF) by **alesha-pro**, **MIT** — an independent community fine-tune, not affiliated with or endorsed by the upstream authors. The "License & Attributions" section of the author's card is reproduced in `licenses/GigaAM-Dev-GGUF-NOTICE.txt`; the MIT texts shipped under `licenses/` are carried unmodified in `licenses/alesha-pro-GigaAM-Dev-GGUF/`.
- **Base model**: [ai-sage/GigaAM-v4](https://huggingface.co/ai-sage/GigaAM-v4) by the GigaAM authors — SberDevices' GigaChat team ([salute-developers/GigaAM](https://github.com/salute-developers/GigaAM)) — **MIT**. Licence text: `licenses/GigaAM-v4-MIT.txt`.
- **Base GGUF conversion**: [handy-computer/gigaam-v4-e2e-rnnt-gguf](https://huggingface.co/handy-computer/gigaam-v4-e2e-rnnt-gguf), MIT.
- **Synthetic speech the fine-tune was trained on**: [Silero V5 CIS Base](https://github.com/snakers4/silero-models), MIT (per the author's card).
- **ONNX layout and the feature preprocessor**: [onnx-asr](https://github.com/istupakov/onnx-asr) by Ilya Stupakov, **MIT**. Licence text: `licenses/onnx-asr-MIT.txt`.
- **Conversion script and these ONNX files**: Hex RU ([github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex), `tools/gigaam-dev-onnx`), MIT.

The ONNX files are published under MIT, as the fine-tune and the base model are.

---

# GigaAM-Dev 10K ONNX

**Экспериментальный** вариант GigaAM-Dev 10K из [alesha-pro/GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF) — **дообучение alesha-pro головы GigaAM v4 E2E RNN-T под термины разработчика, обученное с 10 000 дополнительных технических написаний**, сделанное поверх ai-sage/GigaAM-v4, — в виде ONNX-файлов для [Hex RU](https://github.com/pecherskiy-v/hex) на Android: русская диктовка с более сильным вспоминанием редких библиотек, пакетов и флагов консольных инструментов латиницей, прямо на телефоне в ONNX Runtime. MatMul энкодера в int8, декодер и joint в fp32; всего 242 МиБ.

В Hex RU это модель, которую Настройки › Диктовка › Модель на телефоне показывают как **«GigaAM-Dev 10K — экспериментальная, больше терминов»**, рядом с исходным [GigaAM v4](https://huggingface.co/Valeriy-P/gigaam-v4-onnx) и повседневным [GigaAM-Dev](https://huggingface.co/Valeriy-P/gigaam-dev-onnx). На обычной речи она переходит на латиницу охотнее, чем GigaAM-Dev; см. ограничения ниже.

Этот репозиторий — только конвертация дообучения в ONNX. Само дообучение — данные, метод и его бенчмарки — работа alesha-pro; ниже — пересказ карточки автора, а карточка автора остаётся основным описанием.

## Файлы

| Файл | Байт | SHA-256 |
|---|---:|---|
| `encoder.int8.onnx` | 246 693 030 | `7d9a91d04c996e65f18faeaf3e8d9290b0a9e0fe1a75585b3741c3bdb687eed9` |
| `decoder.onnx` | 4 604 445 | `cb3bc2416b55868192118ba6046cc377c1aca0ed3fa4e9a0654c59bf04da4d0e` |
| `joint.onnx` | 2 714 634 | `1d8c5b3060a7b1b69b70847cb252363433431a6a8848a711b7e7a96031ef12e1` |
| `vocab.txt` | 9 982 | `4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923` |
| `config.json` | 135 | `24fff75ee57b1c33364279eb1187fdc3efe04cdfb4dfdd491dcfcafefacf7068` |
| **Всего** | **254 022 226** (242,3 МиБ) | |

`encoder.int8.onnx`, `vocab.txt` и `config.json` — те же байты, что в репозиториях GigaAM v4 и GigaAM-Dev (дообучение меняло только декодер и joint), поэтому Hex RU не скачивает файл повторно, если он уже есть у другой модели на телефоне. `manifest.json`, если он есть, — список, который приложение Hex RU несёт с собой (имена, размеры и SHA-256 файлов); справочный.

## Раскладка

Файлы следуют раскладке GigaAM RNN-T из [onnx-asr](https://github.com/istupakov/onnx-asr) (MIT, Илья Ступаков), opset 20:

| Файл | Входы | Выходы |
|---|---|---|
| `encoder.int8.onnx` | `audio_signal` f32 `[B, 64, T]`, `length` i64 `[B]` | `encoded` f32 `[B, 768, T']`, `encoded_len` i32 `[B]` |
| `decoder.onnx` | `x` i64 `[B, 1]`, `h.1` / `c.1` f32 `[1, B, 320]` | `dec` f32 `[B, 1, 320]`, `h` / `c` f32 `[1, B, 320]` |
| `joint.onnx` | `enc` f32 `[B, 768, 1]`, `dec` f32 `[B, 320, 1]` | `joint` f32 `[B, 1, 1, 1025]` |

`vocab.txt` — в формате onnx-asr (1024 кусочка SentencePiece с `▁` вместо пробела, затем `<blk>` 1024); `config.json` задаёт `features_size` 64, `subsampling_factor` 4 и `max_tokens_per_step` 10. Предобработчик признаков среди файлов отсутствует: `gigaam_v4.onnx` из onnx-asr (44 КБ) лежит в APK Hex RU и копируется рядом с весами. Три графа Hex RU прогоняет портом жадного декодирования `GigaamV2Rnnt` из onnx-asr на Kotlin.

## Как собрано

`tools/gigaam-dev-onnx/convert.py --variant dev10k` в [github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex) собирает её из двух закреплённых GGUF: дообучения `GigaAM-Dev-10K-Q8_0.gguf` из alesha-pro/GigaAM-Dev-GGUF (ревизия `102584fc`, SHA-256 `357dd506d0b4420600d8167e0beccdfceadc522a018622a406a3a03d9d22cc85`) и исходного `gigaam-v4-e2e-rnnt-Q8_0.gguf` от handy-computer, на котором оно сделано (ревизия `442d9ac7`, SHA-256 `debd6179b9948beba5c60c0944285e577f732610dd50dee1233884e4b46e3e29`), — той же процедурой, что GigaAM-Dev:

1. Исходная модель грузится из PyTorch-чекпоинта `v4_rnnt` модели ai-sage/GigaAM-v4 (`gigaam.load_model`, CPU, энкодер в fp32).
2. Два GGUF сравниваются тензор за тензором. Должны отличаться ровно 8 тензоров, которые обучал alesha-pro, — эмбеддинг и LSTM сети предсказания и две проекции joint (`pred.embed.weight`, `pred.lstm.0.Wx`, `pred.lstm.0.Wh`, `pred.lstm.0.bias`, `joint.pred.weight`, `joint.pred.bias`, `joint.out.weight`, `joint.out.bias`); скрипт останавливается, если отличается что-то ещё или если хоть один из восьми не изменился.
3. Эти 8 тензоров деквантизируются из Q8_0 в fp32 и подставляются в PyTorch-модель; больше ничего не трогается — энкодер, акустическая проекция и токенизатор остаются от исходной v4.
4. Энкодер, декодер и joint экспортируются через `torch.onnx.export(..., dynamo=True, opset_version=20)`; отладочные метаданные узлов экспортёра удаляются.
5. Энкодер квантуется функцией `onnxruntime.quantization.quantize_dynamic(weight_type=QUInt8, op_types_to_quantize=["MatMul"], per_channel=True)` — та же структура, что у [istupakov/gigaam-v4-onnx](https://huggingface.co/istupakov/gigaam-v4-onnx). Декодер и joint — то, что меняло дообучение, — остаются в fp32.
6. Пишутся `vocab.txt`, `config.json` и `manifest.json`.

Энкодер не тронут, поэтому он получается побайтово одинаковым с экспортами GigaAM v4 и GigaAM-Dev (SHA-256 выше); это проверяет `convert.py --verify-shared-encoder`.

## Что такое дообучение (по карточке alesha-pro)

- Как и у GigaAM-Dev, обучались только 8 тензоров в сети предсказания и проекциях joint — 1 581 505 параметров — с RNN-T-лоссом и KL-регуляризацией к замороженной голове v4, затем масштабированием дельты весов. Акустический энкодер, акустическая проекция и токенизатор SentencePiece были заморожены.
- Речь для обучения на 100% синтетическая: 150 121 фраза (около 128 часов), сгенерированная Silero V5 CIS Base, — с добавлением 10 000 технических написаний и фраз обычной речи для контроля.
- Бенчмарки alesha-pro: на расширенном синтетическом наборе из 10 000 терминов — 3 278 точных написаний против 1 911 у GigaAM-Dev и 936 у исходной v3; WER на русском FLEURS — 3,62%; смешанный WER на CS-FLEURS — 12,20% против 10,66% у GigaAM-Dev.
- В таблице файлов автора: *«Experimental (+10,000 technical spellings). Stronger recall on rare libraries, packages, and CLI flags, but slightly more aggressive with Latin switches on mixed/ordinary speech»* — экспериментальная, сильнее вспоминает редкие библиотеки, пакеты и флаги CLI, но чуть агрессивнее переключается на латиницу на смешанной и обычной речи.
- Слово автора об ограничениях: *«GigaAM-Dev 10K can occasionally force Latin transliteration on rare non-technical phrases when code-switching»* — то есть изредка может писать латиницей редкие нетехнические фразы при переключении языка.

## Проверка

Пять коротких русских клипов с терминами разработчика (16 кГц, синтезированная речь; лежат в исходниках Hex под `tests/fixtures/gigaam-dev`). PyTorch-модель с дообученными тензорами и GGUF Q8_0 от alesha-pro через transcribe.cpp написали одинаковый текст на всех пяти клипах; этот int8 ONNX через собственный `GigaamV2Rnnt` onnx-asr совпал на четырёх (4/5). На пятом — клипе 4,6 с, синтезированном из текста «Модель VLM работает на VLLM.» (голос произносит латинские аббревиатуры по буквам), — PyTorch и GGUF «договорили» за концом речи («Модель ВЛМ работает на vLLM-окенизатор Сент-Спис.»), а int8 ONNX остановился на «Модель ВЛМ работает на vLLM.»: квантованный энкодер чуть сдвинул логиты на кадрах, и фраза закончилась раньше; текст ONNX из двух ближе к тому, что было сказано. Экспорт того же энкодера в fp32 ONNX повторяет текст PyTorch 5/5, то есть причина — int8-квантование энкодера; из других опробованных на этих клипах рецептов два тоже дали 4/5 на том же клипе, остальные теряли больше, поэтому оставлен рецепт, общий для всех трёх вариантов. Не проверялось: работа на телефоне (ONNX Runtime для Android, XNNPACK), длинный или зашумлённый звук и что-либо за пределами этих пяти клипов.

## Атрибуция

- **Дообучение**: [alesha-pro/GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF) — **alesha-pro**, **MIT**; независимое дообучение от участника сообщества, не связанное с авторами исходной модели и не одобренное ими. Раздел «License & Attributions» карточки автора воспроизведён в `licenses/GigaAM-Dev-GGUF-NOTICE.txt`; MIT-тексты, которые автор кладёт в `licenses/`, перенесены без изменений в `licenses/alesha-pro-GigaAM-Dev-GGUF/`.
- **Исходная модель**: [ai-sage/GigaAM-v4](https://huggingface.co/ai-sage/GigaAM-v4) от авторов GigaAM — команды GigaChat компании SberDevices ([salute-developers/GigaAM](https://github.com/salute-developers/GigaAM)), — **MIT**. Текст лицензии: `licenses/GigaAM-v4-MIT.txt`.
- **Исходная GGUF-конвертация**: [handy-computer/gigaam-v4-e2e-rnnt-gguf](https://huggingface.co/handy-computer/gigaam-v4-e2e-rnnt-gguf), MIT.
- **Синтетическая речь, на которой обучалось дообучение**: [Silero V5 CIS Base](https://github.com/snakers4/silero-models), MIT (по карточке автора).
- **Раскладка ONNX и предобработчик признаков**: [onnx-asr](https://github.com/istupakov/onnx-asr) Ильи Ступакова, **MIT**. Текст лицензии: `licenses/onnx-asr-MIT.txt`.
- **Скрипт конвертации и эти ONNX-файлы**: Hex RU ([github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex), `tools/gigaam-dev-onnx`), MIT.

ONNX-файлы публикуются под MIT — как дообучение и исходная модель.
