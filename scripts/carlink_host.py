#!/usr/bin/env python3
"""Minimal PC-side host for the Carlinkit "Auto Box" USB dongle (1314:1520).

Makes the PC act as the head unit: the phone connects wirelessly to the dongle
(Android Auto), the dongle forwards H.264 video + PCM audio over USB.
Used as GlassDrive's car-free test bench.

Usage: scripts/carlink_host.py [--out DIR] [--seconds N] [--width W --height H]
Writes DIR/video.h264 and DIR/session.log, prints message types as they arrive.
"""
import argparse
import json
import os
import struct
import sys
import threading
import time

import usb.core
import usb.util

VID, PID = 0x1314, 0x1520
MAGIC = 0x55AA55AA

# message types
T_OPEN, T_PLUGGED, T_PHASE, T_UNPLUGGED, T_TOUCH = 1, 2, 3, 4, 5
T_VIDEO, T_AUDIO, T_COMMAND = 6, 7, 8
T_MANUFACTURER, T_BOX_SETTINGS = 20, 25
T_SEND_FILE, T_HEARTBEAT, T_SW_VERSION = 0x99, 0xAA, 0xCC
NAMES = {1: "Open", 2: "Plugged", 3: "Phase", 4: "Unplugged", 5: "Touch",
         6: "Video", 7: "Audio", 8: "Command", 9: "LogoType",
         10: "BtAddress", 12: "BtPIN", 13: "BtDeviceName", 14: "WifiDeviceName",
         18: "BtPairedList", 20: "ManufacturerInfo", 23: "MultiTouch",
         25: "BoxSettings", 0x99: "SendFile", 0xAA: "Heartbeat", 0xCC: "SoftwareVersion"}

# command codes (payload of T_COMMAND)
CMD_WIFI_ENABLE = 1000
CMD_WIFI_5G = 25
CMD_MIC_CAR = 7
CMD_AUDIO_TRANSFER_OFF = 23
CMD_FRAME = 12
TOUCH_DOWN, TOUCH_MOVE, TOUCH_UP = 14, 15, 16


def header(mtype, length):
    return struct.pack("<IIII", MAGIC, length, mtype, mtype ^ 0xFFFFFFFF)


class Dongle:
    def __init__(self):
        dev = None
        for _ in range(60):  # the dongle reboots itself while no host talks to it
            dev = usb.core.find(idVendor=VID, idProduct=PID)
            if dev is not None:
                break
            time.sleep(1)
        if dev is None:
            sys.exit("dongle 1314:1520 not found")
        if dev.is_kernel_driver_active(0):
            dev.detach_kernel_driver(0)
        dev.set_configuration()
        intf = dev.get_active_configuration()[(0, 0)]
        self.ep_out = usb.util.find_descriptor(intf, custom_match=lambda e: usb.util.endpoint_direction(e.bEndpointAddress) == usb.util.ENDPOINT_OUT)
        self.ep_in = usb.util.find_descriptor(intf, custom_match=lambda e: usb.util.endpoint_direction(e.bEndpointAddress) == usb.util.ENDPOINT_IN)
        self.dev = dev
        self.lock = threading.Lock()

    def send(self, mtype, payload=b""):
        with self.lock:
            self.ep_out.write(header(mtype, len(payload)), timeout=1000)
            if payload:
                self.ep_out.write(payload, timeout=1000)

    def send_file(self, name, content):
        n = name.encode() + b"\0"
        self.send(T_SEND_FILE, struct.pack("<I", len(n)) + n + struct.pack("<I", len(content)) + content)

    def command(self, code):
        self.send(T_COMMAND, struct.pack("<I", code))

    def read_exact(self, n, timeout):
        buf = bytearray()
        while len(buf) < n:
            buf += self.ep_in.read(max(n - len(buf), 512), timeout=timeout)
        return bytes(buf)

    def recv(self, timeout=2000):
        hdr = self.read_exact(16, timeout)
        magic, length, mtype, check = struct.unpack("<IIII", hdr)
        if magic != MAGIC or check != (mtype ^ 0xFFFFFFFF):
            raise ValueError(f"bad header {hdr.hex()}")
        payload = self.read_exact(length, 5000) if length else b""
        return mtype, payload


