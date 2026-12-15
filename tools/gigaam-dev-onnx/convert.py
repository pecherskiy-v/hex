#!/usr/bin/env python3
"""Convert GigaAM v4 E2E RNN-T to the ONNX files Hex Android runs, in three variants (--variant):

  v4      stock ai-sage/GigaAM-v4 (the v4_rnnt PyTorch checkpoint), no fine-tuning;
  dev     alesha-pro/GigaAM-Dev-GGUF, GigaAM-Dev-Q8_0.gguf — Russian with developer terminology;
  dev10k  alesha-pro/GigaAM-Dev-GGUF, GigaAM-Dev-10K-Q8_0.gguf — experimental, 10,000 more terms.

The fine-tunes changed exactly eight tensors of the prediction and joint networks; the encoder is v4's in all
three, so every variant's encoder.int8.onnx comes out byte-identical (--verify-shared-encoder checks it across the
three output directories) and the three manifests name one and the same file.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import subprocess
import tempfile
import warnings
from dataclasses import dataclass
from pathlib import Path

import gigaam
import numpy as np
import onnx
import torch
from gguf import GGUFReader, quants
from huggingface_hub import hf_hub_download
from onnxruntime.quantization import QuantType, quantize_dynamic

DEV_REPO = "alesha-pro/GigaAM-Dev-GGUF"
DEV_REV = "102584fc3d286fb9bbfdffdec223141fe8000a2f"
DEV_FILE = "GigaAM-Dev-Q8_0.gguf"
DEV_SHA256 = "058bf20a7e3ad2184b25178aa4ec00fcaf6f7622d4563641521d0e98f6b7448b"
DEV_10K_FILE = "GigaAM-Dev-10K-Q8_0.gguf"
DEV_10K_SHA256 = "357dd506d0b4420600d8167e0beccdfceadc522a018622a406a3a03d9d22cc85"

BASE_REPO = "handy-computer/gigaam-v4-e2e-rnnt-gguf"
BASE_REV = "442d9ac7b0e71f6db48ad8021600a51bf48509c8"
BASE_FILE = "gigaam-v4-e2e-rnnt-Q8_0.gguf"
BASE_SHA256 = "debd6179b9948beba5c60c0944285e577f732610dd50dee1233884e4b46e3e29"

CHECKPOINT = "v4_rnnt"

# Where the finished files are published: one repository per variant, under this owner.
HF_OWNER = "Valeriy-P"

# GGUF tensor name -> PyTorch state_dict key in GigaAMDualASR (e2e head).
# Note: GGUF stores fused LSTM bias (bias_ih + bias_hh); we load it into bias_ih_l0
# and zero bias_hh_l0.
TENSOR_MAP = {
    "pred.embed.weight": "heads.e2e.decoder.embed.weight",
    "pred.lstm.0.Wx": "heads.e2e.decoder.lstm.weight_ih_l0",
    "pred.lstm.0.Wh": "heads.e2e.decoder.lstm.weight_hh_l0",
    "pred.lstm.0.bias": "heads.e2e.decoder.lstm.bias_ih_l0",
    "joint.pred.weight": "heads.e2e.joint.pred.weight",
    "joint.pred.bias": "heads.e2e.joint.pred.bias",
    "joint.out.weight": "heads.e2e.joint.joint_net.1.weight",
    "joint.out.bias": "heads.e2e.joint.joint_net.1.bias",
}

FILE_NAMES = ["encoder.int8.onnx", "decoder.onnx", "joint.onnx", "vocab.txt", "config.json"]
MANIFEST_VERSION = "v4-e2e-rnnt-int8"


@dataclass(frozen=True)
class Variant:
    key: str  # the --variant choice, and the output directory's name under the root
    model: str  # the manifest's "model": Hex Android's directory name for the model
    repo: str  # the Hugging Face repository the files are published to
    title: str
    gguf: str | None = None  # the fine-tune's GGUF on alesha-pro/GigaAM-Dev-GGUF; None for the stock model
    gguf_sha256: str | None = None

    @property
    def url_prefix(self) -> str:
        return f"https://huggingface.co/{HF_OWNER}/{self.repo}/resolve/main"


VARIANTS = {
    "v4": Variant("v4", "gigaam-v4", "gigaam-v4-onnx", "GigaAM v4"),
    "dev": Variant("dev", "gigaam-dev", "gigaam-dev-onnx", "GigaAM-Dev", gguf=DEV_FILE, gguf_sha256=DEV_SHA256),
    "dev10k": Variant("dev10k", "gigaam-dev-10k", "gigaam-dev-10k-onnx", "GigaAM-Dev 10K",
                      gguf=DEV_10K_FILE, gguf_sha256=DEV_10K_SHA256),
}


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def download(repo: str, name: str, revision: str, sha256: str) -> Path:
    """The file from Hugging Face at a pinned revision, checked against its SHA-256 (the first time; the hub cache
    is keyed by revision after that)."""
    path = Path(hf_hub_download(repo, name, revision=revision))
    actual = sha256_file(path)
    if actual != sha256:
        raise ValueError(f"{repo}/{name} sha256 mismatch: {actual} != {sha256}")
    return path


def verify_and_diff_gguf(fine_tuned: Path, base: Path) -> dict[str, object]:
    """The fine-tuned GGUF's tensors, after checking that it and the stock GGUF have the same tensor names and
    that exactly the eight tensors of TENSOR_MAP differ — the fine-tune touched nothing else."""
    fine_reader = GGUFReader(str(fine_tuned))
    base_reader = GGUFReader(str(base))
    fine_tensors = {t.name: t for t in fine_reader.tensors}
    base_tensors = {t.name: t for t in base_reader.tensors}

    if set(fine_tensors) != set(base_tensors):
        raise ValueError("Tensor name sets differ between the fine-tuned and the base GGUF")

    changed = sorted(
        name
        for name in fine_tensors
        if bytes(fine_tensors[name].data) != bytes(base_tensors[name].data)
    )
    expected = sorted(TENSOR_MAP)
    if changed != expected:
        raise ValueError(f"Expected exactly {expected} to differ, got {changed}")
    return fine_tensors


def dequantize_tensor(tensor, target_shape: tuple[int, ...]) -> np.ndarray:
    arr = quants.dequantize(tensor.data, tensor.tensor_type)
    # ggml memory layout ne=[in, out] already matches PyTorch [out, in] row-major order.
    return np.array(arr, dtype=np.float32, copy=True).reshape(target_shape)


def substitute_fine_tuned(model, tensors: dict[str, object]) -> None:
    """Puts the fine-tune's eight dequantized tensors in place of the stock ones."""
    sd = model.state_dict()

    for gguf_name, pt_key in TENSOR_MAP.items():
        target = sd[pt_key]
        arr = dequantize_tensor(tensors[gguf_name], tuple(target.shape))
        sd[pt_key] = torch.from_numpy(arr).to(dtype=target.dtype)

    # Zero bias_hh_l0 because GGUF stores the fused LSTM bias in pred.lstm.0.bias.
    bias_hh_key = "heads.e2e.decoder.lstm.bias_hh_l0"
    sd[bias_hh_key] = torch.zeros_like(sd[bias_hh_key])

    model.load_state_dict(sd, strict=True)


