# GigaAM v4 / GigaAM-Dev / GigaAM-Dev 10K ONNX

Builds the three GigaAM ONNX variants Hex RU for Android runs on the phone (Settings › Dictation › Model on the
phone), from one script, `convert.py --variant v4|dev|dev10k`:

| Variant | What it is | Shown in Hex RU as | Published at (when published) |
|---|---|---|---|
| `v4` | stock [ai-sage/GigaAM-v4](https://huggingface.co/ai-sage/GigaAM-v4) (`v4_rnnt`, E2E RNN-T), no fine-tuning | GigaAM v4 — Russian, with punctuation | [Valeriy-P/gigaam-v4-onnx](https://huggingface.co/Valeriy-P/gigaam-v4-onnx) |
| `dev` | [alesha-pro/GigaAM-Dev-GGUF](https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF), `GigaAM-Dev-Q8_0.gguf` — alesha-pro's fine-tune for developer terminology | GigaAM-Dev — Russian, developer terms in Latin script | [Valeriy-P/gigaam-dev-onnx](https://huggingface.co/Valeriy-P/gigaam-dev-onnx) |
| `dev10k` | same repository, `GigaAM-Dev-10K-Q8_0.gguf` — experimental, 10,000 more technical spellings | GigaAM-Dev 10K — Experimental, more terms | [Valeriy-P/gigaam-dev-10k-onnx](https://huggingface.co/Valeriy-P/gigaam-dev-10k-onnx) |

All three are MIT: the base model by SberDevices' GigaChat team, the fine-tunes by alesha-pro, the ONNX layout and
preprocessor by Ilya Stupakov's [onnx-asr](https://github.com/istupakov/onnx-asr). The Hugging Face model cards, with
the full attribution and the licence texts, are in `cards/` — one folder per repository, to be uploaded as is.

## What the fine-tunes are

Both fine-tunes are of the same kind: only eight tensors of the `v4_rnnt` head changed — the prediction network's
embedding, LSTM weights and bias, and the joint network's two linear layers (1,581,505 parameters). The encoder, the
encoder projection and the SentencePiece tokenizer are those of v4, untouched. So in all three variants the encoder
is the same, and every variant's `encoder.int8.onnx` comes out byte-identical; the manifests name one and the same
file, and Hex RU copies it from a sibling model directory instead of downloading it again. `dev10k` was trained on
10,000 additional technical spellings and, in its author's words, is "slightly more aggressive with Latin switches on
mixed/ordinary speech".

## What `convert.py` does

1. **Weights.**
   - `v4`: `gigaam.load_model("v4_rnnt", device="cpu", fp16_encoder=False)` — the stock PyTorch checkpoint, nothing
     substituted.
   - `dev`, `dev10k`: downloads the fine-tuned GGUF (checking SHA-256: Dev `058bf20a7e3ad2184b25178aa4ec00fcaf6f7622d4563641521d0e98f6b7448b`,
     Dev 10K `357dd506d0b4420600d8167e0beccdfceadc522a018622a406a3a03d9d22cc85`) and the stock
     `handy-computer/gigaam-v4-e2e-rnnt-gguf` Q8_0 it was made from, both at pinned revisions; asserts that **exactly**
     the eight expected tensors differ; loads the stock model as above, dequantizes those eight tensors to fp32 and puts
     them in place of the stock ones (`load_state_dict(strict=True)`). A ggml tensor's memory order is already PyTorch's
     `[out, in]`, so it is reshaped, not transposed. GGUF keeps the LSTM's fused bias (`bias_ih + bias_hh`), which goes
     into `bias_ih_l0` with `bias_hh_l0` zeroed — what the GGUF's own reader does.
2. Exports three graphs with `torch.onnx.export(..., dynamo=True, opset_version=20)` in onnx-asr's GigaAM v4 RNN-T layout:

   | File | Inputs | Outputs |
   |---|---|---|
   | `encoder.int8.onnx` | `audio_signal` f32 `[B, 64, T]`, `length` i64 `[B]` | `encoded` f32 `[B, 768, T']`, `encoded_len` i32 `[B]` |
   | `decoder.onnx` | `x` i64 `[B, 1]`, `h.1` / `c.1` f32 `[1, B, 320]` | `dec` f32 `[B, 1, 320]`, `h` / `c` f32 `[1, B, 320]` |
   | `joint.onnx` | `enc` f32 `[B, 768, 1]`, `dec` f32 `[B, 320, 1]` | `joint` f32 `[B, 1, 1, 1025]` |

3. Quantizes the encoder with `onnxruntime.quantization.quantize_dynamic(weight_type=QUInt8,
   op_types_to_quantize=["MatMul"], per_channel=True)`: the attention and feed-forward MatMuls become
   `DynamicQuantizeLinear` + `MatMulInteger`, the Conv layers stay fp32 — the same structure as
   `istupakov/gigaam-v4-onnx`. Other recipes (ConvInteger too, per-tensor scales, QInt8, symmetric weights or
   activations, reduce-range) changed transcripts on the test clips more; this one changed none for v4 and dev, and
   one for dev10k (below). The decoder (4.6 MB) and joint (2.7 MB) stay fp32: they hold the fine-tuned weights and
   are small. The exporter's per-node debug metadata is dropped (about 4 MB of class hierarchies no runtime reads).
4. Writes `vocab.txt` (onnx-asr's format: 1024 SentencePiece pieces with `▁` for space, then `<blk>` 1024),
   `config.json` (`features_size` 64, `subsampling_factor` 4, `max_tokens_per_step` 10) and `manifest.json` — the
   download manifest with sizes, SHA-256 and the URLs `https://huggingface.co/Valeriy-P/<repo>/resolve/main/<file>`.
   Inside Hex's checkout the manifest is also written to
   `android/app/src/main/assets/models/<model>-manifest.json`, which is what the APK ships.

The export is deterministic, which is what makes the shared encoder possible: `--verify-shared-encoder` hashes
`encoder.int8.onnx` in the three output directories, checks they are all equal and that the three manifests agree.

The feature preprocessor is not converted: onnx-asr's 44 KB `gigaam_v4.onnx` (MIT) is bundled in the APK as
`assets/models/gigaam_v4.onnx` and copied beside the weights. (It is not the same file as GigaAM v3's
`gigaam_v3.onnx`: the features differ by up to 5 on the test clips.)

## Output

`~/hex-models/gigaam-onnx/{v4,dev,dev10k}/` — 254,022,226 bytes (242.3 MiB) in five files each:

| File | Bytes | v4 | dev | dev10k |
|---|---:|---|---|---|
| `encoder.int8.onnx` | 246,693,030 | `7d9a91d0…` | same | same |
| `decoder.onnx` | 4,604,445 | `355dea20…` | `5e3b5005…` | `cb3bc241…` |
| `joint.onnx` | 2,714,634 | `f9016c52…` | `cfb85e0b…` | `1d8c5b30…` |
| `vocab.txt` | 9,982 | `4af4f592…` | same | same |
| `config.json` | 135 | `24fff75e…` | same | same |

The full hashes are in the manifests and in the cards under `cards/`. The files are not published by this script:
the owner uploads a card folder and the five files to the repository named in the manifest.

## Usage

```bash
cd tools/gigaam-dev-onnx
uv venv .venv --python 3.12
uv pip install --python .venv/bin/python -r requirements.txt

for v in v4 dev dev10k; do
  .venv/bin/python convert.py --variant $v \
    --validate ../../tests/fixtures/gigaam-dev \
    --transcribe-cli /path/to/transcribe-cli   # optional: handy-computer/transcribe.cpp's build
done
.venv/bin/python convert.py --verify-shared-encoder
```

`--out-dir` (default `~/hex-models/gigaam-onnx/<variant>`) and `--manifest-out` override where the files and the APK's
manifest copy go. `--validate` transcribes every WAV three ways — the PyTorch model with the variant's weights, the
int8 ONNX files through onnx-asr's own `GigaamV2Rnnt` adapter, and a GGUF through `transcribe-cli` when given (the
fine-tune's for dev and dev10k, the stock Q8_0 for v4) — and exits non-zero unless all agree. Hex's Kotlin decode
(`OnnxAsrDecode.rnnt`) is checked against the same clips and the int8 texts by `OnnxAsrModelsTest` on the JVM whenever
`~/hex-models/gigaam-onnx/{v4,dev,dev10k}` is on the machine.

## Validation (2026-12-15)

The five clips in `tests/fixtures/gigaam-dev` (macOS Milena TTS, 16 kHz), the int8 ONNX texts (which is also what the
phone writes):

| Clip | v4 | GigaAM-Dev | GigaAM-Dev 10K |
|---|---|---|---|
| test1 | Запусти докер-контейнер и собери проект через. | Запусти докер-контейнер и собери проект через Gre. | Запусти докер-контейнер и собери проект через Gridle. |
| test2 | Открой пул реквест в гитхабе и проверь сию пайплей. | same | same |
| test3 | Модель ВиЭЛМ работает на ВЛМ, а токенизатор Сент. | Модель VLM работает на VLLM. | Модель ВЛМ работает на vLLM. † |
| test4 | Claude Code пишет код на Kotlin, а GitHub Actions запускает тесты. | same | same |
| test5 | Нужно дообучить трансформер на GPU и закоммитить изменения в репозиторий. | same | same |

PyTorch and the GGUF wrote the same as the int8 ONNX for v4 and GigaAM-Dev (5/5 each). † For
GigaAM-Dev 10K, PyTorch and the Q8_0 GGUF write `Модель ВЛМ работает на vLLM-окенизатор Сент-Спис.` on test3 (the clip
was said as "Модель VLM работает на VLLM.", with the abbreviations spelled out; the tail is hallucinated) while every
int8 encoder recipe tried stops at `vLLM.`. The fp32 ONNX export of the same encoder reproduces PyTorch 5/5, so the
int8 quantization is the cause; `--validate` reports this as a mismatch and exits 1 for dev10k. The phone's text is
the int8 one, which is what the JVM test expects.

Not checked here: running on a phone (ORT Android, XNNPACK's share of the graph), and long or noisy audio.
