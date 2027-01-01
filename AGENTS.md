Read [README.md](README.md) for the project’s purpose and current status.

- Keep requirements in [specs/core/requirements.md](specs/core/requirements.md). Use the spec-driven-development skill for requirement or technical design changes. When the skill is unavailable, update the relevant requirement and record consequential design trade-offs alongside it.
- Develop in C for Pebble Time 2 (`emery`). Keep other declared targets building when practical.
- After app changes, follow the [Pebble verification skill](.agents/skills/pebble-verify/SKILL.md), inspect the result and report what you tested.
- Before opening any PR, and whenever the user requests a preview, use the [live emulator preview skill](.agents/skills/live-emulator-preview/SKILL.md) to show the apps on the shared desktop.

The shared verification skill is maintained in yrodiere/diagface. Copy that file into calendar-alarm when updating it.

## Manual alarm testing

- Open the emery emulator in a live window on the shared desktop. If running headlessly with VNC, open a viewer on that desktop and verify it is connected.
- Start with the emulator’s default watchface. Keep it selected throughout the test. Use a fresh, clearly named synthetic reminder for each run.
- Tell the tester when to watch. Set the reminder while Calendar Alarm is open, then immediately return to the default watchface. Allow about five seconds on the watchface before the reminder fires.
- Verify that the watchface was visible and that the alarm opened by itself with the expected event name. Leave the viewer open and the alarm buttons to the tester.
