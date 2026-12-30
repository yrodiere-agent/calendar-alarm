Pebble.addEventListener("appmessage", function (event) {
    var bytes = event.payload.Agenda;
    if (!bytes || bytes[0] !== 1) return;
    var rows = [];
    var offset = 1;
    function uint32() {
        var value = bytes[offset] + bytes[offset + 1] * 256 +
            bytes[offset + 2] * 65536 + bytes[offset + 3] * 16777216;
        offset += 4;
        return value;
    }
    while (offset < bytes.length) {
        if (offset + 14 > bytes.length) return;
        var id = uint32(), reminder = uint32(), start = uint32();
        var allDay = bytes[offset++] !== 0;
        var title = "";
        while (offset < bytes.length && bytes[offset] !== 0) {
            title += "%" + ("0" + bytes[offset++].toString(16)).slice(-2);
        }
        if (offset === bytes.length) return;
        offset++;
        rows.push({ id: id, reminder: reminder, start: start, allDay: allDay,
            title: decodeURIComponent(title) });
    }
    localStorage.setItem("reminderCache", JSON.stringify(rows));
});
