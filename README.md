# event-alarm

event-alarm is a planned Pebble watchapp that turns calendar event reminders into persistent, vibrating alerts. A planned [Android companion](android/) will read reminders from the phone’s calendar provider and synchronize them to the watch.

The current C source is the SDK button demo. Calendar reminders and alarm behavior are still to be implemented.

## Development

Pebble Time 2 (2026), called `emery` in the Pebble SDK, is the primary target. Both the build and CI include the other watches listed in [package.json](package.json) on a best-effort basis.

```sh
pebble build
pebble install --emulator emery --vnc
```

See the [verification skill](.agents/skills/pebble-verify/SKILL.md) for logs, screenshots and interaction checks, and the [Pebble SDK documentation](https://developer.repebble.com/) for the C API.

### Finding your way around

The starter lives in [src/c/event-alarm.c](src/c/event-alarm.c). Its `main` initializes a single window and enters the event loop. The window owns a text layer, and `prv_click_config_provider` registers the starter’s Up, Down and Select handlers. The `pebble.watchapp.watchface` flag in [package.json](package.json) identifies the app type. Optional directories are `src/pkjs/` for phone-side JavaScript, `worker_src/c/` for a background worker and `resources/` for bundled assets. On-watch Alloy JavaScript is available on emery and gabbro only.

Start with the [C watchface tutorial](https://developer.repebble.com/tutorials/watchface-tutorial/part1.md), [button guide](https://developer.repebble.com/guides/events-and-services/buttons.md) or [layer guide](https://developer.repebble.com/guides/user-interfaces/layers.md). For resources, graphics, communication, services, debugging, design or publishing, search the [SDK page index](https://developer.repebble.com/llms.txt). Prefer its Markdown links when reading from the terminal.

## Contributing

This is a hobby project. Issues and pull requests are welcome, though replies and reviews may take time. Feel free to fork it and take it in your own direction.

Licensed under the [Apache License, Version 2.0](LICENSE).
