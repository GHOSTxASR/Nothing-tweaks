"""Toggle Nothing OS's built-in "Background Blur Lite" feature (no root needed).

Nothing ships per-device feature bitmasks in the firmware. Feature 150,
NTF_SUPPORT_BACKGROUND_BLUR_LITE, is what the Phone (4a) ("Frogger") uses to get
SystemUI blur on a mid-range GPU. Nothing's system app NothingProxy (runs as the
system user) applies a per-device override mask from its "magic" online-config
entry to persist.sys.config.custom, which the framework XORs into the mask at boot.

This tool writes that override through Nothing's own online-config provider,
keeps any other override bits that are already set, then removes its temporary
config row. The change survives reboots. A reboot is required for it to apply.

usage:
  python nothing_blur.py status
  python nothing_blur.py on  [--reboot]
  python nothing_blur.py off [--reboot]

Needs: adb with USB debugging authorised, Python 3 with the 'cryptography' package.
"""
import base64
import json
import os
import shutil
import subprocess
import sys
import time

from cryptography.hazmat.primitives import padding
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

BLUR_LITE_BIT = 150
PROVIDER = "content://com.nothing.proxy.onlineconfig.provider/magic"
OVERRIDE_PROP = "persist.sys.config.custom"


def find_adb():
    for cand in (shutil.which("adb"), r"D:\Android\platform-tools\adb.exe"):
        if cand and os.path.exists(cand):
            return cand
    sys.exit("adb not found: put platform-tools on PATH")


ADB = find_adb()


def sh(cmd, check=True):
    """Run one command line in the phone's shell and return stdout."""
    r = subprocess.run([ADB, "shell", cmd], capture_output=True, text=True)
    if check and r.returncode != 0:
        sys.exit(f"adb shell failed ({r.returncode}): {cmd}\n{r.stdout}{r.stderr}")
    return r.stdout.strip()


def prop(name):
    return sh(f"getprop {name}")


def aes_key(brand, model, product):
    # com.nothing.utils.NtUtilsImpl.getDefaultKey("")
    s = brand + model + product
    while len(s) <= 16:
        s += brand + model + product
    return s[:16].encode("utf-8")


def encode_config(key, text):
    # inverse of com.nothing.onlineconfig.NtOnlineConfigImpl.b(): Base64(AES/ECB/PKCS5(Base64(json)))
    inner = base64.b64encode(text.encode("utf-8"))
    padder = padding.PKCS7(128).padder()
    padded = padder.update(inner) + padder.finalize()
    enc = Cipher(algorithms.AES(key), modes.ECB()).encryptor()
    return base64.b64encode(enc.update(padded) + enc.finalize()).decode("ascii")


def parse_mask(value):
    v = (value or "").replace("0x", "").replace("L", "").strip()
    return int(v, 16) if v else 0


def fmt_mask(mask):
    return "0x%xL" % mask


def status():
    print(f"device   : {prop('ro.product.model')} ({prop('ro.product.device')}), build {prop('ro.build.display.id')}")
    print(f"{OVERRIDE_PROP} = [{prop(OVERRIDE_PROP)}]")
    on = (parse_mask(prop(OVERRIDE_PROP)) >> BLUR_LITE_BIT) & 1
    print(f"override flips Blur Lite (bit {BLUR_LITE_BIT}): {'yes' if on else 'no'}")
    dump = sh("dumpsys activity service com.android.systemui/.SystemUIService BlurUtils", check=False)
    for line in dump.splitlines():
        if any(k in line for k in ("supportsBlursOnWindows", "isSupportBackgroundBlur", "CROSS_WINDOW_BLUR_SUPPORTED")):
            print("SystemUI :", line.strip())


def apply(enable, reboot):
    if prop("ro.product.brand") != "Nothing":
        sys.exit("This is not a Nothing phone; refusing.")
    device = prop("ro.product.device")
    current = parse_mask(prop(OVERRIDE_PROP))
    wanted = current | (1 << BLUR_LITE_BIT) if enable else current & ~(1 << BLUR_LITE_BIT)
    value = fmt_mask(wanted)

    # NothingProxy looks up "<device>_<incremental>", then "<device>_<nothing version>".
    keys = {f"{device}_{prop('ro.build.version.incremental')}", f"{device}_{prop('ro.nothing.version.id')}"}
    config = json.dumps([{"version": 1, "features": {k: value for k in sorted(keys)}}], separators=(",", ":"))
    key = aes_key(prop("ro.product.brand"), prop("ro.product.system.model"), prop("ro.build.product"))
    payload = encode_config(key, config)

    # The provider's delete() ignores the URI and deletes by selection only, so always pass a WHERE.
    where = "--where \"project_id='magic'\""
    sh(f"content delete --uri {PROVIDER} {where}", check=False)
    sh(f"content insert --uri {PROVIDER} --bind project_id:s:magic --bind config_content:s:{payload}")

    for _ in range(20):
        if parse_mask(prop(OVERRIDE_PROP)) == wanted:
            break
        time.sleep(0.5)
    # Remove the temporary row; the property it set is persistent on its own.
    sh(f"content delete --uri {PROVIDER} {where}", check=False)

    now = prop(OVERRIDE_PROP)
    if parse_mask(now) != wanted:
        sys.exit(f"NothingProxy did not apply the override ({OVERRIDE_PROP} = [{now}]).")
    print(f"{OVERRIDE_PROP} = [{now}]  -> Blur Lite {'ON' if enable else 'OFF'} after reboot")
    if reboot:
        subprocess.run([ADB, "reboot"], check=True)
        print("Rebooting the phone...")
    else:
        print("Reboot the phone to apply (adb reboot).")


def main():
    args = sys.argv[1:]
    if not args or args[0] not in ("status", "on", "off"):
        sys.exit(__doc__)
    if args[0] == "status":
        status()
    else:
        apply(args[0] == "on", "--reboot" in args)


if __name__ == "__main__":
    main()
