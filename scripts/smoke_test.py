#!/usr/bin/env python3
"""Uses the optimised release build like a person would: taps, waits, reads the screen and takes pictures.

R8 can break what works in a debug build, above all the calls between Kotlin and C++. So this installs a real
voice and a real language model with the shipped catalogue and lets both run.

    smoke_test.py APP_ID SCREENSHOT_FOLDER [--model]
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ElementTree

APP, SHOTS = sys.argv[1], sys.argv[2]
os.makedirs(SHOTS, exist_ok=True)


def adb(*arguments, binary=False):
    result = subprocess.run(["adb", *arguments], capture_output=True, timeout=120)
    return result.stdout if binary else result.stdout.decode(errors="replace")


def screen():
    """All visible elements as (text, left, top, right, bottom)."""
    for _ in range(5):
        items = read_screen()
        hung = next((item[0] for item in items if "isn't responding" in item[0]), None)
        if hung is None or "AssessForge" in hung:
            return items
        # The emulator is slow after its start, and Android's own home screen gives up. That is not this app.
        print("closing:", hung)
        tap(next(item for item in items if item[0] in ("Close app", "Wait")))
    raise SystemExit("cannot get past the messages of other apps")


def read_screen():
    for _ in range(5):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        text = adb("exec-out", "cat", "/sdcard/ui.xml")
        try:
            nodes = ElementTree.fromstring(text[text.index("<?xml"):]).iter("node")
        except (ValueError, ElementTree.ParseError):
            time.sleep(1)
            continue
        found = []
        for node in nodes:
            box = tuple(map(int, re.findall(r"-?\d+", node.get("bounds"))))
            for label in {node.get("text"), node.get("content-desc")} - {"", None}:
                found.append((label, *box))
        return found
    raise SystemExit("cannot read the screen")


def check_alive():
    if not adb("shell", "pidof", APP).strip():
        print(adb("logcat", "-d", "-b", "crash"))
        raise SystemExit("FAILED: the app is not running")


def picture(name):
    with open(f"{SHOTS}/{name}.png", "wb") as file:
        file.write(adb("exec-out", "screencap", "-p", binary=True))


def find(text, below=None, among=None):
    top = below[2] if below else -1
    hits = [item for item in (among or screen()) if text in item[0] and item[2] >= top]
    return min(hits, key=lambda item: item[2]) if hits else None


def scroll(up=False):
    height = 2000
    size = re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
    width, height = map(int, size[-1])
    start, end = (0.35, 0.75) if up else (0.75, 0.35)
    adb("shell", "input", "swipe", str(width // 2), str(int(height * start)), str(width // 2), str(int(height * end)), "400")
    time.sleep(1)


def to_top():
    for _ in range(12):
        adb("shell", "input", "swipe", "300", "500", "300", "1500", "100")
    time.sleep(1)


def show(text, tries=14):
    """Scrolls down until text is on the screen, with some room below it."""
    for _ in range(tries):
        if hit := find(text):
            return hit
        scroll()
    picture("not-found")
    raise SystemExit(f"FAILED: '{text}' is not on the screen. Visible: {[item[0] for item in screen()]}")


def tap(item):
    adb("shell", "input", "tap", str((item[1] + item[3]) // 2), str((item[2] + item[4]) // 2))
    time.sleep(1)


def tap_in_card(title, button):
    show(title)
    scroll()  # the button may be just below the edge
    items = screen()
    card = find(title, among=items)
    if card is None:
        scroll(up=True)
        items = screen()
        card = find(title, among=items)
    target = find(button, below=card, among=items)
    if target is None:
        raise SystemExit(f"FAILED: no '{button}' in the card '{title}'")
    tap(target)


def wait_in_card(title, texts, seconds):
    deadline = time.time() + seconds
    state = None
    while time.time() < deadline:
        check_alive()
        items = screen()
        if card := find(title, among=items):
            below = sorted((item for item in items if item[2] > card[2]), key=lambda item: item[2])
            state = [item[0] for item in below[:4]]
            for text in texts:
                if any(text in label for label in state):
                    print(f"{title}: {state}")
                    return text
        time.sleep(2)
    picture("timeout")
    raise SystemExit(f"FAILED: '{title}' still shows {state} after {seconds} s")


def install_pack(title, seconds):
    tap_in_card(title, "Download")
    result = wait_in_card(title, ["Ready to use", "damaged", "lost", "storage"], seconds)
    if result != "Ready to use":
        raise SystemExit(f"FAILED: {title}: {result}")


adb("logcat", "-c")
adb("shell", "am", "start", "-W", "-n", f"{APP}/com.assessforge.proedge.MainActivity")
time.sleep(5)
check_alive()
show("On-device AI is in this build")
picture("1-home")

to_top()
tap(show("Open Asset Studio"))
tap(show("Download on Wi-Fi only"))
picture("2-asset-studio")
install_pack("Silero VAD", 120)
to_top()
install_pack("Piper Indonesia", 300)
picture("3-voice-ready")
if "--model" in sys.argv:
    to_top()
    install_pack("SmolLM2 360M", 900)
    tap_in_card("SmolLM2 360M", "Try it")
    wait_in_card("SmolLM2 360M", ["per second", "did not start"], 600)
    if not find("per second"):
        raise SystemExit("FAILED: the language model did not answer")
    picture("4-model-answer")

adb("shell", "input", "keyevent", "BACK")
time.sleep(1)
tap(show("Open audio check"))
tap(show("Check all sounds"))
deadline = time.time() + 300
while find("Checking…"):
    check_alive()
    if time.time() > deadline:
        raise SystemExit("FAILED: the audio check does not end")
    time.sleep(3)
show("tts-id-news")
scroll()  # away from the lower edge, where parts of the card are missing
picture("5-audio-check")
if wait_in_card("tts-id-news", ["Works", "Damaged"], 30) != "Works":
    raise SystemExit("FAILED: the Indonesian voice does not work in the release build")
tap_in_card("tts-id-news", "Test")
wait_in_card("tts-id-news", ["Spoken by tts-id-news"], 60)

# Change the language, close the app, and see whether it remembers.
to_top()
tap(show("Switch to Indonesian"))
time.sleep(3)
adb("shell", "am", "force-stop", APP)
adb("shell", "am", "start", "-W", "-n", f"{APP}/com.assessforge.proedge.MainActivity")
time.sleep(4)
check_alive()
show("Buka Studio Aset")
to_top()
picture("6-home-indonesian")
crashes = adb("logcat", "-d", "-b", "crash")
if APP in crashes:
    print(crashes)
    raise SystemExit("FAILED: something crashed on the way")
print("smoke test passed")
