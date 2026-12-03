# Feature switches on other Nothing phones, classified for the Phone (3a)

Every `NTF_*` feature that is **on for at least one other Nothing model in the 3a's firmware but off on the 3a**. Grouped by whether flipping the bit can actually do anything on this hardware.

- **Device:** Nothing Phone (3a) "Asteroids", SoC `SM7635` (volcano, Qualcomm), Nothing OS `C5.0-261106-1007` (Android 17).
- Model codenames: Frogger = 4a, FroggerPro = 4a Pro, Metroid = Phone 3, Pong = Phone 2, Spacewar = Phone 1, Pacman = 2a, PacmanPro = 2a Plus, Tetris = CMF 1, and the other MediaTek budget models.
- **Nothing tested except `essential_voice` (#153) and `blur_lite` (#150).** "Software‑only" means no hardware dependency was found in the code that reads the bit — it is a candidate to try, not a guarantee. Everything is reversible with `nothing_features.py off <name> --reboot`.

Flip one at a time and reboot, so if something misbehaves you know which bit did it.

## A. Software‑only — worth trying

| # | Name | What it gates | On (examples) | Notes |
|---|---|---|---|---|
| 95 | `NTF_ALL_DAY_AOD` | All‑day always‑on display option (Settings + SystemUI). The 3a already has scheduled AOD; this is the always‑on variant. | 4a, 4a Pro, Phone 3, Phone 2, 2a | Best candidate. May cost battery. |
| 148 | `NTF_AUDIO_STEPLESS_VOLUME` | Finer‑grained volume steps (AudioService + Settings + SystemUI). | 4a, 4a Pro, Phone 3 | Likely works. |
| 117 | `NTF_SMART_CELL_WIFI_DATA_SWITCH` | Auto‑switch between Wi‑Fi and mobile data on a poor link (Settings + Wi‑Fi service). | 4a, 4a Pro, Phone 3 | Likely works. |
| 122 | `NTF_NETWORK_LIMIT_APP_NETWORK` | Per‑app network limiting (telephony service). | 4a, 4a Pro, Phone 3 | Likely works. |
| 155 | `NTF_POWER_MONITOR` | Power/battery session monitor (`nt-services` PowerSessionManager). | 4a, 4a Pro | Likely works. |
| 149 | `NTF_DEFAULT_HIDE_VOLTE_ICON` | Hides the VoLTE status‑bar icon by default (SystemUI only). | 4a, 4a Pro | Cosmetic, safe. |
| 40 | `NTF_SCREENRECORDER_LOWER_FPS` | Lower‑FPS option in the screen recorder (SystemUI). | Phone 1 | Cosmetic, safe. |
| 133 | `NTF_SLIDE_CURVE` | System‑wide scroll/overscroll curve tuning (framework `OverScroller` + AMS). | 4a, 4a Pro, Phone 3, 2a | Changes scroll feel everywhere; test before trusting. |
| 123 | `NTF_NETWORK_WIFI_LOW_LATENCY` | Wi‑Fi low‑latency (gaming) mode. | 4a, 4a Pro, Phone 3 | No reader found in scanned apps; may need Wi‑Fi HAL support. |
| 107 | `NTF_AUDIO_SUPER_VOLUME` | Volume boost above normal max (AudioService + Settings). | CMF 2 Pro | May be tuned for a specific speaker; raises distortion. |
| 137 | `NTF_GE_GEN_RING_NOTI` | AI "generative" ringtones/notifications (Telecom + notification service). | 4a, 4a Pro, Phone 3 | Partly ties into Glyph + the AI service; may not fully light up. |

## B. Hardware / firmware‑dependent — won't work without the hardware or 4a blobs

| # | Name | Needs |
|---|---|---|
| 105 | `NTF_ML` | Glyph **Matrix** LED hardware (Phone 3). The 3a's Glyph is a different design. |
| 129 / 134 | `NTF_GEL` / `NTF_GEB` | Glyph Engine variants tied to specific Glyph hardware. |
| 32 | `NTF_SENSOR_BACK_LIGHT_EXTRA_SOURCE` | A rear light sensor fed into the Glyph service. |
| 24 | `NTF_DUAL_LIGHT_SENSOR` | A second (back) ambient‑light sensor. |
| 7 | `NTF_CONN_NFC_MUTUAL_WLC` | Wireless‑charging coil (NFC mutual wireless charging). The 3a has none. |
| 43 | `NTF_DISPLAY_LTPO` | An LTPO panel. |
| 136 | `NTF_DISPLAY_UH_REFRESH` | A higher‑refresh panel (4a Pro). |
| 14 | `NTF_ARCSOFT_FACE_RECOGNITION` | ArcSoft face engine/blobs; the 3a uses a different face‑unlock path. |
| 92 | `NTF_SUPPORT_ESIM_PHYSICAL_SIM_SWITCH` | eSIM + physical‑SIM modem config (Phone 3). |
| 77 | `NTF_NO_FINGERPRINT_IMPROVE` | Fingerprint‑sensor‑specific tuning. |
| 78 | `NTF_APP_PROX_SCREEN_OFF_WAKE_LOCK_DEBOUNCE` | Proximity‑sensor timing tuning. |
| 90 | `NTF_ENHANCED_AUDIO_FOR_AUDIOEFFECT` | Audio‑amp / effect tuning for specific speakers. |
| 11 | `NTF_DYNAMIC_THERMAL_CONFIG` | Device‑specific thermal tables. |
| 25 | `NTF_PRIVACY_ICON_CAMERA_BOKEH` | Camera privacy‑indicator handling for specific sensors. |

**Gallery AI (not a feature bit):** none of it works on the 3a. "Remove passers‑by" and "reduce glare/reflections" need the ArcSoft engines `libaipasserbysegmentation.arcsoft.so`, `libaiphotoeraser.arcsoft.so`, `libflare_reduction.arcsoft.so` plus `/vendor/etc/camera/arc_gii_data*.bin`, none of which ship on the 3a. The brush **Eraser** doesn't work either — the Gallery's LaMa fallback class isn't present in the shipped app, so the Eraser tab never appears. There's no feature bit for any of it. See the main README.

## C. Chipset / identity — do NOT touch

Flipping these makes the OS misidentify the phone and can break core functions.

| # | Name | Why |
|---|---|---|
| 60 | `NTF_MTK` | Declares a MediaTek SoC. The 3a is Qualcomm — this would misroute telephony/factory code. |
| 44 | `NTF_RISCV_VOICE_MODEL` | Picks a voice model for a different chip class. |
| 47, 53, 56, 69, 103, 130 | MTK budget‑phone network/battery/lockscreen flags | On the MediaTek models (2a, CMF 1, Galaxian, Galaga, Contra); depend on that modem/driver stack. |
| 27 | `NTF_BLOCK_BENCHMARK` | Anti‑benchmark‑detection flag, not a user feature. |
| — | `NTF_PJ_*`, `NTF_ASTEROIDS`, `NTF_IND`/`EEA`/`JPN`/`TUR` | Device‑model and region identity bits. |

## How this list was built

For each bit set on another model's mask but not the 3a's, the readers were found by scanning ~45 system components (framework, services, nt‑services, SystemUI, Settings, and the Nothing apps) for both the `"NTF_<name>"` string and the `isSupport([I])` constant‑array call pattern, then reading what each reader does. "No reader found" means none of the *scanned* components check it (a vendor HAL still might).
