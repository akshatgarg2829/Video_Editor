#!/bin/bash
# Turns the fine-tuned model (a Hugging Face folder) into one file whisper.cpp (and so the
# Clipforge server) can use:   ./convert_to_ggml.sh out/merged   →   ggml-clipforge.bin
# Needs git and Python with torch + transformers (see requirements.txt).
set -e
MODEL_DIR="${1:-out/merged}"
OUT="${2:-ggml-clipforge.bin}"
WORK="${WORK:-.convert}"
mkdir -p "$WORK"
[ -d "$WORK/whisper.cpp" ] || git clone --depth 1 https://github.com/ggml-org/whisper.cpp "$WORK/whisper.cpp"
# The converter reads the mel filters and tokenizer files from OpenAI's original repository.
[ -d "$WORK/whisper" ] || git clone --depth 1 https://github.com/openai/whisper "$WORK/whisper"
python "$WORK/whisper.cpp/models/convert-h5-to-ggml.py" "$MODEL_DIR" "$WORK/whisper" "$WORK"
mv "$WORK/ggml-model.bin" "$OUT"
echo "Done: $OUT"
echo "Use it on the server: WHISPER_MODEL=$(pwd)/$OUT (then restart the server)."
