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
    // Favorites offers one ordinal per returned instance, including unoccupied positions.
    const count = Math.min(5, request.limit == null ? 5 : request.limit);
    const instances = [];
    for (let index = 0; index < count; index++) {
        const properties = {};
        if (index < eligible.length) {
            const { event, next } = eligible[index];
            properties.name = { shortText: { text: event.title } };
            properties.title = { longText: { text: event.title } };
            properties.start = timeProperty(event.start);
            if (next) properties.reminder = timeProperty(next);
        }
        instances.push({ instanceId: String(index), properties });
    }
    respond.data({ validUntilMs: Math.round(refresh * 1000), instances });
});
