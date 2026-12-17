# Training better Hinglish captions

Clipforge writes captions with **Whisper**, a speech-to-text model. Out of the box it's good at
plain English or plain Hindi, but weaker at the way many creators really talk: Hindi and English
mixed in one sentence. This kit **fine-tunes Whisper on your own voice and your own corrections**,
so it learns your words, names and game terms. Only your account's data is used.

## How it works

```
You fix captions in the app ──► the server keeps (your voice clip, the right text)
          │
          ▼
download_data.py ──► data/  (audio/*.wav + metadata.jsonl)
          │
          ▼
train.py  ──► out/merged   (Whisper + what it learned)       ← needs a GPU (or free Google Colab)
          │
          ▼
convert_to_ggml.sh ──► ggml-clipforge.bin ──► WHISPER_MODEL on the server
```

## 1. Turn on collection for your account (server)

Add your email to the server's settings and restart it:

```
TRAINING_COLLECT_EMAILS=you@example.com
```

Nobody else's speech is ever kept. You can delete everything collected with
`DELETE /api/v1/training/captions`.

## 2. Collect examples in the app

Two ways, both in **Editor → Edit by hand → Captions**:

- **Correct a line** and tap **Render this version**: the corrected line is kept automatically.
- **These captions are correct**: keeps every line of that version. **Fix every wrong line first**:
  a line confirmed with a mistake teaches Whisper the mistake.

How much you need:

| Examples (caption lines) | About | What to expect |
|---|---|---|
| 100–200 | 10–15 min of speech | Learns your name, channel words and common game terms |
| 500+ | 45+ min | Clearly better on your mixed Hindi-English |
| 2,000+ | 3+ hours | The best this method gives |

Write each line **the way you want captions to look**: Hindi words in Roman letters
("kya scene hai"), or in Devanagari, but stick to one style.

**Profile → Export, captions & storage** shows how many lines you've given so far.

## 3. Download your data (on your PC)

```bash
pip install -r requirements.txt
python download_data.py --server http://localhost:8080 --email you@example.com --out data
```

## 4. Train

You need an NVIDIA GPU with 8 GB+ memory, or **Google Colab** (free T4 GPU):

1. On https://colab.research.google.com make a new notebook, then **Runtime → Change runtime type → T4 GPU**.
2. Upload this folder and your `data` folder (zip them, upload, then `!unzip`).
3. Run:
   ```
   !pip install -r requirements.txt
   !python train.py --data data --base openai/whisper-small --language hi --out out
   ```

`--language hi` suits Hindi and mixed Hindi-English; use `en` if you mostly speak English.
Training 500 examples on a T4 takes about 15–30 minutes. It prints the **word error rate**
(WER) before and after, on 10% of your examples it didn't learn from: lower is better
(0.20 means 1 word in 5 is wrong). If "after" isn't lower, collect more examples.

## 5. Use the new model

```bash
./convert_to_ggml.sh out/merged ggml-clipforge.bin
```

(On Windows, run it in Git Bash, or in Colab and download the file.) Then point the server at it
and restart:

```
WHISPER_MODEL=C:\whisper\ggml-clipforge.bin
```

Check it with the golden caption test (`server/.../engine/GoldenCaptionsTest.kt`) and a real
video. Keep the old model file, so you can switch back.

## Files

| File | Does |
|---|---|
| `download_data.py` | Logs in and downloads your examples as `data/audio/*.wav` + `data/metadata.jsonl` |
| `train.py` | Fine-tunes Whisper with LoRA (small extra weights; works on a free GPU), measures WER before/after, saves `out/merged` and `out/result.json` |
| `convert_to_ggml.sh` | Turns `out/merged` into the single file whisper.cpp and the server use |
| `requirements.txt` | Python packages |
