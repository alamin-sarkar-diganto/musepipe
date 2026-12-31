#!/usr/bin/env python3
"""MusePipe CLI connector: encrypted phone control via public MQTT relay.

Pairing code (mp1.<room>.<key>) comes from the MusePipe app. Store it once:
  musepipe.py pair            # reads code from stdin, saves 0600 config
or set MUSEPIPE_PAIRING. The code is never printed or logged.
Broker only sees AES-256-GCM ciphertext (same scheme as the phone).
"""
import argparse, base64, ctypes, ctypes.util, json, os, secrets, socket, ssl, sys, time
from urllib.parse import urlparse, unquote
from pathlib import Path

BROKER = ("broker.emqx.io", 8883)
CONFIG = Path.home() / ".config" / "musepipe" / "pairing"

# --- AES-256-GCM via libcrypto (no pip deps) ---
_lib = ctypes.CDLL(ctypes.util.find_library("crypto") or "libcrypto.so.3")
_lib.EVP_CIPHER_CTX_new.restype = ctypes.c_void_p
_lib.EVP_aes_256_gcm.restype = ctypes.c_void_p
for _f in ("EVP_EncryptInit_ex", "EVP_DecryptInit_ex", "EVP_EncryptUpdate",
           "EVP_DecryptUpdate", "EVP_EncryptFinal_ex", "EVP_DecryptFinal_ex",
           "EVP_CIPHER_CTX_ctrl", "EVP_CIPHER_CTX_free"):
    getattr(_lib, _f).restype = ctypes.c_int
_lib.EVP_CIPHER_CTX_ctrl.argtypes = [ctypes.c_void_p, ctypes.c_int, ctypes.c_int, ctypes.c_void_p]
_lib.EVP_CIPHER_CTX_free.argtypes = [ctypes.c_void_p]
EVP_CTRL_GCM_SET_IVLEN, EVP_CTRL_GCM_GET_TAG, EVP_CTRL_GCM_SET_TAG = 9, 16, 17

def _gcm(key, iv, data, encrypt, tag=b""):
    ctx = ctypes.c_void_p(_lib.EVP_CIPHER_CTX_new())
    try:
        init = _lib.EVP_EncryptInit_ex if encrypt else _lib.EVP_DecryptInit_ex
        update = _lib.EVP_EncryptUpdate if encrypt else _lib.EVP_DecryptUpdate
        final = _lib.EVP_EncryptFinal_ex if encrypt else _lib.EVP_DecryptFinal_ex
        if init(ctx, ctypes.c_void_p(_lib.EVP_aes_256_gcm()), None, None, None) != 1: raise ValueError("init")
        if _lib.EVP_CIPHER_CTX_ctrl(ctx, EVP_CTRL_GCM_SET_IVLEN, len(iv), None) != 1: raise ValueError("ivlen")
        if init(ctx, None, None, key, iv) != 1: raise ValueError("key")
        out = ctypes.create_string_buffer(len(data) + 16)
        outlen = ctypes.c_int(0)
        if update(ctx, out, ctypes.byref(outlen), data, len(data)) != 1: raise ValueError("update")
        total = outlen.value
        if not encrypt:
            if _lib.EVP_CIPHER_CTX_ctrl(ctx, EVP_CTRL_GCM_SET_TAG, 16, tag) != 1: raise ValueError("tag")
        finlen = ctypes.c_int(0)
        if final(ctx, ctypes.byref(out, total), ctypes.byref(finlen)) != 1:
            raise ValueError("auth failed (wrong key or tampered)")
        total += finlen.value
        result = out.raw[:total]
        if encrypt:
            tagbuf = ctypes.create_string_buffer(16)
            if _lib.EVP_CIPHER_CTX_ctrl(ctx, EVP_CTRL_GCM_GET_TAG, 16, tagbuf) != 1: raise ValueError("gettag")
            return result + tagbuf.raw
        return result
    finally:
        _lib.EVP_CIPHER_CTX_free(ctx)

def b64u(data): return base64.urlsafe_b64encode(data).rstrip(b"=").decode()
def unb64u(text): return base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))