def load_stock_model():
    model = gigaam.load_model(CHECKPOINT, device="cpu", fp16_encoder=False)
    model.eval()
    return model


class _EncoderWrapper(torch.nn.Module):
    def __init__(self, encoder: torch.nn.Module):
        super().__init__()
        self.encoder = encoder

    def forward(self, audio_signal: torch.Tensor, length: torch.Tensor):
        encoded, encoded_len = self.encoder(audio_signal, length)
        return encoded, encoded_len.to(torch.int32)


def strip_node_metadata(path: Path) -> None:
    """Drops the exporter's per-node debug metadata (torch class hierarchies, fx nodes): about 4 MB in the
    encoder, and nothing a runtime reads."""
    model = onnx.load(str(path))
    for node in model.graph.node:
        node.ClearField("metadata_props")
    onnx.save(model, str(path))


def export_onnx(model, out_dir: Path) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    batch = torch.export.Dim.DYNAMIC

    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        enc_fp32 = tmp_dir / "encoder.fp32.onnx"

        # 1. Encoder
        feat_in = int(model.cfg.preprocessor.features)
        enc_wrapper = _EncoderWrapper(model.encoder).eval()
        audio_signal = torch.randn(2, feat_in, 96, dtype=torch.float32)
        length = torch.tensor([96, 80], dtype=torch.int64)
        with warnings.catch_warnings():
            warnings.simplefilter("ignore")
            torch.onnx.export(
                enc_wrapper,
                (audio_signal, length),
                str(enc_fp32),
                input_names=["audio_signal", "length"],
                output_names=["encoded", "encoded_len"],
                dynamic_shapes={
                    "audio_signal": {0: batch, 2: torch.export.Dim.AUTO},
                    "length": {0: batch},
                },
                opset_version=20,
                dynamo=True,
                external_data=False,
            )

        # Quantize encoder: per-channel MatMul-only QUInt8 (leaves Conv in fp32),
        # matching istupakov/gigaam-v4-onnx.
        quantize_dynamic(
            str(enc_fp32),
            str(out_dir / "encoder.int8.onnx"),
            weight_type=QuantType.QUInt8,
            op_types_to_quantize=["MatMul"],
            per_channel=True,
        )
    strip_node_metadata(out_dir / "encoder.int8.onnx")

    # 2. Decoder (fp32 — holds the fine-tuned weights, ~4.6 MB)
    decoder = model.heads["e2e"].decoder.eval()
    dec_inputs = decoder.input_example(2)
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        torch.onnx.export(
            decoder,
            dec_inputs,
            str(out_dir / "decoder.onnx"),
            input_names=["x", "h.1", "c.1"],
            output_names=["dec", "h", "c"],
            dynamic_shapes=({0: batch}, {1: batch}, {1: batch}),
            opset_version=20,
            dynamo=True,
            external_data=False,
        )
    strip_node_metadata(out_dir / "decoder.onnx")

    # 3. Joint (fp32 — holds the fine-tuned weights, ~2.7 MB)
    joint = model.heads["e2e"].joint.eval()
    joint_inputs = joint.input_example(2)
    with warnings.catch_warnings():
        warnings.simplefilter("ignore")
        torch.onnx.export(
            joint,
            joint_inputs,
            str(out_dir / "joint.onnx"),
            input_names=["enc", "dec"],
            output_names=["joint"],
            dynamic_shapes=({0: batch}, {0: batch}),
            opset_version=20,
            dynamo=True,
            external_data=False,
        )
    strip_node_metadata(out_dir / "joint.onnx")

    # 4. Vocab & config
    decoding = model.decodings["e2e"]
    tok = decoding.tokenizer
    blank_id = int(decoding.blank_id)
    lines = [f"{tok.id_to_str(i).replace(' ', '▁')} {i}" for i in range(blank_id)]
    lines.append(f"<blk> {blank_id}")
    (out_dir / "vocab.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")

    config = {
        "model_type": "gigaam-v4-rnnt",
        "version": "v4",
        "features_size": int(model.cfg.preprocessor.features),
        "subsampling_factor": int(model.encoder.subsampling_factor),
        "max_tokens_per_step": int(decoding.max_symbols),
    }
    (out_dir / "config.json").write_text(
        json.dumps(config, indent=2) + "\n", encoding="utf-8"
    )


