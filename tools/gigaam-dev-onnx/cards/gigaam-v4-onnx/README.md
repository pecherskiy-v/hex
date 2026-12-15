---
license: mit
language:
  - ru
pipeline_tag: automatic-speech-recognition
base_model: ai-sage/GigaAM-v4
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
library_name: onnx
---

# GigaAM v4 ONNX

ONNX files of [ai-sage/GigaAM-v4](https://huggingface.co/ai-sage/GigaAM-v4) — the stock Russian E2E RNN-T model (`v4_rnnt`, 238M parameters), **no fine-tuning** — packaged for [Hex RU](https://github.com/pecherskiy-v/hex) on Android: Russian speech to text with capital letters and punctuation, running on the phone in ONNX Runtime. The encoder's MatMuls are int8, the decoder and joint networks are fp32; 242 MiB in all.

In Hex RU it is the model that Settings › Dictation › Model on the phone lists as **GigaAM v4 — Russian, with punctuation**, beside [GigaAM-Dev](https://huggingface.co/Valeriy-P/gigaam-dev-onnx) and [GigaAM-Dev 10K](https://huggingface.co/Valeriy-P/gigaam-dev-10k-onnx), two fine-tunes of the same encoder for developer terminology.

## Files

| File | Bytes | SHA-256 |
|---|---:|---|
| `encoder.int8.onnx` | 246,693,030 | `7d9a91d04c996e65f18faeaf3e8d9290b0a9e0fe1a75585b3741c3bdb687eed9` |
| `decoder.onnx` | 4,604,445 | `355dea20c6a65a3348d5cacbc178d4d30cb844fba76f3005868557a6dc4c0d36` |
| `joint.onnx` | 2,714,634 | `f9016c52b86a12477ede87689217d1825b4f6989b6127af685b6454d793e12b9` |
| `vocab.txt` | 9,982 | `4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923` |
| `config.json` | 135 | `24fff75ee57b1c33364279eb1187fdc3efe04cdfb4dfdd491dcfcafefacf7068` |
| **Total** | **254,022,226** (242.3 MiB) | |

`encoder.int8.onnx`, `vocab.txt` and `config.json` are the same bytes as in the GigaAM-Dev and GigaAM-Dev 10K repositories (the fine-tunes changed only the decoder and joint), so Hex RU copies a file it already has under another model instead of downloading it again. `manifest.json`, when present, is the list the Hex RU APK bundles (names, sizes and SHA-256 of the files); informational.

## Layout

The files follow the GigaAM RNN-T layout of [onnx-asr](https://github.com/istupakov/onnx-asr) (MIT, Ilya Stupakov), opset 20:

| File | Inputs | Outputs |
|---|---|---|
| `encoder.int8.onnx` | `audio_signal` f32 `[B, 64, T]`, `length` i64 `[B]` | `encoded` f32 `[B, 768, T']`, `encoded_len` i32 `[B]` |
| `decoder.onnx` | `x` i64 `[B, 1]`, `h.1` / `c.1` f32 `[1, B, 320]` | `dec` f32 `[B, 1, 320]`, `h` / `c` f32 `[1, B, 320]` |
| `joint.onnx` | `enc` f32 `[B, 768, 1]`, `dec` f32 `[B, 320, 1]` | `joint` f32 `[B, 1, 1, 1025]` |

`vocab.txt` is in onnx-asr's format (1024 SentencePiece pieces with `▁` for a space, then `<blk>` 1024); `config.json` names `features_size` 64, `subsampling_factor` 4 and `max_tokens_per_step` 10. The feature preprocessor is not among the files: onnx-asr's 44 KB `gigaam_v4.onnx` is bundled in the Hex RU APK and copied beside the weights. Hex RU runs the three graphs with a Kotlin port of onnx-asr's `GigaamV2Rnnt` greedy decoding.

## How it was built

`tools/gigaam-dev-onnx/convert.py --variant v4` in [github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex) builds it from the `v4_rnnt` PyTorch checkpoint of ai-sage/GigaAM-v4 (the URL and MD5 that the `gigaam` package pins):

1. `gigaam.load_model("v4_rnnt", device="cpu", fp16_encoder=False)`. No tensor is substituted: the weights are the stock checkpoint's.
2. The encoder, decoder and joint are exported with `torch.onnx.export(..., dynamo=True, opset_version=20)`; the exporter's per-node debug metadata is dropped.
3. The encoder is quantized with `onnxruntime.quantization.quantize_dynamic(weight_type=QUInt8, op_types_to_quantize=["MatMul"], per_channel=True)`: the attention and feed-forward MatMuls become `DynamicQuantizeLinear` + `MatMulInteger` (+ `Cast`/`Mul`), the Conv layers stay fp32 — the same structure as [istupakov/gigaam-v4-onnx](https://huggingface.co/istupakov/gigaam-v4-onnx). The decoder (4.6 MB) and joint (2.7 MB) stay fp32.
4. `vocab.txt`, `config.json` and `manifest.json` are written.

The export is deterministic: run for v4, GigaAM-Dev and GigaAM-Dev 10K, `encoder.int8.onnx` comes out byte-identical (the SHA-256 above), which `convert.py --verify-shared-encoder` checks.

## Validation

Five short Russian clips with developer terms (16 kHz, synthesized speech; under `tests/fixtures/gigaam-dev` in Hex's source). The PyTorch model, this int8 ONNX through onnx-asr's own `GigaamV2Rnnt`, and the stock Q8_0 GGUF of handy-computer through transcribe.cpp all wrote the same text on all five clips (5/5). Not checked: running on a phone (ONNX Runtime for Android, XNNPACK), long or noisy audio, and anything beyond these five clips.

## Attribution

- **Base model**: [ai-sage/GigaAM-v4](https://huggingface.co/ai-sage/GigaAM-v4) by the GigaAM authors — SberDevices' GigaChat team ([salute-developers/GigaAM](https://github.com/salute-developers/GigaAM)) — **MIT**. Licence text: `licenses/GigaAM-v4-MIT.txt`.
- **GGUF used as the validation reference**: [handy-computer/gigaam-v4-e2e-rnnt-gguf](https://huggingface.co/handy-computer/gigaam-v4-e2e-rnnt-gguf), MIT, inherited from the base model.
- **ONNX layout and the feature preprocessor**: [onnx-asr](https://github.com/istupakov/onnx-asr) by Ilya Stupakov, **MIT**. Licence text: `licenses/onnx-asr-MIT.txt`.
- **Conversion script and these ONNX files**: Hex RU ([github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex), `tools/gigaam-dev-onnx`), MIT.

The ONNX files are published under MIT, as the base model is.

---

# GigaAM v4 ONNX

[GigaAM v4](https://huggingface.co/ai-sage/GigaAM-v4) от её авторов (SberDevices, команда GigaChat) — исходная российская модель распознавания речи E2E RNN-T (`v4_rnnt`, 238 млн параметров), **без дообучения**, — в виде ONNX-файлов для [Hex RU](https://github.com/pecherskiy-v/hex) на Android: русская речь в текст с заглавными буквами и пунктуацией, прямо на телефоне в ONNX Runtime. MatMul энкодера в int8, декодер и joint в fp32; всего 242 МиБ.

В Hex RU это модель, которую Настройки › Диктовка › Модель на телефоне показывают как **«GigaAM v4 — русский, с пунктуацией»**, рядом с [GigaAM-Dev](https://huggingface.co/Valeriy-P/gigaam-dev-onnx) и [GigaAM-Dev 10K](https://huggingface.co/Valeriy-P/gigaam-dev-10k-onnx) — дообучениями того же энкодера под термины разработчика.

## Файлы

| Файл | Байт | SHA-256 |
|---|---:|---|
| `encoder.int8.onnx` | 246 693 030 | `7d9a91d04c996e65f18faeaf3e8d9290b0a9e0fe1a75585b3741c3bdb687eed9` |
| `decoder.onnx` | 4 604 445 | `355dea20c6a65a3348d5cacbc178d4d30cb844fba76f3005868557a6dc4c0d36` |
| `joint.onnx` | 2 714 634 | `f9016c52b86a12477ede87689217d1825b4f6989b6127af685b6454d793e12b9` |
| `vocab.txt` | 9 982 | `4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923` |
| `config.json` | 135 | `24fff75ee57b1c33364279eb1187fdc3efe04cdfb4dfdd491dcfcafefacf7068` |
| **Всего** | **254 022 226** (242,3 МиБ) | |

`encoder.int8.onnx`, `vocab.txt` и `config.json` — те же байты, что в репозиториях GigaAM-Dev и GigaAM-Dev 10K (дообучения меняли только декодер и joint), поэтому Hex RU не скачивает файл повторно, если он уже есть у другой модели на телефоне. `manifest.json`, если он есть, — список, который приложение Hex RU несёт с собой (имена, размеры и SHA-256 файлов); справочный.

## Раскладка

Файлы следуют раскладке GigaAM RNN-T из [onnx-asr](https://github.com/istupakov/onnx-asr) (MIT, Илья Ступаков), opset 20:

| Файл | Входы | Выходы |
|---|---|---|
| `encoder.int8.onnx` | `audio_signal` f32 `[B, 64, T]`, `length` i64 `[B]` | `encoded` f32 `[B, 768, T']`, `encoded_len` i32 `[B]` |
| `decoder.onnx` | `x` i64 `[B, 1]`, `h.1` / `c.1` f32 `[1, B, 320]` | `dec` f32 `[B, 1, 320]`, `h` / `c` f32 `[1, B, 320]` |
| `joint.onnx` | `enc` f32 `[B, 768, 1]`, `dec` f32 `[B, 320, 1]` | `joint` f32 `[B, 1, 1, 1025]` |

`vocab.txt` — в формате onnx-asr (1024 кусочка SentencePiece с `▁` вместо пробела, затем `<blk>` 1024); `config.json` задаёт `features_size` 64, `subsampling_factor` 4 и `max_tokens_per_step` 10. Предобработчик признаков среди файлов отсутствует: `gigaam_v4.onnx` из onnx-asr (44 КБ) лежит в APK Hex RU и копируется рядом с весами. Три графа Hex RU прогоняет портом жадного декодирования `GigaamV2Rnnt` из onnx-asr на Kotlin.

## Как собрано

`tools/gigaam-dev-onnx/convert.py --variant v4` в [github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex) собирает её из PyTorch-чекпоинта `v4_rnnt` модели ai-sage/GigaAM-v4 (URL и MD5, которые закреплены в пакете `gigaam`):

1. `gigaam.load_model("v4_rnnt", device="cpu", fp16_encoder=False)`. Ни один тензор не подменяется: веса — из исходного чекпоинта.
2. Энкодер, декодер и joint экспортируются через `torch.onnx.export(..., dynamo=True, opset_version=20)`; отладочные метаданные узлов экспортёра удаляются.
3. Энкодер квантуется функцией `onnxruntime.quantization.quantize_dynamic(weight_type=QUInt8, op_types_to_quantize=["MatMul"], per_channel=True)`: MatMul внимания и feed-forward превращаются в `DynamicQuantizeLinear` + `MatMulInteger` (+ `Cast`/`Mul`), слои Conv остаются в fp32 — та же структура, что у [istupakov/gigaam-v4-onnx](https://huggingface.co/istupakov/gigaam-v4-onnx). Декодер (4,6 МБ) и joint (2,7 МБ) остаются в fp32.
4. Пишутся `vocab.txt`, `config.json` и `manifest.json`.

Экспорт детерминирован: для v4, GigaAM-Dev и GigaAM-Dev 10K `encoder.int8.onnx` получается побайтово одинаковым (SHA-256 выше); это проверяет `convert.py --verify-shared-encoder`.

## Проверка

Пять коротких русских клипов с терминами разработчика (16 кГц, синтезированная речь; лежат в исходниках Hex под `tests/fixtures/gigaam-dev`). PyTorch-модель, этот int8 ONNX через собственный `GigaamV2Rnnt` onnx-asr и исходный GGUF Q8_0 от handy-computer через transcribe.cpp написали одинаковый текст на всех пяти клипах (5/5). Не проверялось: работа на телефоне (ONNX Runtime для Android, XNNPACK), длинный или зашумлённый звук и что-либо за пределами этих пяти клипов.

## Атрибуция

- **Исходная модель**: [ai-sage/GigaAM-v4](https://huggingface.co/ai-sage/GigaAM-v4) от авторов GigaAM — команды GigaChat компании SberDevices ([salute-developers/GigaAM](https://github.com/salute-developers/GigaAM)), — **MIT**. Текст лицензии: `licenses/GigaAM-v4-MIT.txt`.
- **GGUF, использованный как эталон при проверке**: [handy-computer/gigaam-v4-e2e-rnnt-gguf](https://huggingface.co/handy-computer/gigaam-v4-e2e-rnnt-gguf), MIT, унаследовано от исходной модели.
- **Раскладка ONNX и предобработчик признаков**: [onnx-asr](https://github.com/istupakov/onnx-asr) Ильи Ступакова, **MIT**. Текст лицензии: `licenses/onnx-asr-MIT.txt`.
- **Скрипт конвертации и эти ONNX-файлы**: Hex RU ([github.com/pecherskiy-v/hex](https://github.com/pecherskiy-v/hex), `tools/gigaam-dev-onnx`), MIT.

ONNX-файлы публикуются под MIT — как исходная модель.
