"""Use the Pebble CLI's Python environment and an already-running emery emulator."""
import subprocess
import time
from pathlib import Path
from queue import Queue
from uuid import UUID

from libpebble2.communication import PebbleConnection
from libpebble2.protocol.apps import AppRunState, AppRunStateRequest
from libpebble2.services.appmessage import AppMessageService, CString, Uint32
from pebble_tool.sdk.emulator import ManagedEmulatorTransport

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
# The phone drops the future deadline on cancellation. Its routine probe must never launch Calendar Alarm.
rejections = Queue()
messages.register_handler("nack", lambda tx, app: rejections.put(tx) if app == alarm else None)
probe = messages.send_message(alarm, {0: Uint32(1), 9: Uint32(124)})
assert rejections.get(timeout=5) == probe, "Expected a closed-watchapp response to the cancellation sync probe"
# Even an explicit cancellation packet for the stored identity cannot reach
# the closed watchapp. The worker must leave this stale copy silent on its own.
cancel = messages.send_message(alarm, {0: Uint32(1), 1: Uint32(deadline),
                                      2: Uint32(deadline), 4: Uint32(1)})
assert rejections.get(timeout=5) == cancel, "Expected the cancellation to remain pending"
time.sleep(max(0, deadline + 3 - time.time()))
assert foreground() == sentinel, states
assert all(name == "AppRunStateStart" and app == sentinel for name, app in states), states
print("Sentinel remained foreground across the cancelled deadline:", states)
