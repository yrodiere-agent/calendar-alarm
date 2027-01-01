---
name: live-emulator-preview
description: Show interactive Android and Pebble emulator windows together on the tester’s shared desktop before a PR or when a preview is requested.
---

Reuse the running preview when available. Put the build under review on each affected emulator and open the screens the tester should compare. Use matching, clearly named synthetic reminders. Tell the tester if you seeded the phone and watch separately. Follow the manual alarm procedure in AGENTS.md when demonstrating an alarm.

### Shared desktop

Use the tester’s existing graphical session. In an Incus guest the shared desktop may expose only a Wayland socket through `WAYLAND_DISPLAY`, while the Android emulator needs X11. The following setup presents both emulators in one interactive Wayland window.

1. Choose a free X display and loopback VNC port for the preview desktop. Leave port 5901 available for the Pebble SDK. In the commands below the preview uses display 9 and port 5909. Start long-lived GUI processes in persistent sessions and keep them running through review.

   ```sh
   Xvnc :9 -localhost -SecurityTypes None -geometry 1280x800 -rfbport 5909
   DISPLAY=:9 openbox
   ```

2. Start the phone on that display. Wait for `adb shell getprop sys.boot_completed` to return 1, install the current debug APK, and open the companion. Dismiss emulator dialogs using their on-screen buttons. For a sustained preview use `adb shell svc power stayon true` and wake the display.

   ```sh
   DISPLAY=:9 QT_QPA_PLATFORM=xcb emulator -avd pebble-phone -gpu software -no-audio -no-snapshot
   ```

3. From `pebble/`, build and install on emery. Connect a viewer on the same display to the SDK emulator’s VNC port (normally 5901). Position both windows side by side using `DISPLAY=:9 wmctrl -lG` and `wmctrl -r` with that display. Finish other watch-platform tests first because switching platforms can stop the emery emulator.

   ```sh
   pebble build
   pebble install --emulator emery --vnc
   DISPLAY=:9 vncviewer -Shared localhost::5901
   ```

4. From the repository root, run the viewer below in the shared Wayland environment. It uses the system Python with GTK 3, PyGObject, and GtkVnc 2 (Fedora packages `python3-gobject` and `gtk-vnc2`). Wait for **Live desktop connected**.

   ```sh
   GDK_BACKEND=wayland /usr/bin/python3 .agents/skills/live-emulator-preview/scripts/show-desktop.py 5909
   ```

5. Inspect a fresh capture of the whole preview desktop, e.g. `DISPLAY=:9 import -window root /tmp/calendar-preview.png`. Confirm both screens are lit, readable and unobscured. Exercise the relevant control, then leave both apps on the review screens with the viewer connected. Give the tester the window title and a link to the capture. If the tester requests feedback time before publication, leave the preview running for that review.
