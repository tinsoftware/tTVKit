#!/usr/bin/env python3
"""release.py <phiên bản> <apk> <thư mục ra>: APK đặt tên chuẩn, gói cài cho Windows và tệp thông tin cập nhật."""
import hashlib, json, shutil, sys, zipfile
from pathlib import Path

ver, apk, out = sys.argv[1], Path(sys.argv[2]), Path(sys.argv[3])
root = Path(__file__).resolve().parent.parent
out.mkdir(parents=True, exist_ok=True)
name = f"tDesKit-TV-{ver}.apk"
shutil.copy(apk, out / name)
data = apk.read_bytes()
code = 0
for p in ver.split("."):
    code = code * 100 + int(p)   # khớp versionCode trong app/build.gradle.kts
url = f"https://github.com/tinsoftware/tTVKit/releases/download/v{ver}/{name}"
info = {"app": "tDesKit-TV", "version": ver, "code": code,
        "assets": [{"name": name, "url": url, "size": len(data), "sha256": hashlib.sha256(data).hexdigest()}]}
(out / "tDesKit-TV-update.json").write_text(json.dumps(info, indent=1) + "\n", encoding="utf-8")
with zipfile.ZipFile(out / f"tDesKit-TV-{ver}-cai-dat.zip", "w", zipfile.ZIP_DEFLATED) as z:
    z.write(apk, name)
    # cmd của Windows cần xuống dòng CRLF
    z.writestr("cai-dat.bat", (root / "scripts/cai-dat.bat").read_text(encoding="utf-8").replace("\n", "\r\n"))
    z.write(root / "README.md", "README.md")
