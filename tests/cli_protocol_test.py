#!/usr/bin/env python3
"""CLI <-> simulated phone round-trip on the real EMQX broker.
Wrong key must fail; plaintext must not appear on the wire.
Run: python3 tests/cli_protocol_test.py"""
import importlib.util, secrets, sys, threading
from pathlib import Path

spec = importlib.util.spec_from_file_location(
    "musepipe", Path.home() / "workspace/custom-connectors/custom.musepipe/bin/musepipe.py")
mp = importlib.util.module_from_spec(spec); spec.loader.exec_module(mp)

checks = fails = 0
def check(name, ok):
    global checks, fails
    checks += 1
    if not ok: fails += 1; print("FAIL", name)
    else: print("ok  ", name)

room = secrets.token_hex(16)
key = secrets.token_bytes(32)
wrong = secrets.token_bytes(32)
wire = []

# Crypto unit checks.
sealed = mp.seal(key, {"cmd": "tap", "text": "Settings"})
check("seal/open round-trip", mp.open_sealed(key, sealed)["text"] == "Settings")
try:
    mp.open_sealed(wrong, sealed); check("wrong key cannot decrypt", False)
except Exception:
    check("wrong key cannot decrypt", True)
check("ciphertext hides plaintext", "Settings" not in sealed)

# Simulated phone: subscribes cmd, replies sealed results like CliHost.
stop = threading.Event()
def phone():
    mqtt = mp.Mqtt("musepipe-phone-sim-" + secrets.token_hex(3))
    mqtt.subscribe(f"musepipe/v1/{room}/cmd")
    while not stop.is_set():
        raw = mqtt.wait_message(2)
        if raw is None: continue
        wire.append(raw)
        try: req = mp.open_sealed(key, raw)
        except Exception: continue
        if req["cmd"] == "ping":
            res = {"id": req["id"], "ok": True, "result": "pong", "accessibility": True}
        elif req["cmd"] == "action":
            res = {"id": req["id"], "ok": True,
                   "result": f"did {req['action']['action']}", "screen": "Settings @540,1200"}
        elif req["cmd"] == "plan":
            res = {"id": req["id"], "ok": True, "result": f"plan {len(req['actions'])} steps"}
        else:
            res = {"id": req["id"], "ok": False, "result": "unknown"}
        out = mp.seal(key, res); wire.append(out)
        mqtt.publish(f"musepipe/v1/{room}/res", out)
    mqtt.close()

t = threading.Thread(target=phone, daemon=True); t.start()
import time; time.sleep(2)

res = mp.send_command(room, key, {"cmd": "ping"}, 20)
check("ping round-trip via broker", res.get("result") == "pong" and res.get("accessibility"))
res = mp.send_command(room, key, {"cmd": "action", "action": {"action": "tap", "text": "Settings"}}, 20)
check("tap action round-trip + screen back", res.get("result") == "did tap" and "Settings" in res.get("screen", ""))
res = mp.send_command(room, key, {"cmd": "plan", "actions": [{"action": "home"}, {"action": "read"}]}, 20)
check("plan round-trip", res.get("result") == "plan 2 steps")
wire_before_wrong = list(wire)
res = mp.send_command(room, wrong, {"cmd": "ping"}, 6)
check("wrong-key CLI gets no reply (phone drops it)", res.get("ok") is False)
check("no plaintext on the wire", all("Settings" not in w and "pong" not in w for w in wire))
leaked = 0
for w in wire_before_wrong:
    try: mp.open_sealed(wrong, w); leaked += 1
    except Exception: pass
check("wrong key decrypts nothing on the wire", leaked == 0)

stop.set()
print(f"{checks} checks, {fails} fail")
sys.exit(1 if fails else 0)
