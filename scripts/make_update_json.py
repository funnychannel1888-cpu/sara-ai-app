#!/usr/bin/env python3
"""update.json banata hai (SARA AI OTA manifest). CI isi ko chalata hai.
Test ke liye --tamper sha|package|size|code se jaan-boojh kar kharab manifest bhi ban sakta hai."""
import argparse, hashlib, json, os, sys, datetime

ap = argparse.ArgumentParser()
ap.add_argument("--apk", required=True)
ap.add_argument("--repo", required=True, help="owner/repo jahan release hai")
ap.add_argument("--tag", required=True)
ap.add_argument("--version-name", required=True)
ap.add_argument("--version-code", type=int, required=True)
ap.add_argument("--app-id", default="com.sara.assistant")
ap.add_argument("--notes-file", default="")
ap.add_argument("--mandatory", default="false")
ap.add_argument("--min-supported-code", type=int, default=0)
ap.add_argument("--signer", default="")
ap.add_argument("--out", default="update.json")
ap.add_argument("--tamper", default="")
a = ap.parse_args()

if a.version_code <= 0:
    sys.exit("versionCode galat")
h = hashlib.sha256()
with open(a.apk, "rb") as f:
    for chunk in iter(lambda: f.read(1 << 20), b""):
        h.update(chunk)
size = os.path.getsize(a.apk)
notes = ""
if a.notes_file and os.path.exists(a.notes_file):
    notes = open(a.notes_file, encoding="utf-8").read().strip()[:4000]
name = os.path.basename(a.apk)
doc = {
    "applicationId": a.app_id,
    "versionCode": a.version_code,
    "versionName": a.version_name,
    "apkUrl": f"https://github.com/{a.repo}/releases/download/{a.tag}/{name}",
    "apkSize": size,
    "sha256": h.hexdigest(),
    "releaseNotes": notes,
    "mandatory": a.mandatory.lower() == "true",
    "minSupportedVersionCode": a.min_supported_code,
    "publishedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d %H:%M UTC"),
    "signerSha256": a.signer.lower().replace(":", ""),
}
if a.tamper == "sha":
    doc["sha256"] = "0" * 64
elif a.tamper == "package":
    doc["applicationId"] = "com.evil.app"
elif a.tamper == "size":
    doc["apkSize"] = size + 1
elif a.tamper == "code":
    doc["versionCode"] = 1
with open(a.out, "w", encoding="utf-8") as f:
    json.dump(doc, f, indent=2, ensure_ascii=False)
print(json.dumps(doc, indent=2, ensure_ascii=False))
