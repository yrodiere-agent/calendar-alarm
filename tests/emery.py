"""Run from the repository root with a built PBW and a disposable emery emulator."""
import json
import os
from pathlib import Path
import subprocess
import time

from PIL import Image, ImageChops

output = Path(os.environ.get("TEST_ARTIFACTS", "/tmp/calendar-alarm-emery-test"))
output.mkdir(parents=True, exist_ok=True)


def pebble(command, *args):
    subprocess.run(["pebble", command, "--emulator", "emery", "--vnc", *args],
                   cwd=Path(__file__).resolve().parents[1] / "pebble", check=True, timeout=120)


def screenshot(name):
    path = output / (name + ".png")
    pebble("screenshot", "--no-open", str(path))
    with Image.open(path) as image:
        return image.convert("RGB")


def assert_watchface(reference, name):
    current = screenshot(name)
    difference = ImageChops.difference(reference, current)
    changed = sum(pixel != (0, 0, 0) for pixel in difference.getdata())
    assert changed < current.width * current.height * 0.15, f"{name}: watchface differs"


def send(packet):
    numbers = [f"{k}={v}" for k, v in packet.items() if isinstance(v, int)]
    strings = [f"{k}={v}" for k, v in packet.items() if isinstance(v, str)]
    pebble("send-app-message", "--uint", *numbers, "--string", *strings)


def expect_alarm(name, title):
    end = time.monotonic() + 10
    while True:
        screen = screenshot(name)
        enlarged = output / (name + "-ocr.png")
        # Read the event separately from the action bar. Large titles can span lines.
        content = screen.crop((0, 0, screen.width - 30, screen.height))
        content.resize((content.width * 4, content.height * 4), Image.Resampling.NEAREST).save(enlarged)
        words = subprocess.check_output(["tesseract", str(enlarged), "stdout", "--psm", "6"], text=True)
        if title.lower() in " ".join(words.lower().split()):
            return screen
        assert time.monotonic() < end, f"{name}: {words}"
        time.sleep(1)


fixture = json.loads(Path("tests/fixtures/reminder.json").read_text())
pebble("install")
due = int(time.time()) + 22
fixture["8"] = due + fixture["8"] - fixture["2"]
fixture["2"] = due
send(fixture)
pebble("send-app-message", "--uint", "0=1", "11=1")
time.sleep(4)
face = screenshot("before")
time.sleep(max(0, due + 2 - time.time()))
alarm = expect_alarm("alarm", "Orbit review")
# The emery action bar is black, with a white icon at Up and Down and none at Select.
bar = alarm.convert("L").crop((alarm.width - 26, 0, alarm.width - 2, alarm.height))
for quarter in (1, 3):
    center = bar.height * quarter // 4
    assert bar.crop((0, center - 12, bar.width, center + 12)).getextrema() == (0, 255), "Missing action icon"
middle = bar.height // 2
assert bar.crop((0, middle - 8, bar.width, middle + 8)).getextrema() == (0, 0), "Unexpected Select icon"
pebble("emu-button", "click", "down")
time.sleep(2)
assert_watchface(face, "dismissed")
# Redeliver the identical packet, then let the phone-initiated session finish.
pebble("install")
send(fixture)
pebble("send-app-message", "--uint", "0=1", "11=1")
time.sleep(3)
assert_watchface(face, "redelivered")

# A connected watch must not ring from a stale offline cache entry by itself.
pebble("install")
cached = dict(fixture)
cached["2"] = int(time.time()) + 12
cached["8"] = cached["2"] + 600
send({**cached, "13": 1})
pebble("send-app-message", "--uint", "0=1", "11=1")
time.sleep(max(0, cached["2"] + 3 - time.time()))
assert_watchface(face, "connected-cache")
# The phone can still authorize this exact identity when the calendar confirms it.
pebble("install")
send({**cached, "14": 1})
time.sleep(1)
expect_alarm("phone-triggered", "Orbit review")
pebble("emu-button", "click", "down")
# Retry the exact live signal as if its acknowledgement had been lost.
pebble("install")
send({**cached, "14": 1})
pebble("send-app-message", "--uint", "0=1", "11=1")
time.sleep(3)
assert_watchface(face, "retried-live")

# Late delivery at the occurrence end must remain silent, even with live authorization.
pebble("install")
ended = int(time.time())
send({**fixture, "1": ended, "2": ended - 60, "15": ended, "14": 1})
pebble("send-app-message", "--uint", "0=1", "11=1")
time.sleep(3)
assert_watchface(face, "ended")

# A manual snooze exposes the next due reminder immediately. Dismissing that
# reminder returns to the face, then the watch's own snooze wakes it again.
pebble("install")
pebble("send-app-message", "--uint", "0=1", "5=18", "6=30", "7=43200")
now = int(time.time())
send({"0": 1, "1": now, "2": now, "3": "First review", "14": 1})
send({"0": 1, "1": now + 1, "2": now, "3": "Next review", "14": 1})
pebble("emu-button", "click", "select")
expect_alarm("selected", "First review")
pebble("emu-button", "click", "back")
expect_alarm("queued", "Next review")
pebble("emu-button", "click", "down")
time.sleep(2)
assert_watchface(face, "queue-dismissed")
time.sleep(13)
expect_alarm("snoozed", "First review")
pebble("emu-button", "click", "down")
pebble("install")
pebble("send-app-message", "--uint", "0=1", "5=600", "6=30", "7=43200", "9=101")
pebble("send-app-message", "--uint", "0=1", "11=1")
