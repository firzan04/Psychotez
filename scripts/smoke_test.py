#!/usr/bin/env python3
"""Uses the optimised release build like a person would: taps, waits, reads the screen and takes pictures.

R8 can break what works in a debug build, above all the calls between Kotlin and C++. So this imports made-up PDF
files, installs a real voice and a real language model with the shipped catalogue, and uses all of them.

    smoke_test.py APP_ID SCREENSHOT_FOLDER [--model]
"""
import os
import re
import subprocess
import sys
import time
import zlib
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
        if hung is None or "Psychotez" in hung:
            return items
        # The emulator is slow after its start, and Android's own home screen gives up. That is not this app.
        print("closing:", hung)
        tap(next(item for item in items if item[0] in ("Close app", "Wait")))
    raise SystemExit("cannot get past the messages of other apps")


def fill_camera_hole():
    """With a camera hole, Android 11 gives no position for anything near the lower edge. start_emulator.sh takes the
    hole away, but sometimes the emulator puts it back minutes later."""
    hole = "com.android.internal.emulation.pixel_5"
    if int(adb("shell", "getprop", "ro.build.version.sdk")) >= 31 or f"[x] {hole}" not in adb("shell", "cmd", "overlay", "list"):
        return False
    print("the camera hole came back")
    adb("shell", "cmd", "overlay", "disable", hole)
    time.sleep(5)
    return True


def read_screen():
    for _ in range(5):
        # Not on the shared storage: there the file dialog would list this file first, and every dump would move the rows.
        # Without the "rm" a dump that fails would show the screen before. It fails while something on the screen keeps changing, such as a clock.
        adb("shell", "rm -f /data/local/tmp/ui.xml; uiautomator dump /data/local/tmp/ui.xml")
        text = adb("exec-out", "cat", "/data/local/tmp/ui.xml")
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
        if any(item[1:] == (0, 0, 0, 0) for item in found) and fill_camera_hole():
            continue
        return found
    raise SystemExit("cannot read the screen")


def check_alive():
    if not adb("shell", "pidof", APP).strip():
        print(adb("logcat", "-d", "-b", "crash"))
        raise SystemExit("FAILED: the app is not running")


def picture(name):
    print(time.strftime("%H:%M:%S"), name)
    with open(f"{SHOTS}/{name}.png", "wb") as file:
        file.write(adb("exec-out", "screencap", "-p", binary=True))


def find(text, below=None, among=None):
    top = below[2] if below else -1
    items = among or screen()
    # Some phones write the buttons of a dialog in capitals.
    hits = [item for item in items if text in item[0] and item[2] >= top] or [item for item in items if text.upper() in item[0] and item[2] >= top]
    return min(hits, key=lambda item: item[2]) if hits else None


