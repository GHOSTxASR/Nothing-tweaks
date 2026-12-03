# Reusable agent prompt: unlock Nothing OS feature switches (no root)

Paste everything below the line into Claude Code, or any AI agent that can run shell commands and `adb`. The phone must be connected with USB debugging authorised. Edit the **Goal** line first.

The prompt works on its own. If `nothing_features.py` (next to this file) still exists, the agent can reuse it. If not, the method below has enough detail to rebuild it.

---

## Prompt

I want you to work on **my own Nothing phone**, connected to this PC over USB with adb authorised.

**Goal:** `<e.g. "turn on the software features that the Nothing Phone (4a) has and my phone lacks" / "turn on Essential Voice" / "undo all feature overrides">`

You may run adb, pull system files to analyse them, and reboot the phone. Tell me before each reboot. You must NOT, without asking me first:
- unlock the bootloader or do anything that wipes data;
- accept terms or consent screens, or sign in to anything;
- flip device-identity or hardware feature bits (see rules).

At the end, report what is **verified on the device** separately from what is only expected.

### Background: how Nothing OS gates features

1. **Feature bitmask.** Each firmware ships hex bitmasks as read-only props. List them with `adb shell getprop | grep ro.build.nothing.feature`.
   - `ro.build.nothing.feature.base`
   - `ro.build.nothing.feature.diff.device.<ro.product.device>` (one per Nothing model; the firmware contains all of them)
   - `ro.build.nothing.feature.diff.product.<ro.product.name>` (region variants)
   - `ro.build.nothing.feature.diff.plus.<device>` (applied when `ro.boot.pbid` is `pro`)
   - `ro.build.nothing.feature.diff.os.cmf` (applied when `ro.product.os.cmf` is `true`)

   Values look like `0x…L`. Strip `0x` and `L`, then parse as hex.
2. **Effective features**, computed by `com.nothing.NtFeaturesUtilsImpl.<clinit>` in `/system/framework/nt-framework.jar`:
   `base ^ diff.product ^ diff.device ^ persist.sys.config.custom ^ (plus diff if pro) ^ (cmf diff if cmf) ^ persist.custom`.
   So `persist.sys.config.custom` is an **XOR override mask**. Zygote computes the mask once at boot, so **every change needs a full reboot**. Restarting SystemUI is not enough.
3. **Feature names → bit numbers** are the static `int` fields of `com.nothing.NtFeatures` in `/system/framework/framework.jar`. Read them with Android build-tools `dexdump` (no `-d`); each field has a `value`. Do not hard-code ids, because they can change between builds.
4. Apps check features by name through reflection, e.g. `isSupport("NTF_ESSENTIAL_VOICE")`. system_server, SystemUI and Settings may instead pass a constant: `const/16 vX, #int N` → `filled-new-array {vX}, [I` → `invoke-static … com/nothing/NtFeaturesUtils;.isSupport:([I)Z`.
5. **adb cannot write the override directly.** `persist.sys.config.custom` is labelled `system_prop` and `persist.custom` is `default_prop`; SELinux denies both to the shell user.
6. **The way in:** NothingProxy (`com.nothing.proxy`, runs as the **system** user). Its `MagicController` reads the online-config project `"magic"`, takes `features["<ro.product.device>_<ro.build.version.incremental>"]` (falling back to `"<device>_<ro.nothing.version.id>"`), and sets `persist.sys.config.custom` to that string. It ignores empty values.
7. **Config store:** `content://com.nothing.proxy.onlineconfig.provider/<project>`. It's exported with no permission, and `insert` / `delete` don't check the caller (`update` does). The table is `config_table(project_id TEXT PRIMARY KEY, config_content TEXT)`.
   - ⚠️ `delete()` ignores the URI and deletes by selection only. **Always** pass `--where "project_id='magic'"`, or you'll wipe every Nothing config row.
8. **Encoding:** `config_content = Base64( AES/ECB/PKCS5Padding( Base64(json) ) )`.
   - Key: build `s = ro.product.brand + ro.product.system.model + ro.build.product`, keep appending that same string until `len(s) > 16`, then take `s[:16]` (UTF-8).
   - **Check the cipher first** by decrypting an existing row, e.g. `content query --uri content://com.nothing.proxy.onlineconfig.provider/wallpaper_config --projection config_content`. It must decode to a JSON array.
   - Payload JSON: `[{"version":1,"features":{"<device>_<incremental>":"0x<newmask>L","<device>_<nothingversion>":"0x<newmask>L"}}]`.

