"""Turn Nothing OS feature flags on or off on your own phone (no root needed).

Nothing ships a feature bitmask per device (ro.build.nothing.feature.*). At boot,
the framework XORs the override mask in persist.sys.config.custom into it.
NothingProxy (a system app) writes that property from its "magic" online-config
entry, and its config provider accepts that entry from adb. This tool:

  1. reads the feature names -> ids from the phone's own framework.jar
     (so a renumbered feature in a future update can't be flipped by mistake),
  2. computes the new override mask, keeping every other override bit,
  3. writes it through NothingProxy and removes its temporary config row.

A reboot is required for changes to take effect (zygote reads the mask at boot).

usage:
  python nothing_features.py status
  python nothing_features.py list [filter]
  python nothing_features.py on  <feature> [<feature> ...] [--reboot]
  python nothing_features.py off <feature> [<feature> ...] [--reboot]

<feature> is an alias (blur_lite, essential_voice), a full name such as
NTF_ESSENTIAL_VOICE, or a number.

Needs: adb with USB debugging authorised, Python 3 with 'cryptography',
and Android build-tools (dexdump) to read the feature table.
"""
import base64
import glob
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile

from cryptography.hazmat.primitives import padding
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

ALIASES = {
    "blur_lite": "NTF_SUPPORT_BACKGROUND_BLUR_LITE",
    "essential_voice": "NTF_ESSENTIAL_VOICE",
}
PROVIDER = "content://com.nothing.proxy.onlineconfig.provider/magic"
OVERRIDE_PROP = "persist.sys.config.custom"
HERE = os.path.dirname(os.path.abspath(__file__))


def find_tool(name, extra):
    for cand in [shutil.which(name)] + extra:
        if cand and os.path.exists(cand):
            return cand
    return None


ADB = find_tool("adb", [r"D:\Android\platform-tools\adb.exe"]) or sys.exit("adb not found")
DEXDUMP = find_tool("dexdump", sorted(glob.glob(r"D:\Android\build-tools\*\dexdump.exe"), reverse=True))


def sh(cmd, check=True):
    r = subprocess.run([ADB, "shell", cmd], capture_output=True, text=True)
    if check and r.returncode != 0:
        sys.exit(f"adb shell failed ({r.returncode}): {cmd}\n{r.stdout}{r.stderr}")
    return r.stdout.strip()


def prop(name):
    return sh(f"getprop {name}")


def parse_mask(value):
    v = (value or "").replace("0x", "").replace("L", "").strip()
    return int(v, 16) if v else 0


def feature_table():
    """name -> id, read from the phone's framework.jar (cached per build fingerprint)."""
    fp = prop("ro.build.fingerprint")
    cache = os.path.join(HERE, ".ntfeatures_cache.json")
    try:
        data = json.load(open(cache, encoding="utf-8"))
        if data.get("fingerprint") == fp:
            return data["features"]
    except (OSError, ValueError):
        pass
    if not DEXDUMP:
        sys.exit("dexdump (Android build-tools) not found; cannot read the feature table safely.")
    with tempfile.TemporaryDirectory() as tmp:
        jar = os.path.join(tmp, "framework.jar")
        subprocess.run([ADB, "pull", "/system/framework/framework.jar", jar], check=True, capture_output=True)
        feats = {}
        with zipfile.ZipFile(jar) as z:
            for name in z.namelist():
                if not re.fullmatch(r"classes\d*\.dex", name):
                    continue
                path = z.extract(name, tmp)
                out = subprocess.run([DEXDUMP, path], capture_output=True, text=True, errors="replace").stdout
                start = out.find("Class descriptor  : 'Lcom/nothing/NtFeatures;'")
                if start < 0:
                    continue
                end = out.find("Class descriptor", start + 10)
                block = out[start:end if end > 0 else None]
                for n, v in re.findall(r"name\s+: '(NTF_[A-Z0-9_]+)'\s+type\s+: 'I'.*?value\s+: (\d+)", block, re.S):
                    feats[n] = int(v)
    if not feats:
        sys.exit("Could not read com.nothing.NtFeatures from framework.jar.")
    json.dump({"fingerprint": fp, "features": feats}, open(cache, "w", encoding="utf-8"), indent=0)
    return feats


def resolve(names, table):
    ids = {}
    for raw in names:
        key = ALIASES.get(raw.lower(), raw)
        if key.isdigit():
            fid = int(key)
            label = next((n for n, i in table.items() if i == fid), f"#{fid}")
        else:
            key = key.upper()
            if not key.startswith("NTF_"):
                key = "NTF_" + key
            if key not in table:
                sys.exit(f"Unknown feature '{raw}'. Try: python nothing_features.py list")
            fid, label = table[key], key
        ids[fid] = label
    return ids