def seal(key, obj):
    iv = secrets.token_bytes(12)
    return b64u(iv + _gcm(key, iv, json.dumps(obj).encode(), True))

def open_sealed(key, text):
    raw = unb64u(text.strip())
    return json.loads(_gcm(key, raw[:12], raw[12:-16], False, raw[-16:]))

def _connect_broker():
    """Direct TLS, or via the environment HTTPS proxy (CONNECT tunnel)."""
    proxy = os.environ.get("https_proxy") or os.environ.get("HTTPS_PROXY")
    if not proxy:
        return socket.create_connection(BROKER, timeout=15)
    u = urlparse(proxy)
    raw = socket.create_connection((u.hostname, u.port or 3128), timeout=15)
    auth = ""
    if u.username:
        cred = f"{unquote(u.username)}:{unquote(u.password or '')}".encode()
        auth = "Proxy-Authorization: Basic " + base64.b64encode(cred).decode() + "\r\n"
    raw.sendall(f"CONNECT {BROKER[0]}:{BROKER[1]} HTTP/1.1\r\nHost: {BROKER[0]}:{BROKER[1]}\r\n{auth}\r\n".encode())
    resp = b""
    while b"\r\n\r\n" not in resp:
        chunk = raw.recv(4096)
        if not chunk: raise ConnectionError("proxy closed")
        resp += chunk
    if b" 200" not in resp.split(b"\r\n", 1)[0]:
        raise ConnectionError("proxy CONNECT refused")
    return raw

# --- Minimal MQTT 3.1.1 over TLS (QoS0 pub/sub, like the phone) ---
def _utf(s):
    b = s.encode(); return len(b).to_bytes(2, "big") + b

def _packet(header, body):
    out, n = bytearray([header]), len(body)
    while True:
        d = n % 128; n //= 128
        out.append(d | (128 if n else 0))
        if not n: break
    return bytes(out) + body

class Mqtt:
    def __init__(self, client_id):
        raw = _connect_broker()
        self.sock = ssl.create_default_context().wrap_socket(raw, server_hostname=BROKER[0])
        self.buf = b""
        self.sock.sendall(_packet(0x10, _utf("MQTT") + bytes([4, 0x02, 0, 30]) + _utf(client_id)))
        header, body = self._read_packet(15)
        if header != 0x20 or len(body) < 2 or body[1] != 0:
            raise ConnectionError("broker refused connection")

    def _read_exact(self, n, deadline):
        while len(self.buf) < n:
            self.sock.settimeout(max(0.1, deadline - time.time()))
            chunk = self.sock.recv(65536)
            if not chunk: raise ConnectionError("broker closed")
            self.buf += chunk
        out, self.buf = self.buf[:n], self.buf[n:]
        return out

    def _read_packet(self, timeout):
        deadline = time.time() + timeout
        header = self._read_exact(1, deadline)[0]
        mult, length = 1, 0
        while True:
            digit = self._read_exact(1, deadline)[0]
            length += (digit & 127) * mult; mult *= 128
            if not digit & 128: break
        return header, self._read_exact(length, deadline) if length else b""

    def subscribe(self, topic):
        self.sock.sendall(_packet(0x82, b"\x00\x01" + _utf(topic) + b"\x00"))
        header, _ = self._read_packet(15)
        if header != 0x90: raise ConnectionError("subscribe refused")

    def publish(self, topic, payload):
        self.sock.sendall(_packet(0x30, _utf(topic) + payload.encode()))

    def wait_message(self, timeout):
        deadline = time.time() + timeout
        while time.time() < deadline:
            try:
                header, body = self._read_packet(max(0.1, deadline - time.time()))
            except (socket.timeout, TimeoutError):
                break
            if header & 0xF0 == 0x30 and len(body) >= 2:
                tl = int.from_bytes(body[:2], "big")
                return body[2 + tl:].decode()
        return None

    def ping(self):
        self.sock.sendall(_packet(0xC0, b""))  # PINGREQ, keeps warm connection alive

    def close(self):
        try: self.sock.sendall(_packet(0xE0, b""))
        except OSError: pass
        self.sock.close()

