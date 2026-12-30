"""Check colored alarm backgrounds and monochrome fallback on the supported models."""
import os
import subprocess
import time
from pathlib import Path
from PIL import Image

project = Path(__file__).resolve().parents[1] / "pebble"
output = Path(os.environ.get("TEST_ARTIFACTS", "/tmp/calendar-alarm-colors"))
output.mkdir(parents=True, exist_ok=True)
for platform in ("emery", "gabbro", "flint"):
    def pebble(command, *args):
        subprocess.run(["pebble", command, "--emulator", platform, "--vnc", *args],
                       cwd=project, check=True, timeout=120)

    for index, rgb in enumerate((0x000055, 0xffffaa)):
        pebble("install")
        now = int(time.time())
        title = "Calendar color" if index == 0 else "Planning review with the calendar team"
        pebble("send-app-message", "--uint", "0=1", f"1={now}", f"2={now}", "14=1",
               f"18={rgb}", f"8={now}", f"12={index}", "--string", f"3={title}")
        time.sleep(1)
        path = output / f"{platform}-{index}.png"
        pebble("screenshot", "--no-correction", "--no-open", str(path))
        with Image.open(path) as image:
            region = image.convert("RGB").crop((image.width//4, image.height//3, 2*image.width//3, 2*image.height//3))
            counts = dict((color, count) for count, color in region.getcolors())
            background = (0, 0, 85) if index == 0 else (255, 255, 170)
            foreground = (255, 255, 255) if index == 0 else (0, 0, 0)
            if platform == "flint":
                background, foreground = (255, 255, 255), (0, 0, 0)
            assert counts.get(background, 0) > region.width * region.height / 2, (platform, counts)
            assert counts.get(foreground, 0) > 10, (platform, counts)
        pebble("emu-button", "click", "down")
