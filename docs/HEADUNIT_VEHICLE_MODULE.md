# Head-unit vehicle module — the Q91 (AC8227L) radio as our CAN reader

Owner's idea (verbatim): *"the head unit can read the can bus so we make a module that does the OBD for us."*

Short answer: **the idea is half right and the half that is right is the cheap half.** The Q91 already talks to
the car — but through a **translating canbox** (XINPU / "Jeep Cherokee", UI string `CAN ID 2008004`), not a CAN
controller. The canbox decodes the car's CAN into a small fixed set of **semantic UART frames** and delivers them
to a ROM-level Android service (`canbus_service`, `android.os.ICanbusService`), whose host app re-broadcasts them
for the launcher. That means when we get a shell on the unit (USB device mode → adb) we can most likely read
decoded vehicle signals **with no root at all** — an APK with a broadcast receiver is enough. What we will *not*
get from the canbox is raw CAN, ISO-TP (`0x7DF`/`0x7E8`), UDS, OBD-II PIDs or DTCs: no public evidence exists of
a canbox exposing them, and the framing has no field that can even carry an 11- or 29-bit CAN ID. "OBD" from this
module therefore means **decoded live signals** (RPM, speed, gear, doors, climate, … the XINPU profile's subset).
Real DTCs/PIDs still need an adapter — either the phone's ELM327 path in `CONTRACT_VEHICLE_OBD.md`, or, new idea,
an ELM327/CANable on the head unit's own USB host port (it is a USB host by default).

Status: design + research note, not a Kotlin spec. Verified on device only where marked **[R]**; everything else
is **S** (sourced, link given) or **I** (inferred). Date 2026-12-18.

---

## 1. The unit & what the photos tell us

Thirteen photos of the unit's own screens (owner, 2026-12-17). These are vendor build strings, not AOSP truths.

| Item | Value from the screens | Notes |
|---|---|---|
| Unit / board | **Q91-V2-A5-CPL** | Q91 = `alps 8227L_demo` family (AC8227L, AutoChips/MTK MT8127-derived); XDA has sibling builds `Q91_AHD_00028_V001` and `Q91-A5-CPL` |
| Build | `Q91-V2-A5-CPL_AHD_00033_V001` | the identifier that must match any firmware/image — do **not** flash another Q91 build |
| Android (About Car) | **15.0**, kernel `4.14.116`, build `android-trunk-p0`, security patch ~Feb 1 2000 | vendor-spoofed; real base is almost certainly Android 8.1/9/10 on AC8227L — read `ro.build.version.sdk` **[R]** |
| CAR AUDIO | B10.0.3 | vendor app version |
| DDR / FLASH | 4G / 64G | reported; read `df`/`meminfo` **[R]** |
| **MCU** | **5.8** | head-unit companion MCU; serial protocol to Android unknown (§2.4) |
| **CAN BUS** | **v9.13.0-connect** | vendor canbus app version (siblings: 9.10.0 in [electronics101clt README](https://github.com/electronics101clt/AC8227L-Root-Features), 1.023/2.30.0 on latonita's unit) |
| Canbox profile | **XINPU / Jeep Cherokee / CAN ID 2008004** | from the CAN Set screen; `2008004` = XYAuto `protocol_id`, **not** a CAN arbitration ID (§2.2) |
| CAN Set brand list | Hiword / XBS / BNR / … | same XYAuto/xygala "factory → brand → model" tree |
| Wi-Fi MAC | `00:08:22:38:08:1c` | |
| BT MAC | `7e:39:45:90:00:16` | |
| Serial | `ORZ5WW04G4N71NHU` | use as device id (matches `^[A-Za-z0-9_-]{8,64}$`) |
| LAN | `192.168.10.185`, hostname `android-3d40a7ca0429012e`, MAC `00:08:22:38:08:fc` | **no adb port open yet** — try `:5555` after §3 |
| Engineering Settings | **Parameter Settings V1.0.2**, factory password **8888 works** | items: Color 302, Touch 304, Steering Wheel 306, Knobs 308, Tire Pressure 310, Key Light 312 |
| USB Settings | item **701**: `usb port0/1 protocol usb2.0`, **`usb mode host`**, Engineer mode, USB0/1 DVR Enhancement | the host→device toggle we need for adb (§3) |
| Other items | Debug Touchscreen 703, Touchscreen Test 705, **MCU Information Test 707**, 702 Blue…, 704 Engi… | 707 shows Android↔MCU serial traffic — free sniffing surface |
| Developer mode | item **709**, greyed: *"Developer mode needs to be activated"* | the ROM's dev-mode gate; dead row until unlocked (§3/§4) |
| Login prompts | numeric keypad dialog for some items; a `production` screen wanted a full login | keypad is numeric-only → `adbon` cannot be typed there |

---

## 2. What the head unit actually sees — canbox → UART → Android

### 2.1 The stack (from [latonita/hiworld-custom-canbox](https://github.com/latonita/hiworld-custom-canbox), decompiled; same ROM family)

```
 Jeep CAN (CAN-C 500k powertrain | CAN-IHS ~125k body)   ← the car
        │ raw CAN frames
 ┌──────▼───────────────────────────────────────────────┐
 │ CANBOX  XP / XINPU / "Simple Soft"  (profile: Jeep   │  TRANSLATING GATEWAY
 │         Cherokee 2008004)                            │  semantic command IDs only;
 │  decodes CAN → fixed model-specific UART frames      │  no field fits an 11/29-bit CAN ID
 └──────┬───────────────────────────────────────────────┘
        │ UART, TTL (XINPU framer: sync 55 AA, xp_rx_uart_aa55 = selector 38406)
        ▼
 Head-unit MCU (5.8) ── internal serial ──▶ AC8227L SoC (Android)
        │  framework service: ServiceManager.getService("canbus_service")
        │  → android.os.ICanbusService
        │     setValue(byte[])            = TX to canbox
        │     ICanbusInterface callback  = RX  (ReciveSeraildata(byte[], len))
        ▼
 Canbus host app (com.xygala.canbus on older builds; com.kyhero.car.myhost on 2026 builds)
        │  reads selectors from metazone → Settings.System; DexClassLoader plugin APK
        │  /sdcard/CanBus/plugin/<canId>/<brandId>/P*_*.apk   (per factory/brand)
        ▼
 Plugin (in host process, VirtualAPK): CanbusSerial.RxData framer
        → CanbusService_P.canbusRxCmd() fans frame out to every decoder
        → each decoder: isDataPass(CMD) → parse → sendBroadcast(...)   ← the ONLY public API
        ▼
 Launcher / theme / our vehicle module
```

Key facts from that decompile (Hiworld/Jeep sibling, same pipeline): `canbus_service` owns the serial port, the
host APK owns **no protocol** (it is a loader), all decoding lives in the plugin, plugin APKs are loaded with
`DexClassLoader` (VirtualAPK, no signature check), and every decoder converts a matching frame into a **plain
Android broadcast** — "those broadcasts are the only public API: the Launcher, the theme, and any other app just
`registerReceiver`". Sources: [canbus-data-flow.md](https://github.com/latonita/hiworld-custom-canbox/blob/main/canbus-data-flow.md),
[canbus-architecture.md](https://github.com/latonita/hiworld-custom-canbox/blob/main/docs/canbus-architecture.md).

### 2.2 The xygala / XYAuto layer (ROM props, service, intents)

From [electronics101clt/AC8227L-Root-Features](https://github.com/electronics101clt/AC8227L-Root-Features) (the
canbus section; version 9.10.0 there, our screen says 9.13.0-connect):

| Item | Value |
|---|---|
| Package | `com.xygala.canbus` (legacy app; newer OTA generation is `com.kyhero.car.myhost` + `com.kyhero.car.myplugin`) |
| Service | `canbus_service` (`android.os.ICanbusService`) — ROM framework, owns the UART |
| Props | `canbus_bandrate=19201`, `canbus_ipc=1`, `canbus_radio=0`, `canbus_set_dis=1` |
| Intents | `com.xygala.canbus.START`, `com.xygala.canbus.canbusairconcontral.action`, `com.xygala.set.uninstallCanbus.action` |
| Broadcasts (host/plugin) | `xy.auto.canbus.rxpduses` (`byte[] rxpduses`), `xy.auto.canbus.txpduses`, `send_canbus_data_engine` / `send_canbus_data_current` (`int canbus_send_data`), `xy.auto.canbus.connectionsta` (`bool`), `canbus.intent.action.key` (`byte[] canbus_key`), `xy.auto.canbus.rx_Instantaneous_speed`, `xy.auto.canbus.rx_Average_speed` |
| Debug mirror switch | `am broadcast -a com.xygala.canbus.printdata --ez isStart true` → flips `CanbusSerial.isStart`; every valid frame is then rebroadcast verbatim on `xy.auto.canbus.rxpduses`, every TX frame on `txpduses` |
| Blocked on AC8227L | door broadcast `com.xygala.canbus.doordata` (decoder requires `getMachineType()==3`; AC8227L returns 2), HVAC `canbus.aircon.conrol.rx.action` (static flag never set) |

Caveat: `canbus_bandrate=19201` is **not a baud rate** — in the shared framer switch these numbers are wire-format
selectors (`19201` = `hyudnai_rx_uart`; `38406` = `xp_rx_uart_aa55`; `38403`/`19205` = HiWorld AA55; `38405` =
`xp_rx_uart_fd`). The format actually used is returned by the plugin's `CanbusConfig_P.getBaudRate()`, keyed off
`protocol_id`. All of this is from latonita's decompile of the 2026 generation — **confirm the same names exist on
9.13.0** when the shell lands (§3 probe block).

### 2.3 `CAN ID 2008004` is the protocol_id — decode it

XYAuto builds `protocol_id = canId + %03d(brandId) + %03d(carId)` and mirrors it to `Settings.System` key
`Canset_User` (decompiled in [canbus-data-flow.md §5b](https://github.com/latonita/hiworld-custom-canbox/blob/main/canbus-data-flow.md)).
So the CAN Set screen's "CAN ID" is **not** a CAN bus ID:

| Digits | Field | Meaning on this unit |
|---|---|---|
| `2` | factory (`canbus.can.id`) | **Simple Soft / XP / XINPU** — factory list in [DUDUAUTO wiki](https://wiki.dudu-auto.com/en/%E5%AE%89%E8%A3%85%E6%95%99%E7%A8%8B/%E5%8D%8F%E8%AE%AE%E7%9B%92%E5%B8%B8%E8%A7%81%E9%97%AE%E9%A2%98%E5%8F%8A%E6%8E%92%E6%9F%A5): `【5】XP/XINPU/Simple soft`; latonita's table: `2 = Simple Soft` |
| `008` | brand (`canbus.car.brand.id`) | shown on screen: **Jeep** |
| `004` | model/variant (`canbus.car.id`) | shown on screen: **Cherokee** |

Expected (to verify **[R]**): `settings get system Canset_User` → `2008004`; plugin loads from
`/sdcard/CanBus/plugin/2/8/P*_*.apk` (or `/system/media/CanBus/plugin/2/8/`). Wire framing expected: selector
`38406` → `xp_rx_uart_aa55()` with sync **`55 AA`** (byte order reversed vs Hiworld's `AA 55`), CMD at
`frame[3]`, payload at `frame[4]`, 4 bytes of framing overhead, plus checksum — layout table from latonita's
decompile; **verify against the 2/8 plugin** (the `xp_rx_uart_fd` / 38405 variant is the alternative).
What the box emits is a **fixed curated profile**, just like the Hiworld JPF2 sibling.

### 2.4 What vehicle data a canbox like this exposes

From the sibling Jeep-family analysis ([Hiworld JPF2, same platform family](https://github.com/latonita/hiworld-custom-canbox/blob/main/docs/canbus-architecture.md))
and the stock-vs-custom comparison in its README:

| Signal group | HiWorld JPF2 sibling (verified by decompile) | XINPU/Cherokee 2008004 |
|---|---|---|
| Powertrain | RPM, gear (P/N/R/D), reverse, ACC | expected subset; check plugin JSON |
| Body | doors, steering angle, SWC keys | expected; doors broadcast may be gated on AC8227L (see §2.2) |
| Climate | decoder stripped in Hiworld (no `car_aircon_*.json`) | XINPU usually ships AC UI; check `car_aircon_.json` |
| Misc | voltage, temps, oil pressure (0x32); fuel/tyres/odometer only in latonita's custom box fw | TPMS may be a separate USB/BT module (eng item 310) |
| Not present | raw CAN IDs, CAN-C 500k, ISO-TP/UDS, DTCs, OBD PIDs, fuel/odometer/locks/seatbelts on JPF2 | assume same until proven |

The authoritative signal list is **on the unit**: each plugin APK carries declarative schema files in
`assets/` — `car_set.json` (settings tree), `car_aircon_.json`, `car_key_.json`, `car_trajectory*.json` — parsed
by `com.canbus.json.rx.RxData` (`rxDataType rxLength rxDataIndex rxStartBit rxEndBit txDataType txCmd txParam`).
Pull the plugin, decompile, and the profile's entire vocabulary falls out (§6).

### 2.5 MCU link — which serial node?

`canbus_service` (framework) owns the UART; the decompiled HiWorld doc describes the MCU sending framed bytes up
over UART and the host app never opening the port itself. The exact `/dev` node on this Q91 (likely one of
`/dev/ttyS*` or `/dev/ttyHS*`/`/dev/ttyMT*`) and whether the canbox sits behind the MCU or on a direct SoC UART
is **unknown** — probe with `ls -l /dev/tty* /dev/mcu*`, `dumpsys`, and (root) `ls -l /proc/$(pidof com.xygala.canbus)/fd`.
Zero-tool check: Engineering **707 MCU Information Test** prints Android↔MCU serial traffic; sibling Parameter
Settings builds expose a **107 Protocol Debugging** screen with scrolling canbus data ([zscreenusa MTK 8227L guide](https://zscreenusa.com/settings.html)).

---

## 3. Access ladder & the path we will use

No adb port is open today. The route is the one in the [XDA AC8227L bootloader-unlock tutorial](https://xdaforums.com/t/tutorial-ac8227l-head-units-how-to-unlock-the-bootloader.4156267/):
these units boot in **USB host mode**; switching the factory USB setting to **device** exposes adbd to a PC.

### 3.1 Codes to try (numeric keypad in Parameter Settings / factory screen)

| Code | Opens | Evidence |
|---|---|---|
| **8888** | Factory / Parameter Settings | **works on this unit [R]**; XDA unlock tutorial ("for most units it's 8888, a few 1111") |
| **7890 + current hour** (e.g. `789012` at 12:00) | Developer mode on some AC8227L/TS builds | [XDA eng-mode thread](https://xdaforums.com/t/how-to-access-engineering-mode-for-ac8227l.4592425/); electronics101clt table ("may need +current hour") — one user reports it did nothing on a JCAC build |
| **7788** | Engineering mode (logs/debug) | XDA eng-mode thread; electronics101clt |
| **26959910** | Engineering Test Debugging (power mgmt, hardware tests) | electronics101clt; [zscreenusa](https://zscreenusa.com/settings.html) (708 there) |
| **3368** / **1234** / **1111** / **000000** / **123456** | alternative factory/advanced passwords | electronics101clt; XDA threads; zscreenusa |
| `adbon` (text!) | flips ROM's ADB / Developer Options flag | [cheRoma ENABLING-ADB doc](https://github.com/cheRoma/bmw-idrive-launcher/blob/main/docs/ENABLING-ADB-HCT-HEADUNITS.md); [XDA solved thread](https://xdaforums.com/t/solved-unlocking-developer-options-when-normal-methods-dont-work-android-head-units.4804673/latest) — verified on Microntek/HCT, *may* work on XYAuto |

`adbon` needs a **text** field; the unit's dialog is numeric-only, so try it via a USB keyboard or a settings
search field if one exists — do not assume it is unavailable just because the keypad is numeric.

### 3.2 The path we will use: USB Settings 701 → `usb mode: device` → adb

1. Parameter Settings (8888) → **USB Settings (701)** → **usb mode** → pick **device**.
2. Connect PC to the unit's 4-pin USB cable (the 4-pin one, not the 6-pin; per XDA), `adb devices`.
   - **offline** → toggle host → device again ([XDA tutorial](https://xdaforums.com/t/tutorial-ac8227l-head-units-how-to-unlock-the-bootloader.4156267/)) and/or reboot the unit.
   - **unauthorized** → accept the RSA prompt on the unit (or pre-seed `/data/misc/adb/adb_keys` once writable); some builds need `ro.adb.secure=0`.
   - nothing at all → check `lsusb` on the PC, try the other USB-A port (USB0/1), toggle twice, then try the
     alternates: dev-mode code, `settings put global adb_enabled 1`, or `adbon`.
3. Also check TCP: `nc -zv 192.168.10.185 5555` (and 5037). If adb is alive over Wi-Fi after enabling it,
   `adb connect 192.168.10.185:5555` avoids the cable.
4. Once shell works, enable the Android side from adb (no root):
   `settings put global development_settings_enabled 1`; `settings put global adb_enabled 1`;
   `am start -a android.settings.SETTINGS` (then tap Build 7×) or `am start -n com.android.settings/.DevelopmentSettings`
   ([electronics101clt](https://github.com/electronics101clt/AC8227L-Root-Features); [Podofo AC8227L thread](https://xdaforums.com/t/podofo-jcac10003-android-head-unit-ac8227l-2-64-gb-mcu-jcmm30-info-root-firmware-restoration.4807276/post-90807203)).
5. Toggle **back to host** when done with the cable if you want USB drives/CAN adapters again.

### 3.3 Concrete probe block when the shell lands

```sh
# identity / dev state
getprop | grep -iE 'xy|can|mcu|adb|debug'
for p in ro.build.version.release ro.build.version.sdk ro.build.type ro.debuggable \
         ro.product.model ro.product.device ro.build.flavor ro.build.tags; do echo "$p=$(getprop $p)"; done
uname -a; cat /proc/cmdline; id; which su; su -c id 2>&1

# canbus packages, host + plugin
pm list packages -f | grep -iE 'canbus|xygala|kyhero|car|mcu'
pm path com.xygala.canbus; dumpsys package com.xygala.canbus | head -120
pm path com.kyhero.car.myhost 2>/dev/null; dumpsys package com.kyhero.car.myhost 2>/dev/null | head -120
ls -la /sdcard/CanBus /sdcard/CanBus/plugin /system/media/CanBus 2>/dev/null
find /sdcard/CanBus /system/media/CanBus -maxdepth 4 -type f 2>/dev/null

# serial devices & services
ls -l /dev/ttyS* /dev/ttyHS* /dev/ttyMT* /dev/mcu* 2>/dev/null
service list | grep -iE 'can|mcu'
dumpsys -l | grep -iE 'can|mcu'
dumpsys canbus_service 2>&1 | head -40

# selectors & settings
settings list system | grep -iE 'can|Canset'
settings get system Canset_User
settings get system canbus.can.id; settings get system canbus.car.brand.id; settings get system canbus.car.id
cat /system/build.prop | grep -iE 'can|xy|mcu|adb|debug'

# live traffic
logcat -d | grep -iE 'canbus|xy\.auto|xygala|rxpduses|xp_|canbox' | tail -120
am broadcast -a com.xygala.canbus.printdata --ez isStart true
# sanity-test a consumer path without driving:
am broadcast -a send_canbus_data_engine --ei canbus_send_data 2500
am broadcast -a send_canbus_data_current --ei canbus_send_data 88
```

From the PC: `adb pull "$(adb shell pm path com.xygala.canbus | sed 's/package://')"` and the plugin APK(s);
`adb shell getprop`, `dumpsys package`, `pm list packages -f`, `settings list system` all dumped to a lab folder
as the baseline. `ro.debuggable=1` / `ro.build.tags=test-keys` would mean `adb root` works and much of §4 is moot.

---

## 4. Root options — effort / risk

| # | Option | Effort | Risk | What it buys | What can go wrong |
|---|---|---|---|---|---|
| 1 | **USB device mode + adb shell** (§3.2) | S | **none** | `pm`, `settings`, `am broadcast`, `logcat`, `screencap`, pull APKs; enough for the read-only module + broadcast mirror | nothing; reversible toggle |
| 2 | **Dev-mode activation**: `7890`+hour; **"reset default options"** then retry 709 *(owner: reset-defaults previously helped unlock one of these)*; `7788`/`26959910`; `adbon` | S | low | Developer Options, USB debugging, maybe `adb root` if debug build | menu state resets; `adbon` likely blocked by numeric keypad; some builds block dev options via MTKsettings.apk |
| 3 | **Built-in legacy `su`** — check `which su; su -c id`; old builds accept `su @#zxcvbnmasdfghjklqwertyuiop1234567890,.` ([XDA root tutorial](https://xdaforums.com/t/root-tutorial-for-alps-8227l-demo-looking-for-feedback.4197561)) | S | low if present | root shell without flashing; Confirmed on some 8.x builds, may conflict with Magisk later | a watchdog/other `su` fights Magisk ("Abnormal State"); do not update SU binary blindly |
| 4 | **Bootloader unlock** — `adb reboot bootloader` → `fastboot oem unlock` → confirm **Volume Down** | M | M | fastboot flashing (`fastboot flash boot`, recovery) | Q91 has no physical buttons → XDA method needs a **test point solder jumper** on the board + 4-pin USB + 12 V bench PSU; flashing an LK/locked firmware re-locks; data wipe; bootloop |
| 5 | **SP Flash Tool + Magisk-patched boot.img** — full dump first, patch own boot in Magisk, `Download Only`, **BOOTIMG only**, 4-pin USB cable | M–L | **H** | persistent root + Magisk modules | wrong scatter/preloader or `Format All + Download` = **hard brick**; BROM needs the right driver/cable; no public dump for `Q91-V2-A5-CPL_AHD_00033_V001` — your own backup is mandatory; MCU 5.8 / AHD panel mismatch if cross-flashed |
| 6 | **Pre-rooted firmware / TWRP** | M | **H** | fastest if one exists for exactly this build | Q91 builds differ (`AHD_00028` vs `AHD_00033`, 2/32 vs 4/64, kernel 3.18 vs 4.14) — [XDA B9520B thread warns](https://xdaforums.com/t/firmware-request-b9520b-ac8227l-4gb-64gb-1280x720-kernel-4-14-116-build-9520_00033_v001.4790664) same-name variants are different hardware; TWRP per board is rare |

**Order of attempts:** 1 → 2 (with the reset-defaults retry *before* anything else) → 3 → stop. We only consider
4–6 if Phase 2 proves the read path needs root (it probably does not). Never flash someone else's Q91 image,
never touch preloader/BROM without a full dump, and back up `metazone` (USB export item 304 on sibling builds).

---

## 5. Design of the vehicle module on the head unit

### 5.1 How to reach the data — options

| Option | Mechanism | Root? | Effort | Risk | Verdict |
|---|---|---|---|---|---|
| **A. Xposed/LSPosed hook** (syubridge-style; cf. [chrisuthe/SyuBridge for FYT/SYU](https://github.com/chrisuthe/7870-Projects), [XFytTweaker](https://github.com/hvdwolf/XFytTweaker)) | hook `com.xygala.canbus` host/plugin classes to read decoded state in-process and call send paths | **yes** (Magisk + Xposed; LSPosed on old base uncertain) | L | M | fallback only — brittle per app version, needs the root we probably don't need |
| **B. No-root APK** (recommended) | (B1) runtime `BroadcastReceiver` on `xy.auto.canbus.*` / `send_canbus_data_*` + `am broadcast -a com.xygala.canbus.printdata --ez isStart true` mirror; (B2) bind `canbus_service` via hidden `android.os.ICanbusService` AIDL from the ROM framework (compile AIDL or raw `IBinder.transact`), call `setValue(byte[])` / register RX callback | **no** | M | low | **primary path** — B1 first; B2 if the service is exported/unguarded |
| **C. MCU/canbox serial reader** | open `/dev/ttyS*` under root; the service already owns it → stop/relay it or mirror via `socat`/FIFO; raw `xp_rx_uart_aa55` frames | yes | M–L | M–H (breaks canbus/AC/SWC while stopped) | bench-only raw dump if broadcasts are unusable |
| **D. Canbox firmware / UART emulator** (like [latonita's JPF20L replacement fw](https://github.com/latonita/hiworld-custom-canbox) or [JunsunPSARemote](https://github.com/morcibacsi/JunsunPSARemote) Arduino lib) | reflash the canbox MCU or emulate the box with an ESP32 on the 20-pin UART | no (hardware) | L | H | **out of scope** — research note only |

Recommended: **B1** (pure broadcast receiver, zero root, zero risk) → short **B2** spike (bind test) → A/C only if
proven necessary. Everything below assumes the module is a small APK on the head unit, not a phone feature.

### 5.2 Module shape: a second Conduit "device" on the existing channel

Reuse the phone's device-channel contract unchanged (`docs/CONTRACT_VEHICLE_OBD.md` §4.4; `AGENT.md` "Phone device
channel"; plugin `dashboard/api/device.py`, `device_tool.py` — **no new route, no new auth**). The head-unit APK
is a foreground service with the same long-poll loop as `net/DeviceChannel.kt`:

```
GET  /api/plugins/conduit_push/device/next?device=ORZ5WW04G4N71NHU
        &name=Q91-headunit&model=...&android=...&root=0|1
        &caps=vehicle[,vehicle-raw][,vehicle-write]&wait=25        (37 s call timeout)
POST /api/plugins/conduit_push/device/result   {device, id, result}
honours `stopped` (host POST /device/stop or local Stop); 1→2→…→30 s backoff; re-login on 401/403
```

- **Device id** `ORZ5WW04G4N71NHU` (fallback `Settings.Secure.ANDROID_ID` if it fails the host regex
  `^[A-Za-z0-9_-]{8,64}$`); **name** "Q91 head unit"; **root** from `su -c id` (5 s, cached per loop start).
- **Caps** are the gate: always `vehicle` (Tier 0/1); add `vehicle-raw` only while the frame mirror is on; add
  `vehicle-write` only behind an owner switch (default **off**, never advertised otherwise). The phone keeps its
  own caps; both show up in `GET /device/state` and the audit in `GET /device/ops`.
- **No inbound port required** (head unit and phone share the car hotspot; outbound works through NAT). An
  optional read-only localhost/LAN HTTP `:8765` for lab debugging is nice-to-have, not the product.
- **Module internals:** `CanbusSource` (B1 receiver / B2 binder) → `SignalStore` (name → last value + ts +
  raw `{cmd, payload_hex}`) → `VehicleOps`; `FrameRing` (≤5000 frames / 64 KB) for `vehicle.can_monitor`;
  `VehicleGate` (parked + arm/confirm) for Tier 3; `am broadcast` helper to flip the `printdata` mirror.
- **Signal schema (canonical names):** `rpm`, `speed_kmh`, `gear`, `coolant_c`, `voltage_v`, `steering_deg`,
  `door_fl/fr/rl/rr`, `fuel_pct`, `range_km`, `odometer_km`, `handbrake`, `reverse`, `acc`, `illumination`,
  `tpms_*`, `compass` — every `vehicle.read` row is `{name, ts, value, unit, raw:{cmd,hex}, source:"canbox"}`.
  Anything the 2008004 profile does not emit returns `{supported:false, reason:"not decoded by XINPU/Jeep-Cherokee"}`,
  never a guessed value.

### 5.3 Mapping to the existing `vehicle.*` op table (`CONTRACT_VEHICLE_OBD.md` §4.4)

| Op | Tier | Head-unit behaviour (source: XINPU canbox) |
|---|---|---|
| `vehicle.status` | 0 | **discovery op, always advertised.** `source:"headunit-canbox"`, canbox `XINPU / Jeep Cherokee / protocol_id 2008004`, canbus app version `9.13.0-connect`, `alive` (from `connectionsta`/frames), mirror on/off, decoded snapshot, parked-gate readout (speed, gear), root, bind mode (broadcast|binder) |
| `vehicle.adapters` | 1 | one synthetic entry: `{id:"headunit-can", name:"XINPU canbox (Jeep Cherokee 2008004)", transport:"canbox-uart"}`; no BT/USB scan |
| `vehicle.connect` | 1 | start source + mirror (`printdata isStart true`), bind receiver; `{ok, source:"canbox", protocol:"xinpu/2008004", alive:true}` |
| `vehicle.disconnect` | 1 | stop source, mirror off; keeps last capture |
| `vehicle.pids` | 1 | **capability map of signals**, not OBD PID bitmaps: `{source:"canbox", signals:{rpm:true, speed_kmh:true, …}, obd_bitmaps:null}` |
| `vehicle.read` | 1 | accepts canonical names or hex aliases (`010C`→`rpm`, `010D`→`speed_kmh`, `0105`→`coolant_c`, `012F`→`fuel_pct`, `0142`→`voltage_v`); short stream ≤10 s per contract's `ACTION_WAIT_S=30` rule |
| `vehicle.dtcs` | 1 | `{supported:false, reason:"canbox carries no legislated OBD/UDS DTC service"}` (unless the 2/8 plugin proves otherwise — not expected) |
| `vehicle.clear_dtcs` | — | **never** available from this source |
| `vehicle.can_monitor` | 2 | start/stop/dump of **canbox frames**, not CAN frames: `{ts, dir:"rx"|"tx", cmd:"0x32", payload_hex, frame_hex}` from `rxpduses`/`txpduses`, bounded; response explicitly says `kind:"canbox-uart"` and **contains no 11/29-bit arbitration IDs**. True raw CAN needs a hardware adapter on the car bus |
| `vehicle.arm` / `vehicle.raw` / `vehicle.restore` | 3 | **writes** go to the box as the box's own curated commands (via B2 `ICanbusService.setValue(byte[])`, or the plugin's TX `canbus.intent.action.*` broadcasts once enumerated from the decompiled plugin/JSON `txCmd`). Contract's `id` field is a canbox `cmd`, not a CAN ID — add `kind:"canbox"`. Arm+confirm+60 s TTL, parked gate = decoded `speed_kmh==0` **and** `gear=="P"` (if gear is unavailable, write tier stays off), re-check every N frames, stop+restore on motion/timeout/crash, bench-only until proven |

No new host routes and no new ops needed for v1: `vehicle.status`, `vehicle.connect`, `vehicle.pids`,
`vehicle.read`, `vehicle.can_monitor` cover the read-only module; the plugin's `OPS` enum already has them.

### 5.4 What "OBD" means here, and the hardware fallback

- Through the canbox: **decoded live signals only**. No `01`/`02`/`03`/`07`/`0A`/`09` PIDs, no DTCs, no
  freeze frames, no VIN, no UDS, no raw frames — the box is a translating gateway with a fixed semantic menu and
  must be told its car profile before it says anything (verified structurally for the Hiworld sibling:
  "frames carry a *semantic* command ID, with no field capable of holding an 11- or 29-bit CAN identifier").
  So `vehicle.pids`/`vehicle.dtcs` semantics change: capability map + `supported:false` rather than OBD tables.
- Real OBD-II/DTCs stay on the `CONTRACT_VEHICLE_OBD.md` phone path (ELM327/STN/CANable). **New option:** the
  head unit is a USB **host** by default and has USB-A ports — an ELM327 USB or CANable/gs_usb plugged there lets
  the head-unit APK run the same `ObdTransport`/`Stn`/`CanUsb` controller itself (no phone, no BT), reading real
  PIDs/DTCs and raw CAN. Note USB device mode (for adb) and host mode are mutually exclusive — toggle in item 701.
- Writes / "light show": only as the canbox's fixed curated actions, never generic CAN injection. syubridge-style
  injection only; **never on a driving car**; parked-only gate from decoded speed+gear; bench first; one safe
  demo before any in-car write. Tier 3 caps off by default and audited per frame on both sides.

---

## 6. Phasing & the exact steps when the radio comes to the lab

| Phase | Ship | Needs root? | Effort | Proof |
|---|---|---|---|---|
| **P0 Bench + shell** | 12 V bench PSU, 4-pin USB, device-mode adb, probe block run, APKs pulled, baseline dumped | no | S | `adb devices` shows `ORZ5WW04G4N71NHU`; `settings get system Canset_User` prints `2008004`; package/APK list captured |
| **P1 Read module (no root)** | head-unit APK: broadcast receiver + mirror toggle + long-poll `caps=vehicle`; `status/adapters/connect/pids/read/can_monitor`; signal schema | no | M | Broadcasts seen live while pressing SWC / opening doors / revving (bench or car); `conduit_phone_device` returns `vehicle.status` with source `headunit-canbox` |
| **P2 Bind spike + signal map** | B2 bind test to `canbus_service`; decompile 2/8 plugin JSON for the full profile vocabulary; confirm `xp_rx_uart_aa55` vs `fd` | no | M | A 20-line APK either binds and calls `setValue`/callback or documents the denial; signal table for Cherokee 2008004 checked into the doc |
| **P3 Real OBD (optional)** | ELM327 USB / CANable on the head-unit USB-A host port (or keep the phone path) | no | M–L | Real PIDs/DTCs from the same `vehicle.*` ops with `source:"usb-obd"` |
| **P4 Write tier (bench only, optional)** | enumerate TX intents/`txCmd`s; arm/confirm/restore; parked gate | likely yes for direct `setValue` | L | Bench canbox: arm→confirm→send→observe→restore; motion check aborts; no writes on the car until owner asks |

### Lab checklist (bring the radio inside, bench only)

- [ ] Kit: 12 V ≥2 A bench PSU, 4-pin USB cable, USB-A male-male cable, laptop with `adb`/`fastboot`, USB
  keyboard (for text fields like `adbon`), a hotspot/AP for LAN (`192.168.10.185`), phone for photos.
- [ ] Photograph the back label, the **canbox sticker** (XP/XINPU model/date code), the 20-pin connectors, and
  the current Parameter Settings / CAN Set screens before touching anything.
- [ ] Try access in order: USB Settings 701 → `usb mode: device` → `adb devices` (toggle host→device again if
  offline); then **reset default options** → retry 709; `7890`+current hour; `26959910`; `7788`; `adbon` via USB
  keyboard; check `nc -zv 192.168.10.185 5555`.
- [ ] Run the §3.3 probe block; save output (`getprop`, `dumpsys package`, `pm list packages -f`, `settings list system`, `ls -l /dev/tty*`, `logcat -d`) to a lab folder outside the repo.
- [ ] `am broadcast -a com.xygala.canbus.printdata --ez isStart true`; observe with a 10-line receiver APK on `xy.auto.canbus.rxpduses`; exercise SWC, doors, ignition; log CMD → payload.
- [ ] Pull `com.xygala.canbus` (+ `com.kyhero.*` if present) and every file under `/sdcard/CanBus/plugin` / `/system/media/CanBus`; decompile (`jadx`/`apktool`); read `assets/car_*.json` for the Cherokee profile.
- [ ] 20-line bind test: `ServiceManager.getService("canbus_service")` → `ICanbusService` (compile AIDL from the ROM `framework.jar` or raw transaction); record whether binding succeeds or the permission error.
- [ ] Decide root only after P1/P2 prove the broadcast/binder path insufficient. If root happens: full dump first, never flash preloader/foreign firmware, back up `metazone`.
- [ ] If the canbox is on the bench: power it from a second 12 V supply and use a CAN simulator/harness; **no writes on the car** until P4's bench proof is green.

---

## 7. Unknowns (resolve at the bench, in this order)

1. **Real Android base / SDK** — "15.0" label vs `ro.build.version.sdk`: decides wireless debugging (11+ only), hidden-API behaviour, LSPosed viability.
2. **Does USB device mode expose adb on this Q91 board?** (some 8227L builds have a dead data port or `adbd` compiled out). Is the ROM `userdebug`/`test-keys` (`ro.debuggable=1`)? Does `adbon` work through any reachable text field?
3. **Which canbus host package runs on 9.13.0-connect?** `com.xygala.canbus`, `com.kyhero.car.myhost`, or newer; which plugin file is `plugin/2/8/…`; which framer (expect `38406 xp_rx_uart_aa55`, `55 AA`).
4. **Do the broadcast names / `com.xygala.canbus.printdata` mirror exist and stay unprotected on 9.13.0?** (generation drift: 1.023 / 2.30.0 / 9.10.0 / 9.13.0).
5. **Can an ordinary app bind `canbus_service`?** (SELinux, permission check, hidden-API stubs) — decides B1 vs B2.
6. **What does the XINPU/Jeep-Cherokee 2008004 profile actually emit?** The Hiworld sibling gated speed off for one `protocol_id` (`3009001` broadcast RPM only) — read the JSON + capture before promising gauges.
7. **TPMS / UART node / MCU 5.8** — is eng item 310 the canbox or a separate USB/BT module? Which `/dev/tty*` does `canbus_service` hold, and is the canbox behind the MCU?
8. **Can DTCs/PIDs ever come out of the canbox?** Expected no; real OBD needs the adapter path (§5.4).
9. **Firmware safety** — no public image matches `Q91-V2-A5-CPL_AHD_00033_V001`; MCU 5.8 / AHD panel sub-variant means cross-flash risk is real. Do not flash without a full self-made dump.

**Evidence index:** [electronics101clt/AC8227L-Root-Features](https://github.com/electronics101clt/AC8227L-Root-Features) ·
[latonita/hiworld-custom-canbox](https://github.com/latonita/hiworld-custom-canbox) (`canbus-data-flow.md`, `docs/canbus-architecture.md`) ·
[XDA unlock tutorial](https://xdaforums.com/t/tutorial-ac8227l-head-units-how-to-unlock-the-bootloader.4156267/) · [XDA eng-mode codes](https://xdaforums.com/t/how-to-access-engineering-mode-for-ac8227l.4592425/) ·
[cheRoma ENABLING-ADB](https://github.com/cheRoma/bmw-idrive-launcher/blob/main/docs/ENABLING-ADB-HCT-HEADUNITS.md) · [XDA adbon solved](https://xdaforums.com/t/solved-unlocking-developer-options-when-normal-methods-dont-work-android-head-units.4804673/latest) ·
[Podofo AC8227L root/dump](https://xdaforums.com/t/podofo-jcac10003-android-head-unit-ac8227l-2-64-gb-mcu-jcmm30-info-root-firmware-restoration.4807276/post-90807203) · [XDA legacy su](https://xdaforums.com/t/root-tutorial-for-alps-8227l-demo-looking-for-feedback.4197561) ·
[zscreenusa 8227L settings](https://zscreenusa.com/settings.html) · [DUDUAUTO brand list](https://wiki.dudu-auto.com/en/%E5%AE%89%E8%A3%85%E6%95%99%E7%A8%8B/%E5%8D%8F%E8%AE%AE%E7%9B%92%E5%B8%B8%E8%A7%81%E9%97%AE%E9%A2%98%E5%8F%8A%E6%8E%92%E6%9F%A5) ·
[morcibacsi/JunsunPSARemote](https://github.com/morcibacsi/JunsunPSARemote) · [iscle/MainUI](https://github.com/iscle/MainUI) · [XDA CANbus API](https://xdaforums.com/t/reading-changing-canbus-api-for-new-car.4517195/).

---

## 12. Live findings (measured)

Measured on the radio 2026-12-18 over Wi-Fi adb (`adb -s 192.168.10.185:5555`, same box as USB
`ORZ5WWU4G6N7LNHU`). Root form is **`su 0 <cmd>`** (`su -c` fails with `invalid uid/gid -c`); uid 0
but context `u:r:shell:s0`. Build: Android 8.1 / SDK 27, board `ac8227l`, model `9520`, build
`9520_00033_V001`, `ro.build.tags=test-keys`, `ro.debuggable=1`, `ro.secure=1`, SELinux permissive.
Vendor APKs were pulled to `~/.hermes/cache/scratch/radio/` (not committed) and decompiled with
`apktool`; the test receiver APK was uninstalled afterwards and no radio setting was changed.

### 12.1 Package, service, process — what is actually running

| Item | Measured / decompiled |
|---|---|
| Host package | `com.xygala.canbus` `9.13.0` (versionCode 913, minSdk 23, targetSdk 29), `/vendor/operator/app/CanBus/CanBus.apk`, **sharedUserId `android.uid.system`** (uid 1000), flags DEBUGGABLE. One 6.7 MB `classes.dex` with every protocol in-app (no plugin APK needed for 2008004; only `/sdcard/CanBus/plugin/0/0/P1_301.apk` exists). |
| Process / service | pid **1281**, `:com.xygala.canbus` uid 1000, `ServiceRecord com.xygala.canbus/.CanbusService` (`intent=com.xygala.canbus.START`, **not exported**). `com.xygala.pvcanset` (pid 1298) is the CAN Set / metazone UI (`/system/app/PvCanset/PvCanset.apk`). |
| Framework service | `canbus_service` → `android.os.ICanbusService`, descriptor `android.os.ICanbusService` (both `ICanbusService` and `ICanbusInterface` live in `boot-framework.vdex`). **`system_server` (pid 489) owns the serial ports**: fd 189 → `/dev/ttyMT3`, fd 194 → `/dev/ttyMT2`. The canbus app holds **no tty fd** — only sockets/binder. |
| AIDL surface (from app smali, transaction names) | `ICanbusService`: `setCanbusInterface(ICanbusInterface)`, `removeCanbusInterface(ICanbusInterface)`, `setValue(byte[]):int`, `setBCS(int)`. `ICanbusInterface`: `onResult(byte[], int)`. The app registers in `CanbusService.registerSystemCanbusServer()`; static `Canbus_aidl_flag = registerSystemCanbusServer()`. |
| Selection storage | **No `Canset_User` key on this build** (old-build assumption). `settings get system canbus_str` = `XINPU-Jeep Cherokee--V9.13.0--disconnect` — a display string written by `ToolClass.WirteStrCan`; the actual protocol id is read by `ToolClass.getPvCansetValue()` from the **METAZONE** reserved block (`AtcMetazone.readreserved`, partition `/dev/block/mmcblk0p15`, header `metazone`), cached in `CanbusService.mCanbusUser`. UI id `2008004` = `0x1ea3c4` = `CanbusUser.Xp_Jeep_Cherokee`; the big dispatch switch in `CanbusService` maps `0x1ea3c4 → xpCherokeeDis()`. |
| Settings snapshot | `canbus_back_off=0 canbus_bandrate=38400 canbus_ipc=1 canbus_radio=0 canbus_set_dis=1 canbus_str=XINPU-Jeep Cherokee--V9.13.0--disconnect xy_canbus_gone_airconstatus=0 shexangshow=0 xyauto_copycanbus_resume=3`. |
| Package extras | `com.example.tmedia` (`/system/app/CopyCanbus/CopyCanbus.apk`) only copies `/system/media/CanBus` → `/mnt/vendor/protect_f/CanBus`; `/system/etc/canbus_version_history.xml` is the app changelog (`9.13.0` is newer than `1.023`). |

### 12.2 Wire framer on 9.13.0 (corrects §2.1/§2.3 guess)

`CanbusSerial.ReInit`/`RxData` choose the parser with `ToolClass.getBaudrate(mCanbusUser)`. `0x1ea3c4`
is **not** in `getBaudrate`'s sparse-switch, so it falls through to the default **`0x9600`** (38400 —
matches `canbus_bandrate=38400`) and runs **`canbox_rx_uart()`**, *not* `xp_rx_uart_aa55` (`0x9606`):

```
2E | b1 | len | payload... | checksum
sync 0x2e, header byte (seeds the running sum), length byte, payload bytes, then one checksum byte
equal to the complement (~sum & 0xff) of the accumulated bytes.
On valid frame: DataUtils.onData(1, frame) → CanbusService$3$1.onData:
  pduses = frame; debug popup mirror; canbusRxCmd()
```

`canbusRxCmd()` first calls `sendPduses(pduses)` and only then dispatches to the generic decoders
(Door/Aircon/Key/Radar/…) and the profile method `xpCherokeeDis()`. For `0x1ea3c4`, `xpCherokeeDis`
only handles data-type `byte[1]` = `"40"` (vehicle settings UI → `XpCherokeeCarset`), `"42"` (CD status →
`XinpuZygCd`), `"17"` (sound settings → `XpCherokeeSoundSet`). The `CanbusAircon` Cherokee branch
(`:sswitch_7c`) handles `byte[1]==0x21` AC frames and stores the frame hex in SharedPreferences
`CanbusAircon` key `aircondata` (prefs file currently absent until a frame arrives). There is **no
speed/RPM broadcast path in the Cherokee profile** in this ROM.

### 12.3 Read paths — what a plain APK can use (no root)

| # | Path | Mechanism / payload | Status |
|---|---|---|---|
| **R1** | **Broadcast `xy.auto.canbus.RX_DATA_CON`** | `sendPduses(pduses)` in `CanbusService` sends an **unprotected** broadcast on **every valid frame**: extra `byte[] KEY_RXDATA` = raw frame (including `0x2e` sync + checksum). Emitted *before* any decoder in `canbusRxCmd()`. | **Primary read path.** Register a runtime `BroadcastReceiver` (Android 8.1 blocks implicit manifest receivers; runtime works). No permission, no root, no switch to flip. |
| R2 | Decoded broadcasts (brand/profile dependent) | `xy.auto.canbus.RX_AIR_CON` (`byte[] KEY_DATA`, `int KEY_USER`), `xy.auto.canbus.RX_OUTTEMP_CON` (`String KEY_OUTTEMPDATA`), `action.canbus.send.outtemp` (`int temp_val`), `xy.auto.canbus.RX_BACKORBIT_CON` / `RX_BACKRADAR_CON` (`KEY_BACKORBITDATA`/`KEY_BACKRARDATA`), `canbus.intent.action.key` (`byte[] canbus_key`), `canbus.intent.action.cmd` (`byte[] mcu_cmd`), `canbus.intent.action.canbus.info`. All plain `sendBroadcast` (no permission). | Useful supplements (keys, ambient temp, AC if emitted); **not yet proven emitted for 2008004** without a canbox. |
| R3 | `action.mcukey.set` (`byte[] mcu_key`) | App→MCU key/volume write mirror (e.g. `SendToMcuMute`); observed in logcat `ContextImpl` warnings when volume changes. | Confirms the app's outbound broadcasts are plain and observable; not vehicle data. |
| R4 | `canbus_service` binder | Normal app **can obtain** `ServiceManager.getService("canbus_service")` via reflection (binder descriptor verified). But the interface only exposes **write/register** calls (`setValue`, `setCanbusInterface`, …); there is no read method. Calling `setCanbusInterface` would replace the host app's callback — do **not** do this in the vehicle module. | Reachable but not a read path. |
| R5 | Root-only / avoid | `su 0` inspect `/data/data/com.xygala.canbus` (empty `shared_prefs` today), METAZONE partition, or `/dev/ttyMT2|3` (held by `system_server`; opening would compete with the service). | Not needed for reads. |
| X | Old routes that **do not exist** on 9.13.0 | `com.xygala.canbus.printdata` broadcast and `xy.auto.canbus.rxpduses`/`txpduses` strings are **absent** from CanBus.apk; the earlier `printdata` no-op is explained. `canbus.intent.action.msg` with `byte[] canbus_data` is received (logs `eee: action===canbus.intent.action.msg`) but only calls `canbusRxCmd()` when `Canbus_aidl_flag == false`; on this unit the flag is **true** (AIDL registration succeeded), so broadcast-injected frames are ignored for decode. `canbus.intent.action.send.data` (`canbus_send_data`) is the TX-side fallback only. | Do not rely on these. |

### 12.4 Live demonstration (recorded on device)

A throwaway APK (`com.example.canprobe`, uid 10073, targetSdk 27; not committed, uninstalled after)
registered a runtime receiver for R1/R2/R3 and exposed test broadcast commands. Output (logcat tag
`CANPROBE`):

```
# settings get system canbus_str
XINPU-Jeep Cherokee--V9.13.0--disconnect          # no canbox frames: logcat has zero sendPduses
# adb install -r canprobe.apk; am broadcast --include-stopped-packages -a com.example.canprobe.ARM -p com.example.canprobe
CANPROBE: CMD com.example.canprobe.ARM
CANPROBE: ARMED actions=15
# am broadcast -a com.example.canprobe.BINDER -p com.example.canprobe
CANPROBE: canbus_service binder=android.os.BinderProxy@60bc569 descriptor=android.os.ICanbusService
# am broadcast -a com.example.canprobe.RAW -p com.example.canprobe --es hex 2e99000000000000
CANPROBE: sent RX_DATA_CON KEY_RXDATA=2e99000000000000
CANPROBE: RX action=xy.auto.canbus.RX_DATA_CON KEY_RXDATA=[2e99000000000000]
# am broadcast -a com.example.canprobe.INJECT -p com.example.canprobe --es hex 2e99000000000000000000000000000000000000
CANPROBE: injected canbus.intent.action.msg canbus_data=2e99...
1281 1281 E eee: action===canbus.intent.action.msg     # received, but NO RX_DATA_CON followed
```

Reads: (a) RX_DATA_CON is receivable by an ordinary app (round-trip via our own broadcast proved the
receiver + payload type; the canbus app emits the same action from `sendPduses` on every AIDL-delivered
frame); (b) binder reachable but write-only; (c) injection via `msg` is gated off by the active AIDL
flag; (d) **no canbox traffic is arriving on the bench right now** (`--disconnect`, no `sendPduses` in
logcat, pids unchanged 1281/1298, settings untouched). `dumpsys activity broadcasts` showed no stock
receiver registered for `RX_DATA_CON`/`RX_AIR_CON` etc. while our test app was the only listener.

### 12.5 Design note — the module is a plain, rootless APK

- **Ship a normal APK (no root).** `CanbusSource` = foreground service with a **runtime**
  `BroadcastReceiver` on `xy.auto.canbus.RX_DATA_CON` (+ `RX_AIR_CON`, `RX_OUTTEMP_CON`,
  `canbus.intent.action.key`, `canbus.intent.action.cmd`); foreground service keeps the process alive
  under Android 8 background limits. Parse `KEY_RXDATA` with the `canbox_rx_uart` layout
  (`2e len … checksum`), then map `byte[1]` data-type → canonical signal (`pduses` already contains the
  full frame). No `printdata` switch, no binder, no root.
- **Fallback / write tier:** `ICanbusService.setValue(byte[])` is the real TX path when AIDL is active
  (confirmed the app uses it: `getAidlEnable()==true`), but registering our own `ICanbusInterface`
  would displace `com.xygala.canbus`'s callback — keep this behind the arm/confirm Tier-3 gate and
  only on a bench, never in the read path. `canbus.intent.action.send.data` is only the non-AIDL
  fallback. `vehicle.pids` becomes a capability map, `vehicle.dtcs` stays `supported:false`.
- **Channel:** unchanged `/device/next` long-poll with `caps=vehicle` (see §5.2/5.3); each
  `vehicle.read` row is `{name, ts, value, unit, raw:{type:"0x21", frame_hex}, source:"headunit-canbox"}`.
  `vehicle.status` reports `app=com.xygala.canbus 9.13.0`, `protocol_id=2008004`, `profile="XINPU-Jeep
  Cherokee"`, `connected` from `canbus_str` suffix / first frame, `alive` from frame age.
- **Do not advertise unsupported signals.** The 2008004 profile as decompiled only decodes settings/CD/
  sound and AC frames; raw-frame capture is what will tell us whether speed/RPM/doors exist at all.

### 12.6 Still unknown / next step

1. **Attach the canbox** (12 V bench or in-car) so `pduses` actually flows: with the radio as-is there
   are zero frames. Then run the tiny R1 receiver (or the vehicle APK) and log every `KEY_RXDATA` frame
   + `canbus.intent.action.key`/`RX_*` broadcasts while exercising SWC, AC, lights, ignition.
2. Map `byte[1]` types of the captured frames to payloads using `xpCherokeeDis` + `CanbusAircon`'s
   Cherokee case (`byte[1]==0x21`); build the canonical signal table from real captures, not guesses.
3. Confirm the exact reason no stock UI consumes `RX_DATA_CON` on this ROM (probably legacy); harmless
   for us — we become the first consumer. Check whether `xpCherokeeDis` or `CanbusAircon` ever populates
   the `CanbusAircon` SharedPreferences/Settings-derived state we can also read under root.
4. If a pure-APK read path is ever insufficient (e.g. we need TX), test `ICanbusInterface` registration
   only on a bench with a way to trigger the host app to re-register (not done in this read-only pass).
### 12.7 Live in-car frames + door decode (measured 2026-12-18, car running, Jeep Cherokee)

With the radio back in the car the canbox started delivering **event-driven** frames on
`RX_DATA_CON` (nothing at all on the ttyMT2/3 UARTs while parked — the framework's
`com.mediatek.server.CanbusMonitor` in `mediatek-services.vdex` owns the serial; the app just gets
`onResult` → `canbusRxCmd()` → `sendPduses()`). Opening the driver's door produced:

```
03:07:34  2e 24 02 01 00 d8      doors closed
03:07:38  2e 24 02 41 00 98      driver door opened  (payload[0] 0x01 -> 0x41)
03:07:51  2e 24 02 01 00 d8
03:08:20  2e 24 02 41 00 98
03:08:30  2e 24 02 01 00 d8
```

`byte[1]=0x24` = doors, len 2 (`payload[0]`, `payload[1]` unused, checksum). Decode from
`CanbusDoor.RxData` (sparse-switch `0x1ea3c4 -> :sswitch_3c`) → `CanbusDoor.RxData_Door(int)`:

| frame `payload[0]` bit | `RxData_Door` bit | view field | meaning |
|---|---|---|---|
| 0x40 | 0x80 | `v_doorfl` | front-left door |
| 0x80 | 0x40 | `v_doorfr` | front-right door |
| 0x10 | 0x20 | `v_doorrl` | rear-left door |
| 0x20 | 0x10 | `v_doorrr` | rear-right door |
| 0x08 | 0x08 | `v_doorb`  | back |
| 0x04 | 0x04 | `v_doofb` | back 2 (`v_doofb` in the vendor layout) |

`payload[0] & 0xfc` is the door nibble; bit 0 (`0x01`) is set in every door frame seen and the
vendor code ignores it. Driver door open → `0x41` → FL only (`doors=FL`).

Module: `CanSignals` decodes type `0x24` into `doors=<FL,FR,RL,RR,BACK,BACK2|none> (0xNN)`;
`CanState.readText()` appends a `doors=… (0x41, 12s ago)` line once a door frame is seen;
`canbox_connected` now follows only the `canbus_str` suffix (frames are event-driven, so frame age
is reported separately by `last_frame_age_s`). Unit tests: `CanSignalsTest` (closed/FL/all bits).

5. Protocol-id byte offsets inside METAZONE (`[1]`, `[0x144]`, `[2]` per `getPvCansetValue`) were read
   from decompile, not from a live `readreserved` dump — verify if we ever need to parse/metadata-edit
   the CAN Set state programmatically.
