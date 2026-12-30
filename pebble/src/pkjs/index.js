Pebble.addEventListener("appmessage", function (event) {
    var bytes = event.payload.Agenda;
    if (!bytes || bytes[0] !== 2 || bytes.length < 2) return;
    var events = [];
    var offset = 2;
    function uint32() {
        var value = bytes[offset] + bytes[offset + 1] * 256 +
            bytes[offset + 2] * 65536 + bytes[offset + 3] * 16777216;
        offset += 4;
        return value;
    }
    for (var i = 0; i < bytes[1]; i++) {
        if (offset + 13 > bytes.length) return;
        var id = uint32(), start = uint32(), first = uint32();
        var title = "";
        while (offset < bytes.length && bytes[offset] !== 0) {
            title += "%" + ("0" + bytes[offset++].toString(16)).slice(-2);
        }
        if (offset === bytes.length) return;
        offset++;
        events.push({ id: id, start: start, reminders: [first], title: decodeURIComponent(title) });
    }
    while (offset < bytes.length) {
        if (offset + 5 > bytes.length) return;
        var entry = events[bytes[offset++]];
        if (!entry) return;
        entry.reminders.push(uint32());
    }
    localStorage.setItem("calendarAgenda", JSON.stringify(events));
});
