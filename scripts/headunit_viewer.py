#!/usr/bin/env python3
"""Live Carlinkit head-unit viewer with mouse-to-touch forwarding.

Reads the H.264 capture while it grows. Clicks become ``tap X Y`` commands for carlink_host.py.
"""
import argparse
import os
import subprocess
import threading
import tkinter as tk
from pathlib import Path

from PIL import Image, ImageTk


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--dir", default=os.path.join(os.path.dirname(__file__), "..", ".scratch", "carlink"))
    p.add_argument("--width", type=int, default=1280)
    p.add_argument("--height", type=int, default=720)
    p.add_argument("--scale", type=float, default=0.75)
    p.add_argument("--no-audio", action="store_true", help="disable live PCM playback")
    a = p.parse_args()
    root = tk.Tk()
    root.title("GlassDrive Head Unit (live)")
    canvas = tk.Canvas(root, width=int(a.width * a.scale), height=int(a.height * a.scale), highlightthickness=0)
    canvas.pack()
    latest = [None]
    stop = threading.Event()
    video = Path(a.dir) / "video.h264"
    cmd = Path(a.dir) / "cmd"
    audio = Path(a.dir) / "audio.pcm"

    def play_audio():
        if a.no_audio:
            return
        audio.parent.mkdir(parents=True, exist_ok=True)
        while not stop.is_set():
            if not audio.exists():
                stop.wait(0.2)
                continue
            with audio.open("rb") as stream:
                stream.seek(0, 2)
                ff = subprocess.Popen(["aplay", "-q", "-t", "raw", "-f", "S16_LE", "-r", "48000", "-c", "2", "-"], stdin=subprocess.PIPE)
                try:
                    while not stop.is_set():
                        data = stream.read(19200)
                        if not data:
                            stop.wait(0.02)
                            continue
                        if ff.stdin is None:
                            break
                        ff.stdin.write(data)
                        ff.stdin.flush()
                except (BrokenPipeError, OSError):
                    pass
                finally:
                    if ff.stdin:
                        try:
                            ff.stdin.close()
                        except BrokenPipeError:
                            pass
                    ff.terminate()

    def decode():
        while not video.exists() and not stop.is_set():
            stop.wait(0.2)
        if stop.is_set():
            return
        tail = subprocess.Popen(["tail", "-c", "+1", "-f", str(video)], stdout=subprocess.PIPE)
        ff = subprocess.Popen([
            "ffmpeg", "-loglevel", "error", "-f", "h264", "-i", "-",
            "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{a.width}x{a.height}", "-",
        ], stdin=tail.stdout, stdout=subprocess.PIPE)
        assert tail.stdout is not None and ff.stdout is not None
        frame_size = a.width * a.height * 3
        try:
            while not stop.is_set():
                raw = ff.stdout.read(frame_size)
                if len(raw) != frame_size:
                    continue
                latest[0] = Image.frombytes("RGB", (a.width, a.height), raw).resize(
                    (int(a.width * a.scale), int(a.height * a.scale)), Image.Resampling.BILINEAR)
        finally:
            tail.terminate(); ff.terminate()

    item = [None]

    def draw():
        if latest[0] is not None:
            image = ImageTk.PhotoImage(latest[0])
            canvas.image = image
            # reuse one canvas item; create_image every frame would leak items forever
            if item[0] is None:
                item[0] = canvas.create_image(0, 0, image=image, anchor="nw")
            else:
                canvas.itemconfig(item[0], image=image)
        if not stop.is_set():
            root.after(33, draw)

    cmd_lock = threading.Lock()

    def send_touch(kind, event):
        x = max(0, min(a.width - 1, round(event.x / a.scale)))
        y = max(0, min(a.height - 1, round(event.y / a.scale)))
        # append (don't overwrite): during a drag the host must see every down/move/up in order,
        # not just whichever event happened to be last when it polled
        with cmd_lock, open(cmd, "a") as f:
            f.write(f"{kind} {x} {y}\n")

    canvas.bind("<ButtonPress-1>", lambda e: send_touch("down", e))
    canvas.bind("<B1-Motion>", lambda e: send_touch("move", e))
    canvas.bind("<ButtonRelease-1>", lambda e: send_touch("up", e))
    root.protocol("WM_DELETE_WINDOW", lambda: (stop.set(), root.destroy()))
    threading.Thread(target=decode, daemon=True).start()
    threading.Thread(target=play_audio, daemon=True).start()
    root.after(0, draw)
    root.mainloop()


if __name__ == "__main__":
    main()