def start(d, w, h, fps):
    d.send_file("/tmp/screen_dpi", struct.pack("<I", 160))
    d.send(T_OPEN, struct.pack("<7I", w, h, fps, 5, 49152, 2, 2))
    d.send_file("/tmp/night_mode", struct.pack("<I", 0))
    d.send_file("/tmp/hand_drive_mode", struct.pack("<I", 0))  # 0 = left-hand drive
    d.send_file("/tmp/charge_mode", struct.pack("<I", 0))
    d.send_file("/tmp/box_name", b"GlassDrive")
    d.send(T_BOX_SETTINGS, json.dumps({"mediaDelay": 300, "syncTime": int(time.time()),
                                       "androidAutoSizeW": w, "androidAutoSizeH": h}).encode())
    d.command(CMD_WIFI_ENABLE)
    d.command(CMD_WIFI_5G)
    d.command(CMD_MIC_CAR)
    d.command(CMD_AUDIO_TRANSFER_OFF)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(os.path.dirname(__file__), "..", ".scratch", "carlink"))
    ap.add_argument("--seconds", type=int, default=120)
    ap.add_argument("--width", type=int, default=1280)
    ap.add_argument("--height", type=int, default=720)
    ap.add_argument("--fps", type=int, default=30)
    ap.add_argument("--keyframe-every", type=int, default=0, help="request a key frame every N s (0 = never)")
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    log = open(os.path.join(a.out, "session.log"), "w")
    video = open(os.path.join(a.out, "video.h264"), "wb")

    def say(msg):
        line = f"{time.strftime('%H:%M:%S')} {msg}"
        print(line, flush=True)
        log.write(line + "\n")
        log.flush()

    d = Dongle()
    start(d, a.width, a.height, a.fps)
    say("init sent")
    stop = threading.Event()

    def heartbeat():
        while not stop.wait(2):
            try:
                d.send(T_HEARTBEAT)
            except usb.core.USBError as e:
                say(f"heartbeat failed: {e}")
                stop.set()
    threading.Thread(target=heartbeat, daemon=True).start()

    frames = 0
    audio = open(os.path.join(a.out, "audio.pcm"), "wb")
    audio_n = 0
    audio_bytes = 0
    last_frame_req = time.time()
    end = time.time() + a.seconds
    cmd_file = os.path.join(a.out, "cmd")
    while time.time() < end and not stop.is_set():
        # test control: write "tap X Y" (pixels) into DIR/cmd to touch the car screen
        if os.path.exists(cmd_file):
            # claim the file atomically so appends from the viewer during a drag are not lost
            taken = cmd_file + ".taken"
            try:
                os.replace(cmd_file, taken)
            except OSError:
                taken = None
            if taken:
                with open(taken) as cf:
                    cmd_lines = cf.read().splitlines()
                os.remove(taken)
                for line in cmd_lines:
                    parts = line.split()
                    if len(parts) == 3 and parts[0] in {"tap", "down", "move", "up"}:
                        x, y = int(parts[1]) * 10000 // a.width, int(parts[2]) * 10000 // a.height
                        actions = {"tap": (TOUCH_DOWN, TOUCH_UP), "down": (TOUCH_DOWN,), "move": (TOUCH_MOVE,), "up": (TOUCH_UP,)}[parts[0]]
                        for action in actions:
                            d.send(T_TOUCH, struct.pack("<4I", action, x, y, 0))
                            if parts[0] == "tap": time.sleep(0.08)
                        say(f"{parts[0]} {parts[1]} {parts[2]}")
        try:
            mtype, p = d.recv()
        except usb.core.USBTimeoutError:
            continue
        except usb.core.USBError as e:
            say(f"usb error: {e}")
            break
        name = NAMES.get(mtype, f"type{mtype}")
        if mtype == T_VIDEO:
            if len(p) > 20:
                video.write(p[20:])
                frames += 1
                if frames == 1 or frames % 100 == 0:
                    w, h = struct.unpack("<II", p[:8])
                    say(f"Video {w}x{h} frames={frames}")
            if a.keyframe_every and time.time() - last_frame_req > a.keyframe_every:
                d.command(CMD_FRAME)  # ask for a key frame now and then
                last_frame_req = time.time()
        elif mtype == T_AUDIO:
            if len(p) > 12:  # decode type, volume, audio type, then PCM
                audio.write(p[12:])
                audio.flush()
                audio_n += 1
                audio_bytes += len(p) - 12
                if audio_n == 1 or audio_n % 500 == 0:
                    say(f"Audio type={struct.unpack('<I', p[:4])[0]} chunks={audio_n} bytes={audio_bytes}")
        elif mtype in (T_COMMAND, T_PHASE, T_PLUGGED, T_UNPLUGGED, T_OPEN) and len(p) >= 4:
            say(f"{name} {struct.unpack('<I', p[:4])[0]} {p[4:].hex()}")
        else:
            txt = p.decode("utf-8", "replace") if p and all(32 <= c < 127 or c in (0, 10, 13) for c in p) else p[:64].hex()
            say(f"{name} len={len(p)} {txt.strip(chr(0))}")
    stop.set()
    say(f"done, {frames} video frames, {audio_n} audio chunks")
    video.close()
    audio.close()
    log.close()


if __name__ == "__main__":
    main()
