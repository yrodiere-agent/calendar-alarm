#!/usr/bin/env python3
"""Display a local VNC desktop in an interactive window on the shared desktop."""
import argparse

import gi

gi.require_version("Gtk", "3.0")
gi.require_version("GtkVnc", "2.0")
from gi.repository import Gtk, GtkVnc

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("port", type=int, help="Local VNC desktop port")
args = parser.parse_args()
window = Gtk.Window(title="Calendar Alarm — Android and Pebble Time 2")
display = GtkVnc.Display.new()
display.set_shared_flag(True)
window.add(display)
window.connect("destroy", Gtk.main_quit)
display.connect("vnc-initialized", lambda *_: print("Live desktop connected", flush=True))
display.connect("vnc-disconnected", lambda *_: Gtk.main_quit())
window.show_all()
display.open_host("127.0.0.1", str(args.port))
Gtk.main()
