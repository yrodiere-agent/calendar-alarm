// Exercise the watch-to-PKJS snapshot and the source across successive reads.
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

let receive, source, stored;
const context = {
    Pebble: {
        addEventListener: (_, callback) => { receive = callback; },
        registerSourceHandler: callback => { source = callback; }
    },
    localStorage: {
        setItem: (_, value) => { stored = value; },
        getItem: () => stored
    },
    Date: class extends Date { static now() { return context.now * 1000; } },
    now: 100
};
for (const script of ["src/pkjs/index.js", "agenda.js"]) {
    vm.runInNewContext(fs.readFileSync(path.join(__dirname, "../pebble", script), "utf8"), context);
}
function row(id, reminder) {
    const header = Buffer.alloc(13);
    header.writeUInt32LE(id);
    header.writeUInt32LE(reminder, 4);
    header.writeUInt32LE(800 - id, 8);
    return Buffer.concat([header, Buffer.from("Réunion " + id + "\0")]);
}
function sync(rows) {
    receive({payload: {Agenda: Buffer.concat([Buffer.from([1]), ...rows])}});
}
function read(limit) {
    let result;
    source({category: "calendar_alarm", item: "event", limit}, {data: value => { result = value; }});
    return result;
}
const ids = result => Array.from(result.instances, i => i.instanceId);
sync([row(1, 200), row(2, 130), row(1, 110), row(3, 140), row(6, 170), row(5, 150), row(4, 150)]);
assert.deepEqual(ids(read()), ["1", "2", "3", "4", "5"]);
assert.equal(read().instances[0].properties.title.longText.text, "Réunion 1");
assert.equal(read().validUntilMs, 110000);
context.now = 110;
assert.deepEqual(ids(read()), ["2", "3", "4", "5", "6"]);
context.now = 175;
assert.deepEqual(ids(read()), ["1"]);
assert.equal(read(1).instances[0].properties.reminder.timestamp.value, 200);
sync([]);
assert.deepEqual(ids(read()), []);
