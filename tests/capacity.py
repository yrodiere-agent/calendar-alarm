"""Exercise live delivery after filling the available offline slots on emery."""
import subprocess
import time
from pathlib import Path
from queue import Queue
from uuid import UUID

from libpebble2.communication import PebbleConnection
from libpebble2.services.appmessage import AppMessageService, CString, Uint32
from libpebble2.communication.transports.qemu.protocol import QemuButton
from pebble_tool.commands.emucontrol import send_data_to_qemu
from pebble_tool.sdk.emulator import ManagedEmulatorTransport

alarm = UUID("e2ca6b4e-92b1-4216-b1e1-2f264c1ed97f")
project = Path(__file__).resolve().parents[1] / "pebble"
subprocess.run(["pebble", "install", "--emulator", "emery", "--vnc"], cwd=project, check=True)
watch = PebbleConnection(ManagedEmulatorTransport("emery", vnc_enabled=True))
watch.connect()
watch.run_async()
messages = AppMessageService(watch)
acks = Queue()
messages.register_handler("appmessage", lambda tx, app, data: acks.put(data) if app == alarm else None)

def apply(token, fields):
    messages.send_message(alarm, {0: Uint32(1), 9: Uint32(token), **fields})
    reply = acks.get(timeout=5)
    assert reply[10] == token, reply
    return reply

first = apply(198, {17: Uint32(1234)})
assert first[17] != 0
assert apply(199, {17: Uint32(5678)})[17] == first[17]
def dismiss():
    send_data_to_qemu(watch.transport, QemuButton(state=QemuButton.Button.Down))
    time.sleep(.15)
    send_data_to_qemu(watch.transport, QemuButton(state=0))
    time.sleep(.35)

capacity = first[16]
now = int(time.time())
assert 0 <= capacity <= 24
for index in range(capacity):
    apply(201 + index, {1: Uint32(now + index), 2: Uint32(now + 3600 + index),
                        3: CString("Offline slot"), 13: Uint32(1)})
apply(230, {1: Uint32(now), 2: Uint32(now), 3: CString("Live capacity"), 14: Uint32(1)})
# Handled history must not consume the live reserve after repeated dismissals.
for index in range(10):
    apply(300 + index, {1: Uint32(now + index + 1), 2: Uint32(now),
                        3: CString("Queued live alarm"), 14: Uint32(1)})
    dismiss()
# Hold all eight live slots at once. The ninth live delivery may displace only
# the latest still-future cache entry. Both capacity and generation must change.
revision = apply(400, {})[21]
for index in range(8):
    reply = apply(401 + index, {1: Uint32(now + 100 + index), 2: Uint32(now),
                                3: CString("Live reserve"), 14: Uint32(1)})
assert reply[16] == capacity - 1 and reply[21] == (revision + 1) & 0xffffffff, reply
for _ in range(8):
    dismiss()
for index in range(capacity):
    apply(231 + index, {1: Uint32(now + index), 2: Uint32(now + 3600 + index), 4: Uint32(1)})
dismiss()