def scroll(up=False):
    height = 2000
    size = re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
    width, height = map(int, size[-1])
    start, end = (0.35, 0.75) if up else (0.75, 0.35)
    adb("shell", "input", "swipe", str(width // 2), str(int(height * start)), str(width // 2), str(int(height * end)), "400")
    time.sleep(1)


def to_top():
    # Not faster: a slow emulator then sends no move between the first touch and the last, and the app sees a tap on a card.
    for _ in range(12):
        adb("shell", "input", "swipe", "300", "500", "300", "1500", "300")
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


def pdf(path, contents, picture=None):
    """A small PDF: a page for every content, all in Helvetica. picture is (gray bytes, width) for a page that is one scan."""
    out, places = bytearray(b"%PDF-1.4\n"), []

    def add(body, stream=None):
        places.append(len(out))
        out.extend(b"%d 0 obj\n" % len(places) + body.encode())
        if stream is not None:
            packed = zlib.compress(stream)
            out.extend(b"/Filter/FlateDecode/Length %d>>stream\n" % len(packed) + packed + b"\nendstream")
        out.extend(b"\nendobj\n")

    if picture:
        contents = ["595 0 0 842 0 0 cm /I Do"]
    add("<</Type/Catalog/Pages 2 0 R>>")
    add(f"<</Type/Pages/Count {len(contents)}/Kids[{' '.join(f'{4 + 2 * i} 0 R' for i in range(len(contents)))}]>>")
    add("<</Type/Font/Subtype/Type1/BaseFont/Helvetica/Encoding/WinAnsiEncoding>>")
    extra = f"/XObject<</I {4 + 2 * len(contents)} 0 R>>" if picture else ""
    for i, content in enumerate(contents):
        add(f"<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]/Contents {5 + 2 * i} 0 R/Resources<</Font<</F1 3 0 R>>{extra}>>>>")
        add("<<", content.encode("cp1252"))
    if picture:
        gray, width = picture
        add(f"<</Type/XObject/Subtype/Image/Width {width}/Height {len(gray) // width}/ColorSpace/DeviceGray/BitsPerComponent 8", gray)
    table = len(out)
    out.extend(b"xref\n0 %d\n0000000000 65535 f \n" % (len(places) + 1) + b"".join(b"%010d 00000 n \n" % p for p in places))
    out.extend(b"trailer<</Size %d/Root 1 0 R>>\nstartxref\n%d\n%%%%EOF" % (len(places) + 1, table))
    with open(path, "wb") as file:
        file.write(out)


def text_page(lines):
    return "BT\n" + "\n".join(f"/F1 11 Tf 1 0 0 1 40 {800 - 15 * i} Tm ({line}) Tj" for i, line in enumerate(lines)) + "\nET"


def speed_test(path):
    """Thirty invented questions in a layout that the app knows."""
    code = lambda n: f"KM{n}T{n * 7 % 10}Q{n * 3 % 7}"
    pair = lambda n: [f"{n}. {code(n)} \u2014 {code(n)[::-1] if n % 3 == 0 else code(n)}", "A. Sama B. Berbeda"]
    pattern = lambda n: [f"{n}. Pola: X O {code(n)}", f"A. O X {code(n)} B. X O {code(n)} C. X X {code(n)}"]
    several = lambda make, numbers: [line for n in numbers for line in make(n)]
    pdf(path, [text_page(["PERCEPTUAL SPEED TEST", "Bagian A", "Pilih apakah kedua kode sama."] + several(pair, range(1, 11)) + ["Bagian B", "Sekali lagi."] + several(pair, range(11, 21))),
               text_page(["Bagian C", "Cari pola yang sama."] + several(pattern, range(21, 31))),
               text_page(["Kunci Jawaban"] + [f"{n}. {'B' if n > 20 or n % 3 == 0 else 'A'}" for n in range(1, 31)])])


def gray_of_screen():
    """The screen as gray bytes and its width, from the PNG that Android makes."""
    data, at, packed, width, height = adb("exec-out", "screencap", "-p", binary=True), 8, b"", 0, 0
    while at < len(data):
        size, kind = int.from_bytes(data[at:at + 4], "big"), data[at + 4:at + 8]
        body = data[at + 8:at + 8 + size]
        if kind == b"IHDR":
            width, height = int.from_bytes(body[:4], "big"), int.from_bytes(body[4:8], "big")
            assert body[8:] == b"\x08\x06\x00\x00\x00", f"an unusual PNG: {body[8:]}"
        packed += body if kind == b"IDAT" else b""
        at += size + 12
    raw, line, gray = zlib.decompress(packed), width * 4, bytearray()
    above = bytearray(line)
    for y in range(height):
        kind, row = raw[y * (line + 1)], bytearray(raw[y * (line + 1) + 1:(y + 1) * (line + 1)])
        for i in range(line) if kind else ():
            left, up, corner = (row[i - 4], above[i], above[i - 4]) if i > 3 else (0, above[i], 0)
            guess = left + up - corner
            near = min((abs(guess - left), 0, left), (abs(guess - up), 1, up), (abs(guess - corner), 2, corner))[2]
            row[i] = (row[i] + (0, left, up, (left + up) // 2, near)[kind]) & 255
        gray += row[1::4]
        above = row
    return bytes(gray), width


def give(path):
    """Adds a file through Android's own file dialog."""
    name = os.path.basename(path)
    adb("push", path, f"/sdcard/Download/{name}")
    adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary")
    tap(show("Add a file"))
    time.sleep(3)
    if not find(name):
        if menu := find("Show roots"):
            tap(menu)
            time.sleep(1)
            tap(find("Download") or show("Download"))
            time.sleep(2)
    if not find(name):
        picture("file-dialog")
        raise SystemExit(f"FAILED: Android does not offer {name}: {[item[0] for item in screen()]}")
    # Next to the name stands a button "Preview the file …", which opens another app.
    # Android 11 does not say that a tap of "input" comes from a finger, and its file dialog then does nothing. So the
    # emulator itself touches the screen next, and the keyboard comes last.
    def touch(item):
        x, y = str((item[1] + item[3]) // 2), str((item[2] + item[4]) // 2)
        adb("emu", "event", "mouse", x, y, "0", "1")
        time.sleep(0.1)
        adb("emu", "event", "mouse", x, y, "0", "0")

    def type_enter(item):
        for key in ("DPAD_DOWN", "DPAD_DOWN", "ENTER"):
            adb("shell", "input", "keyevent", key)

    for way in (tap, touch, type_enter, touch):
        row = next((item for item in screen() if item[0] == name), None)
        if row is None or not find("Show roots"):
            return  # the dialog is closed
        print(f"{name}: {way.__name__}")
        way(row)
        time.sleep(3)
    if find("Show roots"):
        picture("file-dialog")
        raise SystemExit(f"FAILED: Android's file dialog does not open {name}")


def wait_for(text, seconds, look=False):
    """With look it also scrolls down and up again, because a list may show the text further below."""
    deadline = time.time() + seconds
    turn = 0
    while time.time() < deadline:
        check_alive()
        if hit := find(text):
            return hit
        if look:
            scroll(up=turn % 6 >= 3)
            turn += 1
        time.sleep(1)
    picture("timeout")
    raise SystemExit(f"FAILED: no '{text}' after {seconds} s: {[item[0] for item in screen()]}")


def button(text, seconds=20):
    """Something that is called exactly this, such as Start and not Start practising."""
    deadline = time.time() + seconds
    while time.time() < deadline:
        check_alive()
        if hit := next((item for item in screen() if item[0] == text), None):
            return hit
        time.sleep(1)
    picture("timeout")
    raise SystemExit(f"FAILED: no '{text}' to tap: {[item[0] for item in screen()]}")


def tab(name):
    """One of the four places at the lower edge. The same word may also be the title of a screen."""
    button(name)
    tap(max((item for item in screen() if item[0] == name), key=lambda item: item[2]))


def start(text, seconds=60):
    """Starts a pack without a clock: from its page to the card of its first part, and on until the first question shows text."""
    tap(show("No time limit"))
    deadline = time.time() + seconds
    while time.time() < deadline:
        check_alive()
        items = screen()
        if hit := find(text, among=items):
            return hit
        if press := next((item for item in items if item[0] == "Start"), None):
            tap(press)
        time.sleep(1)
    picture("timeout")
    raise SystemExit(f"FAILED: no '{text}' after {seconds} s: {[item[0] for item in screen()]}")


def first_of(texts, tries=6):
    """Scrolls down until one of these buttons is there."""
    for _ in range(tries):
        if hit := next((item for item in screen() if item[0] in texts), None):
            return hit
        scroll()
    return None


def past_examples():
    """A new kind of question comes with a solved example first. There are at most a few of them."""
    for _ in range(8):
        items = screen()
        example = next((item for item in items if item[0] == "Got it"), None)
        if example is None:
            return
        print("example:", [item[0] for item in items][1:3], "button at", example[1:])
        tap(example)
    print(adb("shell", "dumpsys window | grep -E 'mCurrentFocus|mObscuringWindow'"))
    print(adb("logcat", "-d", "--pid", adb("shell", "pidof", APP).strip())[-6000:])
    raise SystemExit("FAILED: the solved examples do not end")


def see_result():
    """Ends the open test from its X and opens the result."""
    adb("shell", "input", "keyevent", "BACK")
    tap(button("End it and see the result"))
    wait_for("Once more", 30, look=True)


adb("logcat", "-c")
adb("shell", "am", "start", "-W", "-n", f"{APP}/com.assessforge.proedge.MainActivity")
time.sleep(5)
check_alive()
# The first start: the steps can be skipped, and then there is a plan for today.
wait_for("Step 1 of 6", 30)
picture("0-first-start")
tap(button("Skip"))
wait_for("Today's plan", 30)
picture("1-today")
tap(button("Light"))
tap(show("Start"))
time.sleep(2)
picture("1-daily")
past_examples()
tap(button("I don't know"))
tap(button("Next"))
adb("shell", "input", "keyevent", "BACK")
time.sleep(1)
to_top()
show("Continue")
tab("Results")
wait_for("No position yet", 30)
picture("1-results")
tab("More")
wait_for("psychometric", 30)
picture("1-more")
scan = gray_of_screen()
show("On-device AI is in this build")

# Two packs: one that rules fill with questions, and one whose tasks run on the phone.
tab("Practise")
tap(show("Same or different", 30))
start("Flag this question")
picture("1a-question")
see_result()
picture("1b-result")
for _ in range(2):
    adb("shell", "input", "keyevent", "BACK")
    time.sleep(1)
tap(show("Coding test", 40))
start("1/4")
for number in range(1, 5):
    task = first_of(["Run", "Try the examples"])
    if task and task[0] == "Run":  # a task about a database
        tap(button("Code editor"))
        adb("shell", "input", "text", "SELECT%s1")
        if not any(item[0] == "Run" for item in screen()):
            adb("shell", "input", "keyevent", "BACK")  # the keyboard covers the button
        tap(button("Run"))
        wait_for("Rows: 1", 30, look=True)
        print("ran a statement")
    elif task:
        tap(task)
        time.sleep(3)
        if find("did not start"):
            raise SystemExit("FAILED: the JavaScript engine did not start")
        print("ran JavaScript")
    picture(f"1c-code-{number}")
    if number < 4:
        tap(button("Next"))
        wait_for(f"{number + 1}/4", 30)
see_result()
adb("shell", "am", "force-stop", APP)
adb("shell", "am", "start", "-W", "-n", f"{APP}/com.assessforge.proedge.MainActivity")
time.sleep(4)

# A long questionnaire keeps every answer, also when the app is closed in the middle.
def statements():
    tab("Practise")
    tap(show("Personality and career fields"))
    tap(show("104 statements", 20))


statements()
tap(show("Start"))
tap(wait_for("describes me very well", 30))
wait_for("2 of 104", 30)
picture("1d-statements")
adb("shell", "am", "force-stop", APP)
adb("shell", "am", "start", "-W", "-n", f"{APP}/com.assessforge.proedge.MainActivity")
time.sleep(4)
statements()
show("Continue, 1 of 104")
adb("shell", "input", "keyevent", "BACK")  # this page has no tabs

# An interview with the camera of the emulator. Android asks for two permissions, and the finished film is opened again.
tab("Practise")
tap(show("In front of the camera or by voice"))
tap(show("Free practice"))
tap(show("To the camera"))
tap(button("Allow"))
for _ in range(2):
    tap(wait_for("While using the app", 30))
wait_for("If a call comes in", 30)
time.sleep(5)
picture("1e-camera")
tap(button("Start"))
place = button("Record now")
tap(place)
time.sleep(8)  # the clock on the screen never rests now, so the screen cannot be read. "Finish" stands in the same place
picture("1f-filming")
tap(place)
wait_for("Length:", 90)
picture("1g-filmed")
button("Next question")
adb("shell", "input", "keyevent", "BACK")
tap(button("End it and see the result"))
tap(wait_for("take 1", 30, look=True))
wait_for("What can be counted", 120, look=True)
to_top()
picture("1h-answer")
for bad in ("cannot open this file", "cannot decode", "Sound only"):
    if find(bad):
        raise SystemExit(f"FAILED: the film does not play: {[item[0] for item in screen()]}")

# A made-up list of questions, then the picture of a screen of this app as a scanned book.
tab("More")
tap(show("Open library"))
wait_for("40 questions ready", 60)
speed_test("speed.pdf")
give("speed.pdf")
wait_for("30 questions ready", 120, look=True)
picture("2-library")
tap(find("30 questions ready"))
tap(show("Practise this section"))
wait_for("Question 1 of 10", 30)
tap(find("Sama"))
tap(find("Check"))
wait_for("Next", 30)
picture("3-practice")
adb("shell", "input", "keyevent", "BACK")  # the questions so far end with their result
wait_for("0 did not count", 60)  # right or wrong: the questions come in any order
picture("3-practice-result")
adb("shell", "input", "keyevent", "BACK")
adb("shell", "input", "keyevent", "BACK")
time.sleep(1)
to_top()
pdf("scan.pdf", [], scan)
give("scan.pdf")
tap(wait_for("Add as a book to search", 60, look=True))
to_top()
wait_for("1 of 1 pages can be searched", 180, look=True)
tap(show("Search questions and books"))
adb("shell", "input", "text", "psychometric")
wait_for("Page 1", 60)
picture("4-scan-found")

adb("shell", "am", "force-stop", APP)
adb("shell", "am", "start", "-W", "-n", f"{APP}/com.assessforge.proedge.MainActivity")
time.sleep(4)
tab("More")
tap(show("Open Asset Studio"))
tap(show("Download on Wi-Fi only"))
picture("5-asset-studio")
install_pack("Silero VAD", 120)
to_top()
install_pack("Piper Indonesia", 300)
picture("6-voice-ready")
if "--model" in sys.argv:
    to_top()
    install_pack("SmolLM2 360M", 900)
    tap_in_card("SmolLM2 360M", "Try it")
    wait_in_card("SmolLM2 360M", ["per second", "did not start"], 600)
    if not find("per second"):
        raise SystemExit("FAILED: the language model did not answer")
    picture("7-model-answer")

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
picture("8-audio-check")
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
wait_for("Rencana hari ini", 30)
picture("9-today-indonesian")
tab("Lainnya")
show("Buka Studio Aset")
crashes = adb("logcat", "-d", "-b", "crash")
if APP in crashes:
    print(crashes)
    raise SystemExit("FAILED: something crashed on the way")
print("smoke test passed")
