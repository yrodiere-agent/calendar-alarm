function timeProperty(seconds) {
    const date = new Date(seconds * 1000);
    const pad = n => String(n).padStart(2, "0");
    return {
        shortText: { text: pad(date.getHours()) + ":" + pad(date.getMinutes()) },
        timestamp: { value: seconds }
    };
}

Pebble.registerSourceHandler((request, respond) => {
    if (request.category !== "calendar_alarm" || request.item !== "event") {
        return respond.error("INVALID_REQUEST");
    }
    const now = Date.now();
    const rows = JSON.parse(localStorage.getItem("reminderCache") || "[]")
        .filter(row => row.reminder * 1000 > now)
        .sort((a, b) => a.reminder - b.reminder || a.id - b.id);
    const seen = new Set();
    const instances = [];
    for (const row of rows) {
        if (seen.has(row.id)) continue;
        seen.add(row.id);
        const properties = {
            title: { longText: { text: row.title } },
            reminder: timeProperty(row.reminder)
        };
        if (row.start) {
            // Android represents an all-day event date as midnight UTC.
            const date = new Date(row.start * 1000);
            const start = row.allDay ? new Date(date.getUTCFullYear(), date.getUTCMonth(),
                date.getUTCDate()).getTime() / 1000 : row.start;
            properties.start = timeProperty(start);
        }
        instances.push({ instanceId: String(row.id), properties });
        if (instances.length >= Math.min(5, request.limit || 5)) break;
    }
    const refresh = now + 60000;
    respond.data({ validUntilMs: rows.length ? Math.min(refresh, rows[0].reminder * 1000) : refresh, instances });
});
