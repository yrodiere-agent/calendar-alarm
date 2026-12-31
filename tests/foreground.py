"""Use the Pebble CLI's Python environment and an already-running emery emulator."""
import subprocess
import time
from pathlib import Path
from queue import Queue
from tempfile import TemporaryDirectory
from uuid import UUID

from libpebble2.communication import PebbleConnection
from libpebble2.protocol.apps import AppRunState, AppRunStateRequest, AppRunStateStart
from libpebble2.communication.transports.qemu.protocol import QemuBluetoothConnection
from pebble_tool.commands.emucontrol import send_data_to_qemu
from libpebble2.services.appmessage import AppMessageService, CString, Uint32
from pebble_tool.sdk.emulator import ManagedEmulatorTransport
from pebble_tool.commands.screenshot import ScreenshotCommand

alarm = UUID("e2ca6b4e-92b1-4216-b1e1-2f264c1ed97f")
sentinel = UUID("8ae4426d-b56e-4dfe-99b0-b92899ab9330")
fixture = Path(__file__).parent / "foreground-app"
subprocess.run(["pebble", "build"], cwd=fixture, check=True)
subprocess.run(["pebble", "install", "--emulator", "emery", "--vnc"], cwd=fixture.parents[1] / "pebble", check=True)
watch = PebbleConnection(ManagedEmulatorTransport("emery", vnc_enabled=True))
watch.connect()
watch.run_async()
messages = AppMessageService(watch)
acks = Queue()
messages.register_handler("appmessage", lambda tx, app, data: acks.put(data.get(10)) if app == alarm else None)
deadline = int(time.time()) + 25
messages.send_message(alarm, {0: Uint32(1), 1: Uint32(deadline), 2: Uint32(deadline),
                              3: CString("Cancelled while closed"), 9: Uint32(123), 13: Uint32(1)})
assert acks.get(timeout=5) == 123, "Watch did not acknowledge the cached reminder"
subprocess.run(["pebble", "install", "--emulator", "emery", "--vnc"], cwd=fixture, check=True)

def foreground():
    return watch.send_and_read(AppRunState(data=AppRunStateRequest()), AppRunState).data.uuid

for attempt in range(10):
    current = foreground()
    if current == sentinel:
        break
    time.sleep(.3)
else:
    raise AssertionError(f"Sentinel launch returned {current!r}")
assert time.time() < deadline - 5, "Setup finished too late to test the deadline"
states = []
watch.register_endpoint(AppRunState, lambda packet: states.append((type(packet.data).__name__, packet.data.uuid)))
# An ordinary probe against the closed watchapp leaves the sentinel alone.
rejections = Queue()
messages.register_handler("nack", lambda tx, app: rejections.put(tx) if app == alarm else None)
probe = messages.send_message(alarm, {0: Uint32(1), 9: Uint32(124)})
assert rejections.get(timeout=5) == probe
assert foreground() == sentinel

# The phone has a confirmed, now-cancelled future entry: launch only to correct it.
watch.send_packet(AppRunState(data=AppRunStateStart(uuid=alarm)))
for _ in range(20):
    if foreground() == alarm:
        break
    time.sleep(.2)
else:
    raise AssertionError("Correction session did not open")
messages.send_message(alarm, {0: Uint32(1), 1: Uint32(deadline), 2: Uint32(deadline),
                              4: Uint32(1), 9: Uint32(125)})
assert acks.get(timeout=5) == 125
messages.send_message(alarm, {0: Uint32(1), 11: Uint32(1), 9: Uint32(126)})
assert acks.get(timeout=5) == 126
time.sleep(2)
after = foreground()
assert after != alarm
assert time.time() < deadline, "Disconnected too late to test offline cancellation"
states.clear()
send_data_to_qemu(watch.transport, QemuBluetoothConnection(connected=False))
try:
    time.sleep(max(0, deadline + 3 - time.time()))
    assert foreground() == after
    assert all(uuid != alarm for _, uuid in states), states
finally:
    send_data_to_qemu(watch.transport, QemuBluetoothConnection(connected=True))
print("Correction acknowledged and closed; cancelled deadline stayed silent offline.")

# Sample the raw emery LCD. App screenshots normalize away the backlight:
# white is 100 on an unlit panel and 255 when fully lit.
with TemporaryDirectory() as frames:
    def panel_peaks(seconds):
        peaks = []
        end = time.monotonic() + seconds
        while time.monotonic() < end:
            image = ScreenshotCommand._grab_qemu_monitor_image_fast(
                watch.transport.qemu_monitor_port, frames, len(peaks))
            peaks.append(max(high for _, high in image.convert("RGB").getextrema()))
            Path(frames, f"frame_{len(peaks)-1:04d}.ppm").unlink()
            time.sleep(.1)
        return peaks

    assert max(panel_peaks(.3)) <= 100, "Expected an unlit watch before sync"
    watch.send_packet(AppRunState(data=AppRunStateStart(uuid=alarm)))
    assert max(panel_peaks(2)) <= 100, "Foreground launch lit the backlight"
    assert foreground() == alarm
    messages.send_message(alarm, {0: Uint32(1), 5: Uint32(600), 6: Uint32(30),
                                  7: Uint32(43200), 19: Uint32(3), 9: Uint32(127)})
    assert acks.get(timeout=5) == 127
    assert max(panel_peaks(1)) <= 100, "Sync-only update lit the backlight"
    now = int(time.time())
    messages.send_message(alarm, {0: Uint32(1), 1: Uint32(now), 2: Uint32(now),
                                  3: CString("Alarm during foreground sync"), 14: Uint32(1),
                                  9: Uint32(128)})
    assert acks.get(timeout=5) == 128
    assert max(panel_peaks(1)) == 255, "Real alarm did not light the backlight"
    time.sleep(3)
    assert max(panel_peaks(.5)) <= 100, "Backlight stayed on beyond its interval"
    messages.send_message(alarm, {0: Uint32(1), 5: Uint32(600), 6: Uint32(30),
                                  7: Uint32(43200), 19: Uint32(5), 9: Uint32(129)})
    assert acks.get(timeout=5) == 129
    subprocess.run(["pebble", "emu-button", "--emulator", "emery", "--vnc", "click", "down"],
                   check=True)
print("Foreground sync stayed unlit until a real alarm requested light.")
