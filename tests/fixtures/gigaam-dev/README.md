# GigaAM-Dev decode fixtures

Five short Russian clips with developer terminology, 16 kHz mono s16le, synthesized with macOS's Milena voice
(`say -v Milena -o testN.wav --data-format=LEI16@16000 "…"`). What GigaAM-Dev writes for them — the same text from
the Q8_0 GGUF (transcribe.cpp), from the PyTorch model with the fine-tuned tensors, and from Hex's ONNX export
(tools/gigaam-dev-onnx/convert.py --validate); OnnxAsrModelsTest checks the last on the JVM when
~/hex-models/gigaam-dev-onnx is on the machine.

| Clip | Text |
|---|---|
| test1.wav | Запусти докер-контейнер и собери проект через Gre. |
| test2.wav | Открой пул реквест в гитхабе и проверь сию пайплей. |
| test3.wav | Модель VLM работает на VLLM. |
| test4.wav | Claude Code пишет код на Kotlin, а GitHub Actions запускает тесты. |
| test5.wav | Нужно дообучить трансформер на GPU и закоммитить изменения в репозиторий. |
