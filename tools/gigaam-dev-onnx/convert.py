#!/usr/bin/env python3
"""Convert GigaAM-Dev-Q8_0.gguf (fine-tuned GigaAM v4 E2E RNN-T) to ONNX for Hex Android."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import subprocess
import tempfile
import warnings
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

BASE_REPO = "handy-computer/gigaam-v4-e2e-rnnt-gguf"
BASE_REV = "442d9ac7b0e71f6db48ad8021600a51bf48509c8"
BASE_FILE = "gigaam-v4-e2e-rnnt-Q8_0.gguf"

MANIFEST_URL_PREFIX = "https://huggingface.co/pecherskiy-v/gigaam-dev-onnx/resolve/main"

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


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def verify_and_diff_gguf(dev_path: Path, base_path: Path) -> dict[str, object]:
    actual = sha256_file(dev_path)
    if actual != DEV_SHA256:
        raise ValueError(f"GigaAM-Dev GGUF sha256 mismatch: {actual} != {DEV_SHA256}")

    dev_reader = GGUFReader(str(dev_path))
    base_reader = GGUFReader(str(base_path))
    dev_tensors = {t.name: t for t in dev_reader.tensors}
    base_tensors = {t.name: t for t in base_reader.tensors}

    if set(dev_tensors) != set(base_tensors):
        raise ValueError("Tensor name sets differ between Dev and Base GGUF")

    changed = sorted(
        name
        for name in dev_tensors
        if bytes(dev_tensors[name].data) != bytes(base_tensors[name].data)
    )
    expected = sorted(TENSOR_MAP)
    if changed != expected:
        raise ValueError(f"Expected exactly {expected} to differ, got {changed}")
    return dev_tensors


def dequantize_tensor(tensor, target_shape: tuple[int, ...]) -> np.ndarray:
    arr = quants.dequantize(tensor.data, tensor.tensor_type)
    # ggml memory layout ne=[in, out] already matches PyTorch [out, in] row-major order.
    return np.array(arr, dtype=np.float32, copy=True).reshape(target_shape)


def build_dev_model(dev_tensors: dict[str, object]):
    model = gigaam.load_model("v4_rnnt", device="cpu", fp16_encoder=False)
    model.eval()
    sd = model.state_dict()

    for gguf_name, pt_key in TENSOR_MAP.items():
        target = sd[pt_key]
        arr = dequantize_tensor(dev_tensors[gguf_name], tuple(target.shape))
        sd[pt_key] = torch.from_numpy(arr).to(dtype=target.dtype)

    # Zero bias_hh_l0 because GGUF stores the fused LSTM bias in pred.lstm.0.bias.
    bias_hh_key = "heads.e2e.decoder.lstm.bias_hh_l0"
    sd[bias_hh_key] = torch.zeros_like(sd[bias_hh_key])

    model.load_state_dict(sd, strict=True)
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

    # 2. Decoder (fp32 — holds fine-tuned weights, ~4.6 MB)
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

    # 3. Joint (fp32 — holds fine-tuned weights, ~2.7 MB)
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


def write_manifest(out_dir: Path, manifest_path: Path | None) -> dict:
    file_names = [
        "encoder.int8.onnx",
        "decoder.onnx",
        "joint.onnx",
        "vocab.txt",
        "config.json",
    ]
    files = []
    for name in file_names:
        p = out_dir / name
        files.append(
            {
                "name": name,
                "size": p.stat().st_size,
                "sha256": sha256_file(p),
                "url": f"{MANIFEST_URL_PREFIX}/{name}",
            }
        )
    manifest = {
        "model": "gigaam-dev",
        "version": "v4-e2e-rnnt-int8",
        "files": files,
    }
    if manifest_path is not None:
        manifest_path.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    return manifest


def validate(model, out_dir: Path, wav_dir: Path, dev_gguf: Path, transcribe_cli: Path | None) -> None:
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
        if transcribe_cli is not None:
            proc = subprocess.run(
                [str(transcribe_cli), "-m", str(dev_gguf), str(w)],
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
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--out-dir",
        type=Path,
        default=Path.home() / "hex-models" / "gigaam-dev-onnx",
        help="Output directory for ONNX artifacts",
    )
    parser.add_argument(
        "--manifest-out",
        type=Path,
        default=None,
        help="Optional path to write gigaam-dev-manifest.json",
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
        help="Optional path to transcribe-cli binary to also compare against GGUF",
    )
    args = parser.parse_args()

    dev_gguf = Path(hf_hub_download(DEV_REPO, DEV_FILE, revision=DEV_REV))
    base_gguf = Path(hf_hub_download(BASE_REPO, BASE_FILE, revision=BASE_REV))

    dev_tensors = verify_and_diff_gguf(dev_gguf, base_gguf)
    print(f"Verified GGUF sha256 and confirmed exactly {len(TENSOR_MAP)} modified tensors.")

    model = build_dev_model(dev_tensors)
    export_onnx(model, args.out_dir)
    manifest = write_manifest(args.out_dir, args.manifest_out)
    print(json.dumps(manifest, indent=2))

    if args.validate is not None:
        validate(model, args.out_dir, args.validate, dev_gguf, args.transcribe_cli)


if __name__ == "__main__":
    main()
