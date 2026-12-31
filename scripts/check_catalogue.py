#!/usr/bin/env python3
"""Compares asset_packs.json with the servers: does each file exist, and does it have the stated size?

    check_catalogue.py          sizes only, a few kB of traffic
    check_catalogue.py --hash   downloads everything (about 5 GB) and also compares the SHA-256
    check_catalogue.py --fix    writes the sizes that the servers report into the file
"""
import hashlib
import json
import sys
import urllib.request

PATH = "core/assets/src/main/assets/asset_packs.json"
catalogue = json.load(open(PATH, encoding="utf-8"))
problems = 0
for pack in catalogue["packs"]:
    request = urllib.request.Request(pack["url"], method="GET" if "--hash" in sys.argv else "HEAD", headers={"Accept-Encoding": "identity", "User-Agent": "catalogue-check"})
    with urllib.request.urlopen(request, timeout=60) as response:
        size = int(response.headers["Content-Length"])
        notes = []
        if size != pack["bytes"]:
            notes.append(f"size is {size}, the catalogue says {pack['bytes']}")
        if "--hash" in sys.argv:
            digest = hashlib.sha256()
            while block := response.read(1 << 20):
                digest.update(block)
            if digest.hexdigest() != pack["sha256"].lower():
                notes.append(f"SHA-256 is {digest.hexdigest()}, the catalogue says {pack['sha256']}")
    if "--fix" in sys.argv:
        pack["bytes"] = size
    problems += len(notes)
    print("::error::" if notes and "--fix" not in sys.argv else "", pack["id"], ": ", "; ".join(notes) or f"ok, {size} bytes", sep="")
if "--fix" in sys.argv:
    with open(PATH, "w", encoding="utf-8") as file:
        json.dump(catalogue, file, indent=2, ensure_ascii=False)
        file.write("\n")
    problems = 0
sys.exit(1 if problems else 0)
