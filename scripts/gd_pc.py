#!/usr/bin/env python3
"""GlassDrive stream protocol on the PC (test bench, no Android needed on this side).

  phone  play the phone: connect to a radio (NeoKit), stream an H.264 test picture made by ffmpeg,
         answer every touch in the next frame (ack), so the radio measures link + decode latency
  radio  play the radio: listen, accept GlassDrive (the real phone app), count frames, send taps

Wire format: see core/src/main/kotlin/app/glassdrive/core/wire/GdWire.kt (frame = type u8, len u24 BE).
Examples:
  adb -s K30 forward tcp:47801 tcp:47800
  scripts/gd_pc.py phone --port 47801 --code TCWW7TXVJNEG --seconds 30
  scripts/gd_pc.py radio --port 47800 --code ABCDEFGHJKMN --seconds 30 --tap 0.5,0.5 --taps 20
"""
import argparse, hashlib, hmac, os, socket, struct, subprocess, sys, threading, time

HELLO, AUTH, CONTROL, PING, PONG, VIDEO_CONFIG, VIDEO, TOUCH, KEY = 1, 2, 3, 4, 5, 10, 11, 20, 21


def kv_enc(d):
    def esc(s):
        return s.replace('%', '%25').replace('=', '%3D').replace('\n', '%0A').replace('\r', '%0D')
    return '\n'.join(esc(str(k)) + '=' + esc(str(v)) for k, v in d.items() if v is not None).encode()


def kv_dec(b):
    out = {}
    for line in b.decode('utf-8', 'replace').split('\n'):
        if '=' not in line or line.startswith('='):
            continue
        k, v = line.split('=', 1)
        import urllib.parse
        out[urllib.parse.unquote(k)] = urllib.parse.unquote(v)
    return out


def key_of(code):
    return hashlib.sha256(('glassdrive-pair:' + code).encode()).digest()


def mac(key, data):
    return hmac.new(key, data, hashlib.sha256).digest()


class Link:
    def __init__(self, sock):
        self.s = sock
        self.lock = threading.Lock()

    def read(self):
        h = self._exact(4)
        t = h[0]
        n = (h[1] << 16) | (h[2] << 8) | h[3]
        return t, self._exact(n)

    def _exact(self, n):
        b = bytearray()
        while len(b) < n:
            c = self.s.recv(n - len(b))
            if not c:
                raise EOFError('closed')
            b += c
        return bytes(b)

    def write(self, t, p):
        with self.lock:
            self.s.sendall(bytes([t, (len(p) >> 16) & 255, (len(p) >> 8) & 255, len(p) & 255]) + p)


def now_ms():
    return int(time.monotonic() * 1000)


# ---------------------------------------------------------------- phone role

def access_units(w, h, fps, kbps, seconds):
    """Yields (is_key, annexb bytes) access units of an ffmpeg test picture, split at AUD NALs."""
    cmd = ['ffmpeg', '-loglevel', 'error', '-re', '-f', 'lavfi', '-i', f'testsrc2=size={w}x{h}:rate={fps}',
           '-t', str(seconds), '-c:v', 'libx264', '-preset', 'ultrafast', '-tune', 'zerolatency',
           '-profile:v', 'baseline', '-b:v', f'{kbps}k', '-maxrate', f'{kbps}k', '-bufsize', f'{kbps // 2}k',
           '-x264-params', f'keyint={fps * 2}:aud=1:repeat-headers=1', '-f', 'h264', '-']
    p = subprocess.Popen(cmd, stdout=subprocess.PIPE)
    buf = b''
    aud = b'\x00\x00\x00\x01\x09'
    while True:
        c = p.stdout.read(65536)
        if not c:
            break
        buf += c
        while True:
            i = buf.find(aud, 1)
            if i < 0:
                break
            au, buf = buf[:i], buf[i:]
            if au.startswith(aud):
                yield au
    if buf:
        yield buf


def nal_types(au):
    t, i = [], 0
    while True:
        i = au.find(b'\x00\x00\x01', i)
        if i < 0:
            return t
        if i + 3 < len(au):
            t.append(au[i + 3] & 0x1f)
        i += 3


def run_phone(a):
    s = socket.create_connection((a.host, a.port), timeout=5)
    s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    s.settimeout(None)
    L = Link(s)
    t, p = L.read()
    assert t == HELLO, t
    rh = kv_dec(p)
    print('radio hello:', {k: v for k, v in rh.items() if k != 'nonce'})
    rn = bytes.fromhex(rh['nonce'])
    pn = os.urandom(16)
    k = key_of('' if rh.get('open') == '1' else a.code)
    L.write(HELLO, kv_enc({'v': 1, 'role': 'phone', 'nonce': pn.hex(), 'mac': mac(k, b'P' + rn + pn).hex(),
                           'name': 'PC', 'maker': 'gd_pc', 'android': '-', 'app': 'gd_pc.py'}))
    t, p = L.read()
    auth = kv_dec(p)
    if auth.get('ok') != '1':
        sys.exit('refused: %s' % auth.get('err'))
    assert hmac.compare_digest(bytes.fromhex(auth['mac']), mac(k, b'R' + pn + rn)), 'radio proof wrong'
    w, h, fps = int(rh['w']), int(rh['h']), int(rh.get('fps', 30))
    print(f'ready: {w}x{h}@{fps}')
    L.write(CONTROL, kv_enc({'t': 'stream', 'enc': 'ffmpeg libx264', 'lowLatency': 1, 'w': w, 'h': h, 'fps': fps, 'kbps': a.kbps}))
    pending = {'ack': 0}
    touches = {'n': 0}
    rtts = []

    def reader():
        try:
            while True:
                t, p = L.read()
                if t == PING:
                    L.write(PONG, p)
                elif t == PONG:
                    rtts.append(now_ms() - struct.unpack('>q', p)[0])
                elif t == TOUCH:
                    seq = struct.unpack('>I', p[:4])[0]
                    pending['ack'] = seq
                    touches['n'] += 1
                elif t == CONTROL:
                    m = kv_dec(p)
                    if m.get('t') not in ('state',):
                        print('control', m)
        except Exception as e:
            print('reader end:', e)
    threading.Thread(target=reader, daemon=True).start()

    def pinger():
        while True:
            time.sleep(1)
            try:
                L.write(PING, struct.pack('>q', now_ms()))
            except Exception:
                return
    threading.Thread(target=pinger, daemon=True).start()

    sent = 0
    config_sent = False
    t0 = time.monotonic()
    for au in access_units(w, h, fps, a.kbps, a.seconds):
        types = nal_types(au)
        key = 5 in types
        if key and not config_sent:
            # SPS/PPS: everything before the first slice
            i = au.find(b'\x00\x00\x00\x01\x65')
            L.write(VIDEO_CONFIG, au[:i] if i > 0 else au)
            config_sent = True
        if not config_sent:
            continue
        ack = pending['ack']
        pending['ack'] = 0
        pts = int((time.monotonic() - t0) * 1e6)
        L.write(VIDEO, struct.pack('>qBI', pts, 1 if key else 0, ack) + au)
        sent += 1
    print(f'sent {sent} frames, touches seen {touches["n"]}, rtt median {sorted(rtts)[len(rtts) // 2] if rtts else "-"} ms')
    s.close()


