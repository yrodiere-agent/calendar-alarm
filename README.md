# event-alarm

event-alarm is a planned Pebble watchapp that turns calendar event reminders into persistent, vibrating alerts. The goal is to receive reminders from the user’s phone. The phone integration is still to be determined.

The current C source is the SDK button demo. Calendar reminders and alarm behavior are still to be implemented.

## Development

Pebble Time 2 (2026), called `emery` in the Pebble SDK, is the primary target. Both the build and CI include the other watches listed in [package.json](package.json) on a best-effort basis.

```sh
pebble build
pebble install --emulator emery --vnc
```

See the [verification skill](.agents/skills/pebble-verify/SKILL.md) for logs, screenshots and interaction checks, and the [Pebble SDK documentation](https://developer.repebble.com/) for the C API.

## Contributing

This is a hobby project. Issues and pull requests are welcome, though replies and reviews may take time. Feel free to fork it and take it in your own direction.

Licensed under the [Apache License, Version 2.0](LICENSE).