def current_features(table):
    """Effective mask of this phone as the framework computes it (base ^ diffs ^ overrides)."""
    def g(p):
        return parse_mask(prop(p))
    m = g("ro.build.nothing.feature.base")
    m ^= g(f"ro.build.nothing.feature.diff.product.{prop('ro.product.name')}")
    m ^= g(f"ro.build.nothing.feature.diff.device.{prop('ro.product.device')}")
    m ^= g(OVERRIDE_PROP)
    if prop("ro.boot.pbid").lower() == "pro":
        m ^= g(f"ro.build.nothing.feature.diff.plus.{prop('ro.product.device')}")
    if prop("ro.product.os.cmf").lower() == "true":
        m ^= g("ro.build.nothing.feature.diff.os.cmf")
    m ^= g("persist.custom")
    return m


def aes_key():
    brand, model, product = prop("ro.product.brand"), prop("ro.product.system.model"), prop("ro.build.product")
    s = brand + model + product
    while len(s) <= 16:
        s += brand + model + product
    return s[:16].encode("utf-8")


def encode_config(text):
    inner = base64.b64encode(text.encode("utf-8"))
    padder = padding.PKCS7(128).padder()
    padded = padder.update(inner) + padder.finalize()
    enc = Cipher(algorithms.AES(aes_key()), modes.ECB()).encryptor()
    return base64.b64encode(enc.update(padded) + enc.finalize()).decode("ascii")


def write_override(mask):
    device = prop("ro.product.device")
    value = "0x%xL" % mask
    keys = {f"{device}_{prop('ro.build.version.incremental')}", f"{device}_{prop('ro.nothing.version.id')}"}
    config = json.dumps([{"version": 1, "features": {k: value for k in sorted(keys)}}], separators=(",", ":"))
    where = "--where \"project_id='magic'\""  # delete() ignores the URI: never call it without a WHERE
    sh(f"content delete --uri {PROVIDER} {where}", check=False)
    sh(f"content insert --uri {PROVIDER} --bind project_id:s:magic --bind config_content:s:{encode_config(config)}")
    for _ in range(20):
        if parse_mask(prop(OVERRIDE_PROP)) == mask:
            break
        time.sleep(0.5)
    sh(f"content delete --uri {PROVIDER} {where}", check=False)
    now = prop(OVERRIDE_PROP)
    if parse_mask(now) != mask:
        sys.exit(f"NothingProxy did not apply the override ({OVERRIDE_PROP} = [{now}]).")
    return now


def cmd_status(table):
    by_id = {v: k for k, v in table.items()}
    override = parse_mask(prop(OVERRIDE_PROP))
    eff = current_features(table)
    print(f"device  : {prop('ro.product.model')} ({prop('ro.product.device')}), build {prop('ro.build.display.id')}")
    print(f"override: {OVERRIDE_PROP} = [{prop(OVERRIDE_PROP)}]")
    for b in range(override.bit_length()):
        if (override >> b) & 1:
            state = "ON" if (eff >> b) & 1 else "OFF"
            print(f"  flipped #{b:<3} {by_id.get(b, '?'):45s} -> {state} after reboot")
    for alias, name in ALIASES.items():
        fid = table.get(name)
        if fid is not None:
            print(f"  {alias:16s} ({name} #{fid}): {'ON' if (eff >> fid) & 1 else 'OFF'}")


def cmd_toggle(enable, names, reboot, table):
    if prop("ro.product.brand") != "Nothing":
        sys.exit("This is not a Nothing phone; refusing.")
    ids = resolve(names, table)
    override = parse_mask(prop(OVERRIDE_PROP))
    eff = current_features(table)
    new = override
    for fid, label in ids.items():
        is_on = (eff >> fid) & 1
        if bool(is_on) != enable:
            new ^= 1 << fid  # flipping the override bit flips the effective feature
        print(f"{label} (#{fid}): {'ON' if is_on else 'OFF'} -> {'ON' if enable else 'OFF'}")
    if new == override:
        print("Nothing to change.")
        return
    now = write_override(new)
    print(f"{OVERRIDE_PROP} = [{now}]")
    if reboot:
        subprocess.run([ADB, "reboot"], check=True)
        print("Rebooting the phone...")
    else:
        print("Reboot the phone to apply (adb reboot).")


def main():
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    args = [a for a in sys.argv[1:] if a != "--reboot"]
    if not args or args[0] not in ("status", "list", "on", "off"):
        sys.exit(__doc__)
    table = feature_table()
    if args[0] == "status":
        cmd_status(table)
    elif args[0] == "list":
        eff = current_features(table)
        flt = args[1].upper() if len(args) > 1 else ""
        for name, fid in sorted(table.items(), key=lambda kv: kv[1]):
            if flt in name:
                print(f"#{fid:<3} {name:50s} {'ON' if (eff >> fid) & 1 else 'off'}")
    else:
        if len(args) < 2:
            sys.exit("Name at least one feature, e.g. essential_voice")
        cmd_toggle(args[0] == "on", args[1:], "--reboot" in sys.argv, table)


if __name__ == "__main__":
    main()
