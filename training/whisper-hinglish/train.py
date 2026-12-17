"""
Fine-tunes Whisper on your caption fixes so it writes captions the way you speak
(for example mixed Hindi-English).

    python train.py --data data --base openai/whisper-small --language hi --out out

What it does:
  1. Reads data/metadata.jsonl + data/audio/*.wav and keeps 10% aside to measure with.
  2. Measures the base model's word error rate (WER) on that 10%.
  3. Trains LoRA adapters (small extra weights; the original model is frozen), which fits on a
     free Colab T4 or any 8 GB+ NVIDIA GPU. On a CPU it works too, only slowly (for tests).
  4. Measures the WER again, merges the adapters into the model, and saves it to out/merged
     (a normal Hugging Face Whisper model, ready for convert_to_ggml.sh).

Lower WER is better: 0.20 means 1 word in 5 is wrong.
"""
import argparse
import json
import random
from dataclasses import dataclass

import soundfile
import torch
from datasets import Dataset
from jiwer import wer
from peft import LoraConfig, get_peft_model
from transformers import (Seq2SeqTrainer, Seq2SeqTrainingArguments, WhisperForConditionalGeneration,
                          WhisperProcessor)


def load(data_dir: str, seed: int):
    rows = [json.loads(l) for l in open(f"{data_dir}/metadata.jsonl", encoding="utf-8") if l.strip()]
    rows = [r for r in rows if r.get("text", "").strip()]
    for r in rows:
        r["audio"] = f"{data_dir}/{r['file_name']}"
    random.Random(seed).shuffle(rows)
    n_eval = max(1, len(rows) // 10)
    cols = lambda rs: {"audio": [r["audio"] for r in rs], "text": [r["text"] for r in rs]}
    return Dataset.from_dict(cols(rows[n_eval:] or rows)), Dataset.from_dict(cols(rows[:n_eval]))


def read_wav(path: str):
    """The clip's samples. The server exports 16 kHz mono WAV, which is what Whisper expects."""
    samples, rate = soundfile.read(path, dtype="float32")
    if samples.ndim > 1:
        samples = samples.mean(axis=1)
    if rate != 16000:
        raise ValueError(f"{path} is {rate} Hz; expected 16000 (export it again from the server)")
    return samples


@dataclass
class Collator:
    processor: WhisperProcessor

    def __call__(self, features):
        inputs = self.processor.feature_extractor.pad([{"input_features": f["input_features"]} for f in features], return_tensors="pt")
        labels = self.processor.tokenizer.pad([{"input_ids": f["labels"]} for f in features], return_tensors="pt")
        ids = labels["input_ids"].masked_fill(labels["attention_mask"].ne(1), -100)
        # The model adds the start-of-transcript token itself.
        if (ids[:, 0] == self.processor.tokenizer.convert_tokens_to_ids("<|startoftranscript|>")).all():
            ids = ids[:, 1:]
        inputs["labels"] = ids
        return inputs


def transcribe(model, processor, dataset, language: str, device: str):
    model.eval()
    out = []
    for row in dataset:
        feats = processor.feature_extractor(read_wav(row["audio"]), sampling_rate=16000, return_tensors="pt").input_features.to(device, model.dtype)
        with torch.no_grad():
            ids = model.generate(feats, language=language, task="transcribe", max_new_tokens=200)
        out.append(processor.tokenizer.batch_decode(ids, skip_special_tokens=True)[0].strip())
    return out


def score(model, processor, dataset, language, device):
    heard = transcribe(model, processor, dataset, language, device)
    norm = lambda s: " ".join(s.lower().replace(",", " ").replace(".", " ").replace("?", " ").replace("!", " ").split())
    return wer([norm(t) for t in dataset["text"]], [norm(h) or "-" for h in heard]), heard


def main() -> None:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--data", default="data")
    p.add_argument("--base", default="openai/whisper-small", help="openai/whisper-base, -small (recommended), -medium")
    p.add_argument("--language", default="hi", help="the language token Whisper starts with: hi for Hindi/Hinglish, en for English")
    p.add_argument("--out", default="out")
    p.add_argument("--epochs", type=float, default=5)
    p.add_argument("--batch", type=int, default=8)
    p.add_argument("--lr", type=float, default=1e-3)
    p.add_argument("--lora-rank", type=int, default=32)
    p.add_argument("--max-steps", type=int, default=-1, help="stop after this many steps (for quick tests)")
    p.add_argument("--seed", type=int, default=42)
    args = p.parse_args()

    device = "cuda" if torch.cuda.is_available() else "cpu"
    print(f"Training on {device}" + ("" if device == "cuda" else " (slow: use a GPU or Google Colab for real training)"))
    processor = WhisperProcessor.from_pretrained(args.base, language=args.language, task="transcribe")
    # Every label must start like Whisper's own output: <|startoftranscript|><|hi|><|transcribe|>…
    # (some versions don't apply language/task from from_pretrained, so set them explicitly).
    processor.tokenizer.set_prefix_tokens(language=args.language, task="transcribe")
    model = WhisperForConditionalGeneration.from_pretrained(args.base).to(device)
    model.generation_config.language = args.language
    model.generation_config.task = "transcribe"
    model.generation_config.forced_decoder_ids = None
    model.config.forced_decoder_ids = None

    train, test = load(args.data, args.seed)
    print(f"{len(train)} clips to learn from, {len(test)} kept aside to measure with")
    if len(train) < 100:
        print(f"Warning: only {len(train)} clips. The model will mostly memorise them; aim for 100+ "
              "(and 500+ for mixed Hindi-English) before using the result.")
    before, _ = score(model, processor, test, args.language, device)
    print(f"Word error rate before: {before:.3f}")

    def prepare(row):
        row["input_features"] = processor.feature_extractor(read_wav(row["audio"]), sampling_rate=16000).input_features[0]
        row["labels"] = processor.tokenizer(row["text"]).input_ids
        return row

    train_ready = train.map(prepare, remove_columns=train.column_names)
    first = processor.tokenizer.convert_ids_to_tokens(train_ready[0]["labels"][:4])
    assert first[1] == f"<|{args.language}|>" and first[2] == "<|transcribe|>", f"labels start wrong: {first}"

    lora = LoraConfig(r=args.lora_rank, lora_alpha=args.lora_rank * 2, target_modules=["q_proj", "v_proj"], lora_dropout=0.05, bias="none")
    model = get_peft_model(model, lora)
    model.print_trainable_parameters()

    training_args = Seq2SeqTrainingArguments(
        output_dir=f"{args.out}/checkpoints",
        per_device_train_batch_size=args.batch,
        gradient_accumulation_steps=max(1, 16 // args.batch),
        learning_rate=args.lr,
        warmup_ratio=0.1,
        num_train_epochs=args.epochs,
        max_steps=args.max_steps,
        fp16=device == "cuda",
        logging_steps=5,
        save_strategy="no",
        report_to=[],
        remove_unused_columns=False,
        label_names=["labels"],
        seed=args.seed,
    )
    trainer = Seq2SeqTrainer(model=model, args=training_args, train_dataset=train_ready, data_collator=Collator(processor))
    trainer.train()

    merged = model.merge_and_unload()
    after, heard = score(merged, processor, test, args.language, device)
    print(f"Word error rate after:  {after:.3f}  (before: {before:.3f})")
    for said, got in list(zip(test["text"], heard))[:5]:
        print(f"  said:  {said}\n  heard: {got}")

    merged.save_pretrained(f"{args.out}/merged")
    processor.save_pretrained(f"{args.out}/merged")
    json.dump({"base": args.base, "language": args.language, "wer_before": before, "wer_after": after,
               "train_clips": len(train), "test_clips": len(test)}, open(f"{args.out}/result.json", "w"), indent=2)
    print(f"Saved the fine-tuned model in {args.out}/merged. Next: ./convert_to_ggml.sh {args.out}/merged")
    if after > before:
        print("Note: it got worse on the kept-aside clips. Collect more examples, or lower --lr / --epochs.")


if __name__ == "__main__":
    main()
