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
    const now = Date.now() / 1000;
    const day = 86400;
    let refresh = now + 60;
    const eligible = [];
    for (const event of JSON.parse(localStorage.getItem("calendarAgenda") || "[]")) {
        if (event.start <= now) continue;
        if (event.start > now + day) {
            refresh = Math.min(refresh, event.start - day);
            continue;
        }
        const next = event.reminders.find(at => at > now);
        const rank = next || event.reminders[event.reminders.length - 1];
        refresh = Math.min(refresh, event.start, next || event.start);
        eligible.push({ event, next, rank });
    }
    eligible.sort((a, b) => a.rank - b.rank || a.event.id - b.event.id);
    const instances = eligible.slice(0, Math.min(5, request.limit || 5)).map(({ event, next }) => {
        const properties = { title: { longText: { text: event.title } }, start: timeProperty(event.start) };
        if (next) properties.reminder = timeProperty(next);
        return { instanceId: String(event.id), properties };
    });
    respond.data({ validUntilMs: refresh * 1000, instances });
});
