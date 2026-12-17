"""
Downloads your caption training data from the Clipforge server.

Every caption line you corrected in "Edit by hand", and every line of videos where you tapped
"These captions are correct", comes as a short WAV clip with its right text. Only accounts listed
in the server's TRAINING_COLLECT_EMAILS collect it.

    python download_data.py --server http://localhost:8080 --email you@example.com --out data

You're asked for your password (it isn't stored). Result: data/audio/*.wav + data/metadata.jsonl
"""
import argparse
import getpass
import io
import json
import sys
import zipfile

import requests


def main() -> None:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--server", default="http://localhost:8080")
    p.add_argument("--email", required=True)
    p.add_argument("--out", default="data")
    args = p.parse_args()

    password = getpass.getpass(f"Clipforge password for {args.email}: ")
    login = requests.post(f"{args.server}/api/v1/auth/login", json={"email": args.email, "password": password}, timeout=30)
    if login.status_code != 200:
        sys.exit(f"Login failed ({login.status_code}): {login.text[:200]}")
    headers = {"Authorization": "Bearer " + login.json()["accessToken"]}

    stats = requests.get(f"{args.server}/api/v1/training/captions", headers=headers, timeout=30).json()
    if not stats.get("enabled"):
        sys.exit("This account doesn't collect training data. Add its email to TRAINING_COLLECT_EMAILS on the server.")
    print(f"{stats['samples']} lines ({stats['corrected']} corrected, {stats['confirmed']} confirmed), "
          f"{stats['seconds'] / 60:.1f} min of speech")
    if stats["samples"] == 0:
        sys.exit("Nothing to download yet: correct or confirm some captions in the app first.")

    print("Downloading (the server cuts each clip out of your videos)...")
    export = requests.get(f"{args.server}/api/v1/training/captions/export", headers=headers, timeout=3600)
    export.raise_for_status()
    zipfile.ZipFile(io.BytesIO(export.content)).extractall(args.out)
    lines = [json.loads(l) for l in open(f"{args.out}/metadata.jsonl", encoding="utf-8") if l.strip()]
    print(f"Saved {len(lines)} clips in {args.out}/")


if __name__ == "__main__":
    main()
