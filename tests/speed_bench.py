#!/usr/bin/env python3
"""Latency bench: N separate commands vs 1 plan batch (simulated phone on
real broker, same transport as cli_protocol_test). Measures roundtrips.
Run: python3 tests/speed_bench.py [steps]"""
import importlib.util, secrets, sys, threading, time
from pathlib import Path
spec = importlib.util.spec_from_file_location("musepipe", Path(__file__).parent.parent / "cli/musepipe.py")
mp = importlib.util.module_from_spec(spec); spec.loader.exec_module(mp)
room, key = secrets.token_hex(16), secrets.token_bytes(32)
stop = threading.Event()
def phone():
    mqtt = mp.Mqtt("musepipe-phone-sim-" + secrets.token_hex(3))
    mqtt.subscribe(f"musepipe/v1/{room}/cmd")
    while not stop.is_set():
        raw = mqtt.wait_message(2)
        if raw is None: continue
        try: req = mp.open_sealed(key, raw)
        except Exception: continue
        if req["cmd"] == "plan":
            res = {"id": req["id"], "ok": True, "result": f"plan {len(req['actions'])}/{len(req['actions'])} steps",
                   "steps": [{"i": i, "ok": True, "result": "ok", "ms": 1} for i in range(len(req["actions"]))],
                   "screen": "(no change)"}
        else:
            res = {"id": req["id"], "ok": True, "result": "ok", "screen": "x" * 3000}
        mqtt.publish(f"musepipe/v1/{room}/res", mp.seal(key, res))
threading.Thread(target=phone, daemon=True).start(); time.sleep(2)
n = int(sys.argv[1]) if len(sys.argv) > 1 else 4
t0 = time.time()
for _ in range(n):
    mp.send_command(room, key, {"cmd": "action", "action": {"action": "tap_exact", "text": "Send"}}, 20)
sep = (time.time() - t0) * 1000
t0 = time.time()
res = mp.send_command(room, key, {"cmd": "plan", "screen": "diff",
    "actions": [{"action": "tap_exact", "text": "Send"}] * n}, 20)
plan = (time.time() - t0) * 1000
stop.set()
print(f"steps={n} separate_ms={sep:.0f} plan_batch_ms={plan:.0f} speedup={sep/max(plan,1):.1f}x plan_ok={res.get('ok')}")