def build_manifest(variant: Variant, out_dir: Path) -> dict:
    files = []
    for name in FILE_NAMES:
        p = out_dir / name
        files.append(
            {
                "name": name,
                "size": p.stat().st_size,
                "sha256": sha256_file(p),
                "url": f"{variant.url_prefix}/{name}",
            }
        )
    return {
        "model": variant.model,
        "version": MANIFEST_VERSION,
        "files": files,
    }


def write_json(path: Path, payload: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(payload, indent=2) + "\n", encoding="utf-8")


def default_manifest_out(variant: Variant) -> Path | None:
    """The APK's copy of the manifest, when the script runs inside Hex's checkout: the asset FluidModelService
    reads for this model. Outside the checkout there is no such place, and only the output directory's copy
    is written."""
    assets = Path(__file__).resolve().parents[2] / "android" / "app" / "src" / "main" / "assets" / "models"
    return (assets / f"{variant.model}-manifest.json") if assets.is_dir() else None


def verify_shared_encoder(root: Path) -> bool:
    """Whether the three variants' encoder.int8.onnx are one file: each present, each the bytes its manifest
    names, and all three the same SHA-256. Prints what it found."""
    hashes: dict[str, str] = {}
    ok = True
    print(f"{'variant':8} {'bytes':>12}  sha256")
    for variant in VARIANTS.values():
        encoder = root / variant.key / "encoder.int8.onnx"
        manifest_path = root / variant.key / "manifest.json"
        if not encoder.is_file() or not manifest_path.is_file():
            print(f"{variant.key:8} {'missing':>12}  ({encoder if not encoder.is_file() else manifest_path})")
            ok = False
            continue
        digest = sha256_file(encoder)
        entry = next(f for f in json.loads(manifest_path.read_text())["files"] if f["name"] == "encoder.int8.onnx")
        agrees = entry["sha256"] == digest and entry["size"] == encoder.stat().st_size
        ok &= agrees
        hashes[variant.key] = digest
        print(f"{variant.key:8} {encoder.stat().st_size:>12}  {digest}{'' if agrees else '  (manifest disagrees)'}")
    same = len(set(hashes.values())) == 1 and len(hashes) == len(VARIANTS)
    print("encoder.int8.onnx is byte-identical across the three variants" if same and ok else "the encoders differ")
    return ok and same


