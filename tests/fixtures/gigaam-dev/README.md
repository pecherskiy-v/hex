# GigaAM decode fixtures

Five short Russian clips with developer terminology, 16 kHz mono s16le, synthesized with macOS's Milena voice
(`say -v Milena -o testN.wav --data-format=LEI16@16000 "…"`). They are what `tools/gigaam-dev-onnx/convert.py
--validate` runs each GigaAM v4 variant through — the PyTorch model with the variant's weights, the int8 ONNX export
through onnx-asr, and the Q8_0 GGUF through transcribe-cli — and what `OnnxAsrModelsTest` decodes on the JVM against
`~/hex-models/gigaam-onnx/{v4,dev,dev10k}` when they are on the machine. The texts are what the int8 ONNX wrote.

| Clip | GigaAM v4 (stock) | GigaAM-Dev | GigaAM-Dev 10K |
|---|---|---|---|
| test1.wav | Запусти докер-контейнер и собери проект через. | Запусти докер-контейнер и собери проект через Gre. | Запусти докер-контейнер и собери проект через Gridle. |
| test2.wav | Открой пул реквест в гитхабе и проверь сию пайплей. | same | same |
| test3.wav | Модель ВиЭЛМ работает на ВЛМ, а токенизатор Сент. | Модель VLM работает на VLLM. | Модель ВЛМ работает на vLLM. † |
| test4.wav | Claude Code пишет код на Kotlin, а GitHub Actions запускает тесты. | same | same |
| test5.wav | Нужно дообучить трансформер на GPU и закоммитить изменения в репозиторий. | same | same |

PyTorch and the GGUF wrote the same as the ONNX for v4 and GigaAM-Dev (5/5 each). † For GigaAM-Dev 10K, PyTorch and
the Q8_0 GGUF write `Модель ВЛМ работает на vLLM-окенизатор Сент-Спис.` on test3 — words hallucinated over the
clip's spelled-out letters, where every int8 encoder recipe tried stops at `vLLM.` (the reference sentence). The
phone's text is the int8 one, which is what the JVM test expects; the clip was said as "Модель VLM работает на VLLM."