### Procedure

1. **Identify the phone:** `ro.product.device`, `ro.product.name`, `ro.product.model`, `ro.build.display.id`, `ro.build.version.incremental`, `ro.nothing.version.id`, `ro.build.fingerprint`, and the current `persist.sys.config.custom`.
2. **Build the feature table** from framework.jar. Compute this phone's effective mask, and the mask of every other device listed in the props. Diff them.
3. **Classify each candidate** before touching it. Find every reader:
   - by name: the string `"NTF_<NAME>"` in APKs and JARs;
   - by constant: `isSupport` call sites in framework, services, nt-services, SystemUI and Settings.

   Read what the code does.
   - Skip **identity** bits: `NTF_PJ_*`, codename bits such as `NTF_ASTEROIDS` or `NTF_PACMAN`, and region bits `NTF_IND/EEA/JPN/TUR`.
   - Skip **hardware** bits: display, Glyph type, wireless or reverse charging, fingerprint sensor, camera, modem, vibrator, audio amp and so on.
   - Some features also need vendor libraries or models. Check `/vendor/lib64`, `/vendor/etc` and the app's `System.loadLibrary` / dlopen targets. Example: the Gallery's passer-by and glare tools need `*.arcsoft.so` engines only present on the 4a.
4. **Compute the new override:** for each feature, flip its override bit only if its effective state differs from the target. Keep every other existing override bit.
5. **Write it:**
   ```
   content delete --uri content://com.nothing.proxy.onlineconfig.provider/magic --where "project_id='magic'"
   content insert --uri content://com.nothing.proxy.onlineconfig.provider/magic --bind project_id:s:magic --bind config_content:s:<payload>
   ```
   Poll `getprop persist.sys.config.custom` until it equals the new mask (about 1 s), then run the same `delete --where …` again to remove the temporary row. The property persists by itself. Logcat tag `MagicController` shows activity.
6. **Reboot**, then verify:
   - Fresh-process probe: push a tiny dex that calls `Class.forName("com.nothing.NtFeaturesUtils").getMethod("isSupport", int[].class)` and run it with `CLASSPATH=/data/local/tmp/x.dex app_process /system/bin <Main> <id…>`.
   - Feature-specific dumps, such as `dumpsys activity service com.android.systemui/.SystemUIService BlurUtils`, or `dumpsys package <pkg>` to see enabled components.
   - UI checks.
7. **Revert:** same steps with the bits cleared, then reboot.

### Pitfalls

- Git Bash on Windows rewrites `/system/...` paths. Run `export MSYS_NO_PATHCONV=1` and give local paths as `D:/...`.
- Do not use `setprop persist.custom` / `persist.sys.*`; they are denied. Use the NothingProxy route.
- SystemUI `device_config` flags (`scene_container`, `bouncer_ui_revamp`, …) are **not** writable by shell or non-root Shizuku (allowlist SecurityException).
- `ro.*` props (e.g. `ro.surface_flinger.supports_background_blur`) need root.
- `am crash com.android.systemui` re-locks the phone and doesn't refresh features.
- A bad hex value in the override could crash every process at boot. Validate the payload before writing, and keep adb authorised ("always allow") so you can revert.

### Known results: Nothing Phone (3a) "Asteroids", Nothing OS C5.0-261106-1007 (Android 17), 2026-12-02

- **Essential Voice** (`NTF_ESSENTIAL_VOICE`, #153): works after the override + reboot. Find it under **Settings → Intelligence toolkit → Essential Voice**. Readers: Essential Recorder (`com.nothing.ntessentialrecorder`) and system_server (`NtEssentialKeyImpl`, `NtEssentialVoiceImpl`). Transcription is cloud-based.
- **Blur Lite** (`NTF_SUPPORT_BACKGROUND_BLUR_LITE`, #150): enabled. The notification-shade blur still doesn't appear on Nothing OS 5.0, because the scene-container SystemUI skips Blur Lite for the shade. Fixing that needs root.
- **Gallery AI Eraser:** not available on the 3a, and not a switch. The Eraser tab appears only if the Gallery supports the ArcSoft eraser or a LaMa fallback class, and the 3a has neither — no ArcSoft engines, and the `com.nothing.gallery.media.LaMaInpainting` class isn't present in the shipped Gallery (3.0.0.18 / 3.1.5.1120). Passer-by and glare removal likewise need absent ArcSoft vendor engines. A re-signed modded Gallery that bundles the model trips the app's native integrity check and crashes at launch.
- The classification of the other switches is in `README.md`.
