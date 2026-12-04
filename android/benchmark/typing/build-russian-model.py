#!/usr/bin/env python3
"""Builds Russian's typing model (ru.hextm, HXTM v3) from the Leipzig Corpora Collection's
Russian 1M-sentence downloads (CC BY 4.0), with build-typing-model.py's shared writer.

    python3 build-russian-model.py WORKDIR OUTPUT.hextm

WORKDIR holds the archives ru-inputs.tsv pins (fetched when missing, checked by size and
SHA-256). Every sentence is lowercased, split into words of Cyrillic letters (ё kept; its plain
spelling е is its base, so typing е finds ё words), and counted with the pairs of words that
stand next to each other in it. Deterministic for the same inputs.
"""
import collections, hashlib, importlib, re, sys, tarfile, urllib.request
from pathlib import Path

builder = importlib.import_module("build-typing-model")
LETTERS = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя"
builder.LETTERS["ru"] = LETTERS
builder.MAX_WORDS["ru"] = 100_000
# A few million words, not the books' hundreds of billions: a pair seen a handful of times tells.
builder.MIN_PAIR = 3
INPUTS = Path(__file__).resolve().with_name("ru-inputs.tsv")
BASE = "https://downloads.wortschatz-leipzig.de/corpora/"
WORD = re.compile(r"[а-яё]+")
MIN_WORD = 3  # seen fewer times: a typo or a name, not a word to suggest


def inputs(work):
    for line in INPUTS.read_text().splitlines():
        if not line or line.startswith("#"):
            continue
        name, size, digest = line.split("\t")
        path = Path(work) / name
        if not path.exists():
            urllib.request.urlretrieve(BASE + name, path)
        h = hashlib.sha256(path.read_bytes()).hexdigest()
        if path.stat().st_size != int(size) or h != digest:
            raise ValueError(f"{path}: {path.stat().st_size} bytes, SHA-256 {h}; ru-inputs.tsv says {size}, {digest}")
        yield path


def sentences(path):
    with tarfile.open(path) as tar:
        for member in tar:
            if member.name.endswith("-sentences.txt"):
                for raw in tar.extractfile(member):
                    yield raw.decode("utf-8", "replace").split("\t", 1)[-1]


def main(work, out):
    uni, pairs = collections.Counter(), collections.Counter()
    for path in inputs(work):
        for text in sentences(path):
            # Runs of Cyrillic letters only: digits, Latin letters and marks split words.
            words = WORD.findall(text.lower())
            uni.update(words)
            pairs.update(zip(words, words[1:]))
    vocab = dict(sorted(((w, c) for w, c in uni.items() if c >= MIN_WORD and 1 <= len(w) <= 32),
                        key=lambda wc: (-wc[1], wc[0]))[: builder.MAX_WORDS["ru"]])
    total = sum(uni.values())
    floor = sorted(vocab.values(), reverse=True)[300]
    extra = Path(__file__).resolve().with_name("ru-extra-words.tsv")
    for line in extra.read_text().splitlines():
        w = line.strip()
        if w and not w.startswith("#") and WORD.fullmatch(w):
            vocab[w] = max(vocab.get(w, 0), floor)
    kept = {f"{a} {b}".encode("utf-8"): c for (a, b), c in pairs.items() if a in vocab and b in vocab}
    builder.write_model("ru", vocab, total, kept, out)
    print(f"ru: {len(vocab)} words, {len(kept)} pairs before the cut, {total} running words")


if __name__ == "__main__":
    main(*sys.argv[1:3])