def validate(model, out_dir: Path, wav_dir: Path, gguf: Path | None, transcribe_cli: Path | None) -> None:
    import soundfile as sf
    from onnx_asr.models.gigaam import GigaamV2Rnnt
    from onnx_asr.onnx import OnnxSessionOptions
    from onnx_asr.preprocessors.preprocessor import OnnxPreprocessor

    opts = OnnxSessionOptions()
    asr = GigaamV2Rnnt(
        {
            "encoder": out_dir / "encoder.int8.onnx",
            "decoder": out_dir / "decoder.onnx",
            "joint": out_dir / "joint.onnx",
            "vocab": out_dir / "vocab.txt",
            "config": out_dir / "config.json",
        },
        lambda name: OnnxPreprocessor(name, opts),
        opts,
    )
    asr.clamp_encoder_out_lens = True

    wavs = sorted(wav_dir.glob("*.wav"))
    if not wavs:
        raise ValueError(f"No .wav files found in {wav_dir}")

    mismatches = 0
    for w in wavs:
        pt_text = model.transcribe(str(w))["e2e"].text
        audio, _ = sf.read(w, dtype="float32")
        feats, flens = asr._preprocessor(
            audio[None].astype(np.float32), np.array([audio.shape[0]], dtype=np.int64)
        )
        enc, enc_lens = asr._encode(feats, flens)
        onnx_text = ""
        for ids, ts, lp, ets in asr._decoding(enc, enc_lens):
            onnx_text = asr._decode_tokens(list(ids), ts, lp, ets).text

        gguf_text = None
        if transcribe_cli is not None and gguf is not None:
            proc = subprocess.run(
                [str(transcribe_cli), "-m", str(gguf), str(w)],
                capture_output=True,
                text=True,
                check=True,
            )
            for line in proc.stdout.splitlines():
                if line.startswith("text: "):
                    gguf_text = line[len("text: ") :]
                    break

        ok = onnx_text == pt_text and (gguf_text is None or onnx_text == gguf_text)
        if not ok:
            mismatches += 1
        print(f"[{w.name}] match={ok}")
        print(f"  PyTorch: {pt_text}")
        print(f"  ONNX:    {onnx_text}")
        if gguf_text is not None:
            print(f"  GGUF:    {gguf_text}")

    if mismatches:
        raise SystemExit(f"Validation failed with {mismatches} mismatches")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument(
        "--variant",
        choices=list(VARIANTS),
        default="dev",
        help="Which model to build: v4 (stock), dev (GigaAM-Dev), dev10k (GigaAM-Dev 10K); default dev",
    )
    parser.add_argument(
        "--out-dir",
        type=Path,
        default=None,
        help="Output directory for ONNX artifacts (default ~/hex-models/gigaam-onnx/<variant>)",
    )
    parser.add_argument(
        "--manifest-out",
        type=Path,
        default=None,
        help="Where to write the APK's copy of the manifest (default: android/app/src/main/assets/models/"
             "<model>-manifest.json when inside Hex's checkout, else nowhere; the output directory always gets one)",
    )
    parser.add_argument(
        "--validate",
        type=Path,
        default=None,
        help="Directory of 16 kHz mono WAV files to validate against PyTorch",
    )
    parser.add_argument(
        "--transcribe-cli",
        type=Path,
        default=None,
        help="Optional path to transcribe-cli (handy-computer/transcribe.cpp) to also compare against the GGUF: "
             "the fine-tune's for dev and dev10k, the stock Q8_0 for v4",
    )
    parser.add_argument(
        "--verify-shared-encoder",
        action="store_true",
        help="Check that encoder.int8.onnx is byte-identical across the three variants under --root, and exit",
    )
    parser.add_argument(
        "--root",
        type=Path,
        default=Path.home() / "hex-models" / "gigaam-onnx",
        help="The three variants' parent directory for --verify-shared-encoder (default ~/hex-models/gigaam-onnx)",
    )
    args = parser.parse_args()

    if args.verify_shared_encoder:
        raise SystemExit(0 if verify_shared_encoder(args.root) else 1)

    variant = VARIANTS[args.variant]
    out_dir = args.out_dir or (Path.home() / "hex-models" / "gigaam-onnx" / variant.key)

    model = load_stock_model()
    gguf: Path | None = None
    if variant.gguf is not None:
        gguf = download(DEV_REPO, variant.gguf, DEV_REV, variant.gguf_sha256)
        base_gguf = download(BASE_REPO, BASE_FILE, BASE_REV, BASE_SHA256)
        tensors = verify_and_diff_gguf(gguf, base_gguf)
        substitute_fine_tuned(model, tensors)
        print(f"Verified {variant.gguf} sha256 and confirmed exactly {len(TENSOR_MAP)} modified tensors.")
    else:
        print(f"Stock {CHECKPOINT}: no fine-tuned tensors to substitute.")
        if args.transcribe_cli is not None and args.validate is not None:
            gguf = download(BASE_REPO, BASE_FILE, BASE_REV, BASE_SHA256)

    export_onnx(model, out_dir)
    manifest = build_manifest(variant, out_dir)
    write_json(out_dir / "manifest.json", manifest)
    manifest_out = args.manifest_out or default_manifest_out(variant)
    if manifest_out is not None:
        write_json(manifest_out, manifest)
        print(f"Manifest written to {manifest_out}")
    print(json.dumps(manifest, indent=2))

    if args.validate is not None:
        validate(model, out_dir, args.validate, gguf, args.transcribe_cli)


if __name__ == "__main__":
    main()