def load_pairing():
    code = os.environ.get("MUSEPIPE_PAIRING", "").strip()
    if not code and CONFIG.exists():
        code = CONFIG.read_text().strip()
    parts = code.split(".")
    if len(parts) != 3 or parts[0] != "mp1" or len(parts[1]) != 32:
        sys.exit("No pairing. In MusePipe enable CLI host, copy pairing code, run: musepipe.py pair")
    return parts[1], unb64u(parts[2])

def send_command(room, key, payload, timeout):
    req_id = secrets.token_hex(6)
    payload = dict(payload, id=req_id)
    mqtt = Mqtt("musepipe-cli-" + secrets.token_hex(4))
    try:
        mqtt.subscribe(f"musepipe/v1/{room}/res")
        mqtt.publish(f"musepipe/v1/{room}/cmd", seal(key, payload))
        deadline = time.time() + timeout
        while time.time() < deadline:
            raw = mqtt.wait_message(deadline - time.time())
            if raw is None: break
            try: res = open_sealed(key, raw)
            except Exception: continue
            if res.get("id") == req_id:
                return res
        return {"ok": False, "result": "timeout: phone offline, CLI host off, or pairing revoked"}
    finally:
        mqtt.close()

def main():
    ap = argparse.ArgumentParser(prog="musepipe", description="MusePipe CLI connector")
    ap.add_argument("--timeout", type=float, default=30)
    ap.add_argument("--screen", choices=["full","short","diff","none"], default=None, help="screen reply size (plan default: diff)")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("pair", help="save pairing code from stdin (0600)")
    sub.add_parser("ping"); sub.add_parser("status"); sub.add_parser("read"); sub.add_parser("map"); sub.add_parser("wake"); sub.add_parser("sleep"); sub.add_parser("apps"); sub.add_parser("daemon", help="persistent connection: one JSON payload per stdin line")
    for name in ("tap", "tap-exact", "long-press", "type", "open", "find", "tap-desc", "open-url"):
        p = sub.add_parser(name); p.add_argument("text")
    p = sub.add_parser("react"); p.add_argument("text"); p.add_argument("emoji")
    p = sub.add_parser("wait-for"); p.add_argument("text"); p.add_argument("--ms", type=int, default=10000)
    for name in ("clear", "enter"):
        sub.add_parser(name)
    p = sub.add_parser("tap-at"); p.add_argument("x", type=float); p.add_argument("y", type=float)
    p = sub.add_parser("swipe")
    for a in ("x1", "y1", "x2", "y2"): p.add_argument(a, type=float)
    for name in ("back", "home", "recents", "notifications", "scroll-down", "scroll-up"):
        sub.add_parser(name)
    p = sub.add_parser("plan", help="JSON array of actions, one roundtrip, e.g. '[{\"action\":\"open\",\"package\":\"com.facebook.orca\"},{\"action\":\"tap_exact\",\"text\":\"Kamla Bro's\"},{\"action\":\"type\",\"text\":\"hi\"},{\"action\":\"tap_exact\",\"text\":\"Send\"}]'")
    p.add_argument("actions"); p.add_argument("--continue", action="store_true", dest="cont", help="keep going after a failed step")
    args = ap.parse_args()

    if args.cmd == "pair":
        code = sys.stdin.read().strip()
        parts = code.split(".")
        if len(parts) != 3 or parts[0] != "mp1":
            sys.exit("Bad pairing code format (expected mp1.<room>.<key>)")
        CONFIG.parent.mkdir(parents=True, exist_ok=True)
        CONFIG.write_text(code + "\n"); CONFIG.chmod(0o600)
        print(json.dumps({"ok": True, "result": f"paired, saved to {CONFIG}"}))
        return

    room, key = load_pairing()
    simple = {"back": "back", "home": "home", "recents": "recents",
              "notifications": "notifications", "scroll-down": "scroll_down",
              "scroll-up": "scroll_up"}
    if args.cmd in ("ping", "status", "read", "map", "wake", "sleep", "apps"):
        payload = {"cmd": args.cmd}
    elif args.cmd == "plan":
        payload = {"cmd": "plan", "actions": json.loads(args.actions), "continue": args.cont}
    elif args.cmd == "tap":
        payload = {"cmd": "action", "action": {"action": "tap", "text": args.text}}
    elif args.cmd == "tap-exact":
        payload = {"cmd": "action", "action": {"action": "tap_exact", "text": args.text}}
    elif args.cmd == "react":
        payload = {"cmd": "action", "action": {"action": "react", "text": args.text, "emoji": args.emoji}}
    elif args.cmd == "long-press":
        payload = {"cmd": "action", "action": {"action": "long_press", "text": args.text}}
    elif args.cmd == "type":
        payload = {"cmd": "action", "action": {"action": "type", "text": args.text}}
    elif args.cmd == "open":
        payload = {"cmd": "action", "action": {"action": "open", "package": args.text}}
    elif args.cmd == "find":
        payload = {"cmd": "action", "action": {"action": "find", "text": args.text}}
    elif args.cmd == "tap-desc":
        payload = {"cmd": "action", "action": {"action": "tap_desc", "text": args.text}}
    elif args.cmd == "open-url":
        payload = {"cmd": "action", "action": {"action": "open_url", "url": args.text}}
    elif args.cmd == "wait-for":
        payload = {"cmd": "action", "action": {"action": "wait_for", "text": args.text, "ms": args.ms}}
    elif args.cmd == "clear":
        payload = {"cmd": "action", "action": {"action": "clear_text"}}
    elif args.cmd == "enter":
        payload = {"cmd": "action", "action": {"action": "press_enter"}}
    elif args.cmd == "tap-at":
        payload = {"cmd": "action", "action": {"action": "tap_at", "x": args.x, "y": args.y}}
    elif args.cmd == "swipe":
        payload = {"cmd": "action", "action": {"action": "swipe", "x1": args.x1, "y1": args.y1, "x2": args.x2, "y2": args.y2}}
    elif args.cmd == "daemon":
        payload = {}
    else:
        payload = {"cmd": "action", "action": {"action": simple[args.cmd]}}
    if args.cmd == "daemon":
        # Warm daemon: one MQTT connection reused for every line, PINGREQ
        # keepalive thread (broker drops idle >45s), fast auto-reconnect
        # (immediate, then 0.5s) so a dropped socket costs ~one connect,
        # not a fresh TLS+subscribe per command.
        import threading
        state = {"mqtt": None}
        def connect():
            m = Mqtt("musepipe-cli-" + secrets.token_hex(4))
            m.subscribe(f"musepipe/v1/{room}/res")
            state["mqtt"] = m
            return m
        def keepalive():
            while True:
                time.sleep(20)
                try:
                    if state["mqtt"]: state["mqtt"].ping()
                except OSError:
                    state["mqtt"] = None
        connect()
        threading.Thread(target=keepalive, daemon=True).start()
        for line in sys.stdin:
            line = line.strip()
            if not line: continue
            t0 = time.time(); req_id = secrets.token_hex(6)
            payload = dict(json.loads(line), id=req_id)
            res = {"ok": False, "result": "timeout"}
            for attempt in range(2):
                try:
                    mqtt = state["mqtt"] or connect()
                    mqtt.publish(f"musepipe/v1/{room}/cmd", seal(key, payload))
                except OSError:
                    state["mqtt"] = None
                    if attempt == 0: continue
                    res = {"ok": False, "result": "broker connection failed"}
                    break
                deadline = time.time() + args.timeout
                while time.time() < deadline:
                    try: raw = mqtt.wait_message(deadline - time.time())
                    except OSError: raw = None; state["mqtt"] = None; break
                    if raw is None: break
                    try: cand = open_sealed(key, raw)
                    except Exception: continue
                    if cand.get("id") == req_id: res = cand; break
                break
            res["latency_ms"] = round((time.time() - t0) * 1000)
            print(json.dumps(res, ensure_ascii=False), flush=True)
        return
    if args.screen: payload["screen"] = args.screen
    t0 = time.time()
    res = send_command(room, key, payload, args.timeout)
    res["latency_ms"] = round((time.time() - t0) * 1000)
    print(json.dumps(res, ensure_ascii=False))
    sys.exit(0 if res.get("ok") else 1)

if __name__ == "__main__":
    main()
