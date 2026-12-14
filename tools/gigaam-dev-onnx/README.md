# GigaAM-Dev ONNX

Converts [alesha-pro/GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF) (`GigaAM-Dev-Q8_0.gguf`, MIT) to
the ONNX files Hex Android runs as "GigaAM-Dev" (Settings › Dictation › Model on the phone, next to GigaAM v3).

## What GigaAM-Dev is

A fine-tune of `ai-sage/GigaAM-v4` (`v4_rnnt`, E2E RNN-T head) that learns developer terminology. Only eight tensors
changed: the prediction network's embedding, LSTM weights and bias, and the joint network's two linear layers (1.58 M
parameters). The encoder, the encoder projection and the SentencePiece tokenizer are those of v4, untouched.

## What `convert.py` does

1. Downloads `GigaAM-Dev-Q8_0.gguf` (checking SHA-256 `058bf20a7e3ad2184b25178aa4ec00fcaf6f7622d4563641521d0e98f6b7448b`) and
   the stock `handy-computer/gigaam-v4-e2e-rnnt-gguf` Q8_0 it was made from, both at pinned revisions, and asserts that
   **exactly** the eight expected tensors differ.
2. Loads `gigaam.load_model("v4_rnnt", device="cpu", fp16_encoder=False)`, dequantizes those eight tensors to fp32 and
   puts them in place of the stock ones (`load_state_dict(strict=True)`). A ggml tensor's memory order is already
   PyTorch's `[out, in]`, so it is reshaped, not transposed. GGUF keeps the LSTM's fused bias (`bias_ih + bias_hh`), which
   goes into `bias_ih_l0` with `bias_hh_l0` zeroed — what the GGUF's own reader does.
3. Exports three graphs with `torch.onnx.export(..., dynamo=True, opset_version=20)` in onnx-asr's GigaAM v4 RNN-T layout:

   | File | Inputs | Outputs |
   |---|---|---|
   | `encoder.int8.onnx` | `audio_signal` f32 `[B, 64, T]`, `length` i64 `[B]` | `encoded` f32 `[B, 768, T']`, `encoded_len` i32 `[B]` |
   | `decoder.onnx` | `x` i64 `[B, 1]`, `h.1` / `c.1` f32 `[1, B, 320]` | `dec` f32 `[B, 1, 320]`, `h` / `c` f32 `[1, B, 320]` |
   | `joint.onnx` | `enc` f32 `[B, 768, 1]`, `dec` f32 `[B, 320, 1]` | `joint` f32 `[B, 1, 1, 1025]` |

4. Quantizes the encoder with `onnxruntime.quantization.quantize_dynamic(weight_type=QUInt8,
   op_types_to_quantize=["MatMul"], per_channel=True)`: the 130 attention and feed-forward MatMuls become
   `DynamicQuantizeLinear` + `MatMulInteger`, the eight Conv layers stay fp32 — the same structure as
   `istupakov/gigaam-v4-onnx`. The default recipe (ConvInteger too) and per-tensor scales both changed transcripts on the
   test clips; this one did not. The decoder (4.6 MB) and joint (2.7 MB) stay fp32: they hold the fine-tuned weights and
   are small. The exporter's per-node debug metadata is dropped (4 MB of class hierarchies no runtime reads).
5. Writes `vocab.txt` (onnx-asr's format: 1024 SentencePiece pieces with `▁` for space, then `<blk>` 1024) and
   `config.json` (`features_size` 64, `subsampling_factor` 4, `max_tokens_per_step` 10), and the download manifest with
   sizes and SHA-256 hashes.

The feature preprocessor is not converted: onnx-asr's 44 KB `gigaam_v4.onnx` (MIT) is bundled in the APK as
`assets/models/gigaam_v4.onnx` and copied beside the weights, as GigaAM v3's is. (It is not the same file as the bundled
`gigaam_v3.onnx`: the features differ by up to 5 on the test clips, so v4 takes its own.)

## Output

`~/hex-models/gigaam-dev-onnx/` — 254,022,226 bytes (242.2 MiB) in five files:

| File | Bytes |
|---|---:|
| `encoder.int8.onnx` | 246,693,030 |
| `decoder.onnx` | 4,604,445 |
| `joint.onnx` | 2,714,634 |
| `vocab.txt` | 9,982 |
| `config.json` | 135 |

`android/app/src/main/assets/models/gigaam-dev-manifest.json` lists them with their SHA-256 and the placeholder
addresses under `https://huggingface.co/pecherskiy-v/gigaam-dev-onnx/resolve/main/` — the files are not published; the
owner decides where they go. Change `MANIFEST_URL_PREFIX` in `convert.py` and run it again when they are.

## Usage

```bash
cd tools/gigaam-dev-onnx
uv venv .venv --python 3.12
uv pip install --python .venv/bin/python -r requirements.txt

.venv/bin/python convert.py \
  --out-dir ~/hex-models/gigaam-dev-onnx \
  --manifest-out ../../android/app/src/main/assets/models/gigaam-dev-manifest.json \
  --validate ../../tests/fixtures/gigaam-dev \
  --transcribe-cli /path/to/transcribe-cli   # optional: handy-computer/transcribe.cpp's build
```

`--validate` transcribes every WAV three ways — the PyTorch model with the substituted weights, the ONNX files through
onnx-asr's own `GigaamV2Rnnt` adapter, and the GGUF through `transcribe-cli` when given — and fails unless all agree.
Hex's Kotlin decode (`OnnxAsrDecode.rnnt`) is checked against the same clips and texts by `OnnxAsrModelsTest` on the JVM
whenever `~/hex-models/gigaam-dev-onnx` is on the machine.

## Validation (2026-12-14)

The five clips in `tests/fixtures/gigaam-dev` (macOS Milena TTS, 16 kHz): PyTorch, ONNX fp32, ONNX int8 and the GGUF via
`transcribe-cli` (Metal backend) all wrote the same text, 5/5.

| Clip | Text |
|---|---|
| test1 | Запусти докер-контейнер и собери проект через Gre. |
| test2 | Открой пул реквест в гитхабе и проверь сию пайплей. |
| test3 | Модель VLM работает на VLLM. |
| test4 | Claude Code пишет код на Kotlin, а GitHub Actions запускает тесты. |
| test5 | Нужно дообучить трансформер на GPU и закоммитить изменения в репозиторий. |

Not checked here: running on a phone (ORT 1.32 Android, XNNPACK's share of the graph), and long or noisy audio.
