# Nothing Phone (3a): unlocking Phone (4a) features

> Giving my mid-range phone the flagship toys Nothing swears it can't have. No root, no Shizuku, no bootloader unlock — just vibes and a gloriously unlocked content provider.

**is this safe??** bruh it's all temporary. every change is one `off --reboot` away from gone, nothing here touches your data / bootloader / warranty, and worst case a feature just doesn't light up and you turn it back off. you'll live.

## fuck the feature gate, we do it our way

Nothing took the 3a and the 4a — basically the same chip, the same software — and decided *you* don't get the good stuff. not because your phone can't. because a spreadsheet said "make them buy the other one." artificial tier flags. a bit set to 0 so you feel the FOMO.

they won't give you the ability? **cool. sit down.** we'll take it ourselves.

the silicon can do it. the OS already *ships* the feature — the code's right there, the switch is right there, they just flipped it off for your model. so we flip it back on. no root, no unlock, no asking permission. just reading what's already on your phone and telling it the truth about what it can do.

your phone. your call. 🖕

Phone: Nothing Phone (3a), `A059` / codename **Asteroids**, Nothing OS build `C5.0-261106-1007` (Android 17), not rooted, bootloader locked.

## Short version

| Feature | Status on this 3a | How |
|---|---|---|
| **Essential Voice** (AI dictation via the Essential Key / keyboard) | **Enabled** | Feature #153 `NTF_ESSENTIAL_VOICE` |
| **Blur Lite** (4a's lightweight SystemUI blur) | **Enabled**, but the shade blur doesn't show on NOS 5.0 (see below) | Feature #150 `NTF_SUPPORT_BACKGROUND_BLUR_LITE` |
| Gallery **AI Eraser / Clean up** (brush to erase) | **Not possible**: the Eraser tab never appears — the 3a has neither the ArcSoft engines nor the LaMa fallback class the Gallery needs | Not a software switch |
| Gallery **remove passers-by**, **reduce glare / reflections** | **Not possible**: needs ArcSoft engine libraries that exist only on the 4a's vendor partition | Not a software switch |

Both enabled features survive reboots. I checked them on the device: SystemUI reports Blur Lite active, Essential Recorder turned on its Essential Voice screens at boot, and the intro screen opens.

## Easiest way: the app (no PC, no root, usually no Shizuku)

no laptop? no problem. **NT Tweaks** does the whole thing on the phone.

1. Download **`NT-Tweaks.apk`** from [Releases](https://github.com/GHOSTxASR/Nothing-tweaks/releases) and install it (allow "install unknown apps" for your browser / file manager when asked).
2. Open it. Each feature has its own **Unlock** / **Lock** button, and its current state is shown as ● UNLOCKED or ○ locked, either *stock* or *changed by app*.
3. Tap what you want, then restart the phone (hold power → Restart). Done.
4. Changed your mind? **Lock** it, or hit **Revert everything (back to stock)**, then restart.

**Shizuku is optional.** That NothingProxy provider (see [Security](#security-yeah-bruh-its-all-temporary)) has no permission, so a normal app can write to it directly. Tested on the 3a, NOS `C5.0-261106-1007`: Lock, Unlock and Revert all worked with no Shizuku at all. Shizuku ([set up through Wireless debugging, no PC](https://shizuku.rikka.app/guide/setup/)) adds:
- a one-tap **Reboot to apply** button, and
- a fallback if a future update stops apps from reading the feature masks. The app tells you when you need it.

Source is in [`android-app/`](android-app), built without Gradle by `android-app/build.sh` (aapt2 → javac → d8 → apksigner). It reads the feature ids from your phone's own `framework.jar` with a tiny built-in DEX reader, exactly like the PC tool does, so a renumbered feature can't flip the wrong bit.

## Easy way: let an AI agent do it

If you use an AI coding agent that can run shell commands and `adb` (e.g. Claude Code, Cursor, Gemini CLI), you don't have to run anything yourself. [`AGENT_PROMPT.md`](AGENT_PROMPT.md) is a self-contained prompt that does the whole job.

1. Enable USB debugging on the phone and plug it in (one time — see step 2 below).
2. Open the agent in this repo's folder.
3. Paste the contents of **`AGENT_PROMPT.md`** and edit the one **Goal** line, e.g. *"turn on Essential Voice and Blur Lite"*.

The agent then detects the phone, reads the feature ids from the phone's own firmware, computes and writes the override through NothingProxy, reboots, and verifies on the device — and can revert the same way.

What you still do by hand (an agent can't touch the phone's screen):
- Enable USB debugging once, and tap **Allow** on the "Allow USB debugging?" prompt (step 2).
- After Essential Voice turns on, tap through its consent / microphone prompt. The agent will tell you when.

The agent needs `adb`, `dexdump` (Android build-tools) and Python with `cryptography` available; if they're missing it will say so, or install them.

## How to use it yourself

No root. You run it from a PC with the phone plugged in over USB.

**1. Get the tools on your PC**
- [Android platform-tools](https://developer.android.com/tools/releases/platform-tools) (gives you `adb`) and the Android build-tools (gives you `dexdump`). Install the SDK, or unzip platform-tools on its own.
- [Python 3](https://www.python.org/downloads/), then: `pip install cryptography`

**2. Turn on USB debugging (one time)**
- Phone **Settings → About phone → Software info**, tap **Build number** 7 times to unlock Developer options.
- **Settings → System → Developer options → USB debugging**: on.
- Plug the phone into the PC. On the phone, tap **Allow** on the "Allow USB debugging?" prompt, and tick **Always allow from this computer** (so the tool can reboot and reconnect).

**3. Get this repo**
```bash
git clone https://github.com/GHOSTxASR/Nothing-tweaks.git
cd Nothing-tweaks
```

**4. Check the phone is connected**
```bash
adb devices
```
You should see your device listed as `device` (not `unauthorized`). If `adb` isn't found, add the platform-tools folder to your PATH, or edit the path near the top of `nothing_features.py`.

**5. See the current state**
```bash
python nothing_features.py status
```
This reads the feature table from your own phone and shows what's on.

**6. Turn a feature on** (it reboots the phone to apply)
```bash
python nothing_features.py on essential_voice --reboot
python nothing_features.py on blur_lite --reboot
```
You can pass several at once: `python nothing_features.py on essential_voice blur_lite --reboot`. Leave off `--reboot` to apply later yourself with `adb reboot`.

**7. After it reboots, use the features**
- **Essential Voice** → **Settings → Intelligence toolkit → Essential Voice** (tap **Try it out** to accept the mic/consent prompt), or hold the Essential Key / tap the voice key on the keyboard.
- **Blur Lite** → on, though the shade blur stays hidden on Nothing OS 5.0 — see [Blur investigation](#blur-investigation).

**8. To undo everything**
```bash
python nothing_features.py off essential_voice blur_lite --reboot
```

> Tip: flip one feature at a time and reboot, so if anything misbehaves you know which bit caused it. Everything is reversible.

## Tool

```
python nothing_features.py status
python nothing_features.py list [filter]
python nothing_features.py on  essential_voice [--reboot]
python nothing_features.py off essential_voice [--reboot]
python nothing_features.py on  blur_lite       [--reboot]
```

A feature can be an alias (`blur_lite`, `essential_voice`), a full `NTF_…` name, or a number. Names are looked up in the phone's own `framework.jar`, so a renumbering in a future update can't flip the wrong bit. Every other override bit is kept. Changes apply after a reboot and persist. `nothing_blur.py` is the older Blur-Lite-only version of the same thing.

You need adb with USB debugging authorised, Python 3 with `cryptography`, and Android build-tools (`dexdump`).

To undo everything: `python nothing_features.py off essential_voice blur_lite --reboot`.

## Essential Voice

- It lives in **Essential Recorder** (`com.nothing.ntessentialrecorder`), which already ships on the 3a. Essential Recorder checks `NTF_ESSENTIAL_VOICE` and enables `EssentialVoiceIntroActivity` / `…SettingsActivity` / `…TutorialActivity` at boot.
- system_server (`nt-services.jar`: `NtEssentialKeyImpl`, `NtEssentialVoiceImpl`) reads the same bit at boot. That enables the Essential Key hold gesture and the keyboard voice button, both of which bind to `com.nothing.ntessentialrecorder/.EssentialVoiceService`.
- No other gate was found. Nothing's `essential_recorder` server config only holds a call-recording country list.
- Transcription runs on Nothing's servers. Whether they accept a 3a hasn't been tested yet; trying it from the intro screen will show.

## Gallery AI Eraser — not available on the 3a

None of the Gallery's AI removal tools work on the 3a, and **none of them is a feature flag** — the gate is missing native code, not a bit.

The Gallery (3.1.5) decides support per algorithm (`ContentRemovalImageProcessor`). The **Eraser** tab appears only if at least one of these is supported, and on the 3a none are:
- `ERASER` (the brush "Clean up"): needs **either** the ArcSoft eraser engine **or** a LaMa inpainting fallback class (`com.nothing.gallery.media.LaMaInpainting`). The 3a has no ArcSoft engine — **and** that LaMa class isn't present in any shipped Gallery build I checked (3.0.0.18 and 3.1.5.1120). Nothing references it only inside a `NoClassDefFoundError` catch, as an optional path they never actually packaged. So the brush eraser never lights up.
- `PASSER_REMOVAL`: needs `libaipasserbysegmentation.arcsoft.so` and `libaiphotoeraser.arcsoft.so`.
- `REFLECTION_REDUCTION`: needs `libflare_reduction.arcsoft.so` or the eyeglass / window reflection engines.

All three JNI shims load those `*.arcsoft.so` engines from the vendor partition, along with models in `/vendor/etc/camera/arc_gii_data*.bin`. None of them are on the 3a's vendor partition, which has 19 other ArcSoft camera libraries.

Building the eraser in ourselves doesn't work either. Bundling the LaMa model + ONNX Runtime into a copy of the Gallery means re-signing and renaming it, and that trips the Gallery's own native integrity check (`verifyProcess` in `libcore.so`), which aborts the app at launch. So as shipped, the 3a has no Gallery AI eraser at all.

The only 4a-specific Gallery feature flag (`NTF_PJ_FRB` / `NTF_PJ_FRP` / `NTF_PJ_COP` with `NTF_IND`) adds an **RCB watermark** to the photo editor. It isn't AI, and it's a device-identity bit, so it was deliberately left alone.

## Other features from other Nothing phones

Every feature that is on for at least one other Nothing model in this firmware but off on the 3a is classified in **[FEATURES.md](FEATURES.md)** — software‑only (worth trying), hardware/firmware‑dependent (won't work without the hardware or vendor blobs), and chipset/identity (must not be touched). Only `essential_voice` and `blur_lite` have actually been tested.

---

# Blur investigation

## How the toggle works (no root)

1. Nothing builds a per-device feature bitmask from `ro.build.nothing.feature.*` props. The firmware carries masks for every Nothing model. Blur Lite (bit 150) is on for Frogger and SuperContra and off for Asteroids.
2. `com.nothing.NtFeaturesUtilsImpl` XORs the bit in `persist.sys.config.custom` into that mask. adb can't write that prop (it's `system_prop`).
3. **NothingProxy** (`com.nothing.proxy`, runs as the system user) writes that prop from its encrypted `"magic"` online-config entry (`MagicController`). The key it looks up is `<device>_<build incremental>`.
4. NothingProxy's config provider (`content://com.nothing.proxy.onlineconfig.provider`) is exported with no permission, and its `insert()` doesn't check the caller. The tool inserts a correctly encrypted config row (AES/ECB, key = first 16 chars of `brand + system model + product`). NothingProxy then sets the prop, and the tool deletes the temporary row.
5. Zygote computes the feature mask at boot, so a reboot is needed.

Feature #150 is read **only by SystemUI**. I scanned framework, services and nt-services, and nothing else checks it.

## Why the shade still doesn't blur

- `ro.surface_flinger.supports_background_blur=0` (read-only, set in `/vendor/build.prop`). SurfaceFlinger and the window manager won't do real window blur (`mBlurEnabled=false`). Changing it requires root.
- Blur Lite works around that. SystemUI blurs a copy of the wallpaper with `RenderEffect` (`NTWallpaperBlurController`). On this build, though, that is only wired into the **legacy** shade path.
- This build runs the new **scene-container SystemUI**. Server-pushed flags force it: `scene_container=true`, `bouncer_ui_revamp=true`, `glanceable_hub_blurred_background=true` (see `device_config list systemui`). In that path:
  - `SceneTransitionBlurViewModel` deliberately ignores the shade overlays (`NotificationsShade`, `QuickSettingsShade`).
  - `WindowRootViewBlurInteractor.requestBlurForShade()` returns `false` when Blur Lite is on.
  - So nothing drives a blur radius while you drag the shade.
- The shell user (and so also Shizuku in non-root mode) can't override those flags. Android rejects it with `Permission denial for flag … allowlist`. No Nothing system app exposes a way to set them either.
- A side bug on this build: after every unlock, `KeyguardStateController.isKeyguardFadingAway` stays `true`. Its clearing paths are legacy-only. That also makes the legacy `shouldApplyShadeBlur()` return false.

If Nothing later wires Blur Lite into the new shade, or Google's server flips those flags, the blur should start working on its own, because the feature bit stays set.

## What would get real shade blur

Root is required (bootloader unlock = **full data wipe**; it also breaks Play Integrity / banking apps and complicates OTAs). With root, a module could either:
- set `ro.surface_flinger.supports_background_blur=1` (resetprop) for real blur like the Phone (3), with Blur Lite turned **off**, because `requestBlurForShade()` refuses Blur Lite; or
- override the SystemUI flags above to bring back the legacy shade, where Blur Lite applies.

Neither has been tried. The GPU/thermal cost of real blur on the 7s Gen 3 is unknown.

## Security? yeah bruh it's all temporary

ok real talk, there IS a genuine hole here: `com.nothing.proxy.onlineconfig.provider` is exported with **no permission and no caller check** on insert/delete. So literally any app you install can flip system feature flags through NothingProxy, or wipe Nothing's whole online-config table (`delete()` goes by selection only). That's... not ideal. 🫠

We only poke our own flags and clean up the temp row after, and everything reverts on `off --reboot`. If you work at Nothing: maybe gate that provider. If you don't: it's fine, probably, it's all temporary anyway.

## Files

- `android-app/` — **NT Tweaks**, the on-phone app (unlock / lock per feature, revert everything, reboot). Build with `android-app/build.sh`.
- `nothing_features.py` — the general on/off/status/list tool for a PC (use this one if you're on a PC).
- `nothing_blur.py` — the older Blur‑Lite‑only version, kept for reference.
- `FEATURES.md` — classification of every feature other Nothing phones have and this 3a doesn't.
- `AGENT_PROMPT.md` — a self‑contained prompt so an AI agent can redo this on another Nothing phone.

Not in this repo: test screenshots (they contained personal notification content) and the per‑device feature cache the tool writes next to itself (`.ntfeatures_cache.json`, git‑ignored).

## Credits

chill — **Claude's on it.** 🤖

The entire teardown — the feature-bitmask math, the AES config format, the NothingProxy route, the whole "wait, it's just a flag?" moment — was reverse-engineered by Claude running in Claude Code, poking a real Phone (3a) over adb until it gave up its secrets. The human supplied the phone, the vibes, and the occasional "do it."

## License

MIT. lmao. do whatever you want with it — just don't come crying when your Glyph starts speaking in tongues. no warranty, no refunds, no feelings. see [LICENSE](LICENSE).