# ---------------------------------------------------------------- radio role

def run_radio(a):
    srv = socket.socket()
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(('0.0.0.0', a.port))
    srv.listen(1)
    print('listening on', a.port)
    s, addr = srv.accept()
    s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    L = Link(s)
    rn = os.urandom(16)
    w, h = map(int, a.size.split('x'))
    L.write(HELLO, kv_enc({'v': 1, 'role': 'radio', 'name': 'PC radio', 'nonce': rn.hex(), 'open': '1' if not a.code else '0',
                           'w': w, 'h': h, 'dpi': a.dpi, 'fps': 30, 'kbps': a.kbps, 'sdk': 0, 'dec': 'none', 'visible': 1}))
    t, p = L.read()
    ph = kv_dec(p)
    k = key_of(a.code or '')
    pn = bytes.fromhex(ph['nonce'])
    ok = hmac.compare_digest(bytes.fromhex(ph['mac']), mac(k, b'P' + rn + pn))
    L.write(AUTH, kv_enc({'ok': 1, 'mac': mac(k, b'R' + pn + rn).hex()} if ok else {'ok': 0, 'err': 'code'}))
    if not ok:
        sys.exit('phone used a wrong code')
    print('phone:', {k: v for k, v in ph.items() if k not in ('mac', 'nonce')})
    stats = {'frames': 0, 'bytes': 0, 'keys': 0, 'lat': []}
    sent_at = {}
    out = open(a.out, 'wb') if a.out else None

    def tapper():
        time.sleep(2)
        x, y = map(float, a.tap.split(','))
        seq = 0
        for _ in range(a.taps):
            for act in (0, 1):
                seq += 1
                sent_at[seq] = time.monotonic()
                L.write(TOUCH, struct.pack('>IBBBBHH', seq, act, 0, 1, 0, int(x * 65535), int(y * 65535)))
                time.sleep(0.08 if act == 0 else 0.6)
    if a.taps:
        threading.Thread(target=tapper, daemon=True).start()

    def pinger():
        while True:
            time.sleep(1)
            try:
                L.write(PING, struct.pack('>q', now_ms()))
            except Exception:
                return
    threading.Thread(target=pinger, daemon=True).start()

    end = time.monotonic() + a.seconds
    s.settimeout(5)
    try:
        while time.monotonic() < end:
            t, p = L.read()
            if t == VIDEO_CONFIG:
                print('video config', len(p), 'bytes')
                if out:
                    out.write(p)
            elif t == VIDEO:
                pts, fl, ack = struct.unpack('>qBI', p[:13])
                stats['frames'] += 1
                stats['bytes'] += len(p)
                stats['keys'] += fl & 1
                if ack and ack in sent_at:
                    stats['lat'].append((time.monotonic() - sent_at.pop(ack)) * 1000)
                if out:
                    out.write(p[13:])
            elif t == PING:
                L.write(PONG, p)
            elif t == CONTROL:
                print('control', kv_dec(p))
    except Exception as e:
        print('end:', e)
    lat = sorted(stats['lat'])
    secs = a.seconds
    print(f"frames {stats['frames']} ({stats['frames'] / secs:.1f}/s), keys {stats['keys']}, "
          f"{stats['bytes'] * 8 / secs / 1000:.0f} kbit/s, touch->ack frame received: "
          f"median {lat[len(lat) // 2] if lat else float('nan'):.0f} ms over {len(lat)} (without radio decode)")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('role', choices=['phone', 'radio'])
    ap.add_argument('--host', default='127.0.0.1')
    ap.add_argument('--port', type=int, default=47800)
    ap.add_argument('--code', default='')
    ap.add_argument('--seconds', type=int, default=20)
    ap.add_argument('--kbps', type=int, default=4000)
    ap.add_argument('--size', default='1280x720')
    ap.add_argument('--dpi', type=int, default=160)
    ap.add_argument('--tap', default='0.3,0.5')
    ap.add_argument('--taps', type=int, default=0)
    ap.add_argument('--out', default='')
    a = ap.parse_args()
    run_phone(a) if a.role == 'phone' else run_radio(a)


if __name__ == '__main__':
    main()
