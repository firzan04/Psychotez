#!/usr/bin/env python3
"""Checks the texts of all modules: each exists in English and Indonesian, with the same places for values.

Two modules must not use one name, because the APK keeps only one of the two texts. English words in an Indonesian text
stand in italics; ci/foreign-words.txt lists them.
"""
import re
import sys
import xml.etree.ElementTree as ElementTree
from pathlib import Path

PLACE = re.compile(r"%(?:\d+\$)?[-+,.0-9]*[sdf%]")
root, wrong, owner = Path(__file__).resolve().parent.parent, [], {}
foreign = [line.strip() for line in (root / "ci/foreign-words.txt").read_text().splitlines() if line.strip() and not line.startswith("#")]
# Words in capitals are commands, such as UPDATE in SQL.
FOREIGN = re.compile(r"(?<![\w-])(?:" + "|".join(re.escape(word) for word in sorted(foreign, key=len, reverse=True)) + r")(?![\w])", re.IGNORECASE)


def texts(folder):
    found = {}
    for file in sorted(folder.glob("*.xml")):
        for node in ElementTree.parse(file).getroot():
            if node.tag not in ("string", "plurals") or node.get("translatable") == "false":
                continue
            forms = [node] if node.tag == "string" else list(node)
            found[node.get("name")] = ["".join(form.itertext()) for form in forms]
    return found


def upright(node):
    """The text of a node without what stands in <i>."""
    return (node.text or "") + "".join(("" if child.tag == "i" else upright(child)) + " " + (child.tail or "") for child in node)


def not_slanted(folder):
    for file in sorted(folder.glob("*.xml")):
        for node in ElementTree.parse(file).getroot().iter():
            if node.tag in ("string", "item"):
                for word in FOREIGN.findall(upright(node)):
                    if not word.isupper():
                        yield node.get("name") or node.get("quantity"), word


for english in sorted(root.glob("**/src/main/res/values")):
    if any(part == "build" or part.startswith(".") for part in english.relative_to(root).parts):
        continue
    module = str(english.relative_to(root)).split("/src/")[0]
    first, second = texts(english), texts(english.parent / "values-in")
    for name in first.keys() ^ second.keys():
        wrong.append(f"{module}: {name} exists in one language only")
    for name in first.keys() & second.keys():
        places = {tuple(sorted(PLACE.findall(text))) for text in first[name] + second[name]}
        if len(places) > 1 and len(first[name]) == len(second[name]) == 1:
            wrong.append(f"{module}: {name} has other places for values in the two languages")
        if any(not text.strip() for text in first[name] + second[name]):
            wrong.append(f"{module}: {name} is empty")
    wrong += [f"{module}: {name} has '{word}' without <i> in the Indonesian text" for name, word in not_slanted(english.parent / "values-in")]
    for name in first:
        if name in owner:
            wrong.append(f"{name} is in {owner[name]} and in {module}")
        owner[name] = module

print("\n".join(wrong) or f"strings: {len(owner)} texts are complete in both languages")
sys.exit(bool(wrong))
