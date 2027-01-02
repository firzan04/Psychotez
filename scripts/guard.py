#!/usr/bin/env python3
"""Stops private content and secrets before they become public.

    guard.py            checks every file that git tracks
    guard.py --apk X    checks what is inside an APK
"""
import re
import subprocess
import sys
import zipfile

LIMIT = 1_000_000
DEBUG_KEY = "signing/debug.keystore"
APK_ASSETS = {"assets/asset_packs.json", "assets/catalogue.json", "assets/corrections.json", "assets/demo.json",
              "assets/practice/packs.json", "assets/practice/forms.json", "assets/practice/listening.json", "assets/practice/code.json",
              "assets/practice/inbox.json",
              "assets/licences/Apache-2.0.txt", "assets/licences/GPL-3.0.txt", "assets/licences/OFL-1.1.txt",
              "assets/tessdata/eng.traineddata", "assets/tessdata/ind.traineddata",
              "assets/PublicSuffixDatabase.list",  # the second one belongs to OkHttp
              "assets/dexopt/baseline.prof", "assets/dexopt/baseline.profm"}
APK_LIBRARIES = ["libassessforge_core.so", "libassessforge_ai.so", "libllama.so", "libggml.so", "libggml-base.so",
                 "libsherpa-onnx-c-api.so", "libonnxruntime.so", "libc++_shared.so", "libassessforge_pdf.so", "libpdfium.so",
                 "libtesseract.so", "libleptonica.so", "libjpeg.so", "libpngx.so"]
SECRETS = {
    "private key": re.compile(rb"-----BEGIN [A-Z ]*PRIVATE KEY-----"),
    "Anthropic key": re.compile(rb"sk-ant-[A-Za-z0-9_-]{16,}"),
    "Google key": re.compile(rb"AIza[A-Za-z0-9_-]{35}"),
    "GitHub token": re.compile(rb"gh[pousr]_[A-Za-z0-9]{30,}"),
    "password in the build": re.compile(rb"(?i)(storePassword|keyPassword|KEYSTORE_PASSWORD|KEY_PASSWORD)\s*[=:]\s*[\"'][^\"'$]+[\"']"),
}


def content_problem(head: bytes):
    if head.startswith(b"%PDF"):
        return "a PDF"
    if head.startswith(b"SQLite format 3"):
        return "a database"
    return None


def check_repository():
    problems = []
    names = subprocess.run(["git", "ls-files", "-z"], capture_output=True, check=True).stdout.decode().split("\0")
    for name in filter(None, names):
        with open(name, "rb") as file:
            data = file.read()
        if problem := content_problem(data):
            problems.append(f"{name} is {problem}")
        if len(data) > LIMIT:
            problems.append(f"{name} has {len(data)} bytes, more than {LIMIT}")
        if name != DEBUG_KEY and (name.endswith((".jks", ".keystore", ".p12")) or data.startswith(b"\xfe\xed\xfe\xed")):
            problems.append(f"{name} is a signing key")
        problems += [f"{name} contains a {what}" for what, pattern in SECRETS.items() if pattern.search(data)]
    return problems


def check_apk(path):
    problems = []
    with zipfile.ZipFile(path) as apk:
        names = apk.namelist()
        problems += [f"unexpected file {name}" for name in names if name.startswith("assets/") and name not in APK_ASSETS]
        for name in names:
            with apk.open(name) as entry:
                if problem := content_problem(entry.read(16)):
                    problems.append(f"{name} is {problem}")
        for abi in sorted({name.split("/")[1] for name in names if name.startswith("lib/")}):
            libraries = {name.split("/")[2] for name in names if name.startswith(f"lib/{abi}/")}
            print(abi, *sorted(libraries), sep="\n  ")
            # The x86_64 build for emulators has llama.cpp inside libassessforge_ai.so.
            wanted = [lib for lib in APK_LIBRARIES if abi == "arm64-v8a" or not lib.startswith(("libllama", "libggml"))]
            problems += [f"{lib} is missing for {abi}" for lib in wanted if lib not in libraries]
            if abi == "arm64-v8a" and len([lib for lib in libraries if lib.startswith("libggml-cpu")]) < 2:
                problems.append("the processor-specific llama.cpp libraries are missing")
    return problems


found = check_apk(sys.argv[2]) if sys.argv[1:2] == ["--apk"] else check_repository()
for line in found:
    print("::error::" + line)
print("guard:", f"{len(found)} problems" if found else "nothing private found")
sys.exit(1 if found else 0)
