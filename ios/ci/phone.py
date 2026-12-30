"""Pick an available iPhone from the active Xcode installation."""
import json
import sys

devices = json.load(sys.stdin)["devices"]
candidates = []
for runtime, group in devices.items():
    if ".iOS-" not in runtime:
        continue
    version = tuple(map(int, runtime.split(".iOS-")[1].split("-")))
    if version[0] < 16:
        continue
    for device in group:
        if device.get("isAvailable") and device["name"].startswith("iPhone"):
            candidates.append((version, "Pro Max" in device["name"], device["name"], device["udid"]))
if not candidates:
    sys.exit("No available iOS 16+ iPhone runtime in the active Xcode")
if "--compact" in sys.argv:
    # Prefer an SE or mini, then a regular device on the newest available runtime.
    def rank(item):
        runtime, _, model, _ = item
        compact = " SE" in model or " mini" in model
        return compact, runtime, model.endswith("e"), "Pro" not in model and "Plus" not in model and "Air" not in model, model
    version, _, name, udid = max(candidates, key=rank)
else:
    version, _, name, udid = max(candidates)
print(name, version, udid, file=sys.stderr)
print(udid)
