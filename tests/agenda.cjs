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
function sync(rows, extra = []) {
    const bytes = [Buffer.from([2, rows.length])];
    for (const [id, first, start] of rows) {
        const base = Buffer.alloc(12);
        base.writeUInt32LE(id);
        base.writeUInt32LE(start, 4);
        base.writeUInt32LE(first, 8);
        bytes.push(base, Buffer.from("Réunion " + id + "\0"));
    }
    for (const [index, at] of extra) {
        const item = Buffer.alloc(5);
        item[0] = index;
        item.writeUInt32LE(at, 1);
        bytes.push(item);
    }
    receive({payload: {Agenda: Buffer.concat(bytes)}});
}
function read(limit) {
    let result;
    source({category: "calendar_alarm", item: "event", limit}, {data: value => { result = value; }});
    return result;
}
function titles(result) {
    return Array.from(result.instances, ({ instanceId, properties }, index) => {
        assert.equal(instanceId, String(index));
        if (!properties.title) {
            assert.deepEqual(Object.keys(properties), []);
            return null;
        }
        assert.equal(properties.name.shortText.text, properties.title.longText.text);
        return properties.title.longText.text;
    });
}
const empty = [null, null, null, null, null];
assert.deepEqual(titles(read()), empty);
assert.deepEqual(titles(read(2)), [null, null]);
assert.deepEqual(titles(read(0)), []);
sync([[1, 110, 700], [2, 130, 800], [3, 140, 740], [4, 150, 760],
    [5, 150, 760], [6, 170, 770], [7, 101, 86510]], [[0, 200]]);
assert.deepEqual(titles(read()), ["Réunion 1", "Réunion 2", "Réunion 3", "Réunion 4", "Réunion 5"]);
assert.equal(read().instances[0].properties.title.longText.text, "Réunion 1");
assert.equal(read().validUntilMs, 110000);
context.now = 110; // event 7 enters the 24h window with its final reminder already elapsed
assert.deepEqual(titles(read()), ["Réunion 7", "Réunion 2", "Réunion 3", "Réunion 4", "Réunion 5"]);
assert.equal(read(1).instances[0].properties.reminder, undefined);
context.now = 200;
assert.equal(read().instances[0].properties.start.timestamp.value, 86510);
context.now = 800;
assert.deepEqual(titles(read()), ["Réunion 7", null, null, null, null]);
context.now = 86510;
assert.deepEqual(titles(read()), empty);
context.now = 100;
sync([[1, 90, 101]]);
assert.deepEqual(titles(read()), ["Réunion 1", null, null, null, null]);
assert.equal(read().instances[0].properties.reminder, undefined);
context.now = 101;
assert.deepEqual(titles(read()), empty);
sync([]);
assert.deepEqual(titles(read()), empty);
