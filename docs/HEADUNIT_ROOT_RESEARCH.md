# Full (Magisk) root on the Q91 / AC8227L head unit — feasibility & runbook

Question: **the radio already has a vendor `su`. Is a proper Magisk-style root doable on this Q91/AC8227L,
and how would we do it?**

Short answer: **yes, technically doable, and the boot image is a clean, standard Android 8.1 boot image
that Magisk can patch.** The only real gate is getting a *modified* boot image onto the `BOOTIMG` partition
(either unlock the bootloader and `fastboot flash`, or flash `BOOTIMG` only via SP Flash Tool in download
mode). The radio is 32-bit-only (`armeabi-v7a`), so Magisk works as a root manager + systemless module
host, but 64-bit-only extras (most Zygisk forks, Shamiko-class hiders) are out and Zygisk/LSPosed are
plausible-but-unproven here.

Status: research + **read-only** probe of the radio, 2026-12-18. No reboot, no flash, no `setprop`.
Markers as in `HEADUNIT_VEHICLE_MODULE.md`: **[R]** measured on this radio now, **[S]** sourced (link in §8),
**[I]** inferred. Scratch dumps live in `~/.hermes/cache/scratch/radio/` — **not in git** (vendor firmware;
`NVRAM`/`PRO_INFO`/`PROTECT_*` are unit-unique, never publish or reuse on another unit).

---

## 1. The radio as measured (root-up-now state)

| Item | Value | Source |
|---|---|---|
| Unit / board | Q91-V2-A5-CPL, `ro.product.model 9520`, `ro.product.device 8227L_demo`, `ro.board.platform ac8227l` | [R] |
| Build | `Q91-V2-A5-CPL_AHD_00033_V001`, incremental `1758251899`, `ro.build.id O11019`, tags `test-keys`, type `user` | [R] |
| Android | **SDK 27 = 8.1 Oreo** (`ro.build.version.release` lies "10.0"); security patch 2020-02-01; Treble `true`, non-SAR (`ro.build.system_root_image` empty), no dynamic partitions | [R] |
| CPU | 4× ARMv7 (`Cortex-A7`, `armv7l`), **`ro.product.cpu.abilist = armeabi-v7a,armeabi` — 32-bit only, no arm64** | [R] |
| Kernel | **`3.18.79`** `#1 SMP PREEMPT Fri Sep 19 11:25:20 CST 2025`, gcc 6.3.1 build, 4 GB RAM | [R] (note: the task brief said 4.14.116 — `uname -a` on the radio says 3.18.79; the About screen's 4.14.116 is cosmetic) |
| Security state | SELinux **permissive** (`androidboot.selinux=permissive`), `ro.debuggable=1`, `ro.secure=1`, `ro.adb.secure=1`, `ro.boot.veritymode=disabled`, `ro.boot.verifiedbootstate=green`, no `ro.boot.flash.locked`, `sys.oem_unlock_allowed=0` | [R] |
| Root now | `/system/xbin/su` `-rwsr-x--- root shell u:object_r:su_exec:s0`, 16 264 B, ELF32 ARM; AOSP debug `su`, **exec only by shell group**, takes `su 0 <cmd>` / bare `su`, **rejects `-c`** (`su: invalid uid/gid '-c'`), no prompt, no policy DB, no manager | [R] |
| effect | `su 0 id` → `uid=0 … context=u:r:shell:s0` (it does not change SELinux context; permissive so it does not matter) | [R] |
| Bootloader | `LK` partition contains MTK LK with **fastboot**: strings include `fastboot`, `flashing unlock`, `flashing lock`, `flashing get_unlock_ability`, `oem unlock`, `oem lock`, `oem reboot-recovery`, `oem dump_emmc`, "If you unlock the bootloader,you will be able to install custom operating", "Orange State", "boot state: orange/green/red/yellow", "Press the Volume UP/Down buttons to select Yes or No", "No (Volume Down):Do not unlock bootloader.", and lock enforcement messages `download for partition '%s' is not allowed` / `flash preloader is not permitted` | [R] |
| `SECCFG` (p5) | 128 KiB, **all zero bytes** — no `AND_SECCFG_v` header present (LK looks for that magic). Lock-state storage is therefore not a conventional populated seccfg on this build; treat lock state as "unknown until queried in fastboot" | [R] |
| `MISC` (p13) | 512 KiB, all zero — no bootloader command pending / no recovery flag set | [R] |
| Preloader | `mmcblk0boot0` exists, 4 MiB, `force_ro=1` (kernel write-protected) | [R] |
| system/vendor | `/system` and `/vendor` mounted `ro`, ext4, **no dm-verity flags** in `/vendor/etc/fstab.ac8227l`; `/data` `encryptable=footer` | [R] |

**`BOOTIMG` (p10) = `mmcblk0p10`, 16 MiB, GPT offset 45 088 768.** Boot dump + parse below (§3).

### Partition table (GPT, read from the radio; useful as the SP-Flash scatter source)

GPT is at LBA 1, 24 entries; names match `/dev/block/platform/soc/11230000.mmc/by-name/*` [R]:

| # | Name | Size | Start byte | Contents / notes |
|---|---|---|---|---|
| 1 | PRO_INFO | 3 MiB | 524 288 | unit-unique ⚠ |
| 2 | NVRAM | 5 MiB | 3 670 016 | Wi-Fi/BT MAC, calibration, unit-unique ⚠ |
| 3 | PROTECT_F | 10 MiB | 8 912 896 | NVRAM backup ⚠ |
| 4 | PROTECT_S | 10 MiB | 19 398 656 | NVRAM backup ⚠ |
| 5 | SECCFG | 128 KiB | 29 884 416 | lock state (all zeros, see above) |
| 6 | LK | 384 KiB | 30 015 488 | bootloader / fastboot — **do not flash** |
| 7 | TEE1 | 5 MiB | 30 408 704 | TEE |
| 8 | TEE2 | 5 MiB | 35 651 584 | TEE backup |
| 9 | ARM2 | 4 MiB | 40 894 464 | secondary MCU firmware (reverse cam etc.) |
| 10 | **BOOTIMG** | 16 MiB | **45 088 768** | **kernel + ramdisk — Magisk target** |
| 11 | RECOVERY | 16 MiB | 61 865 984 | stock recovery (same kernel as boot, bigger ramdisk) |
| 12 | SEC_RO | 6 MiB | 78 643 200 | secure ro |
| 13 | MISC | 512 KiB | 84 934 656 | boot control |
| 14 | LOGO | 3 MiB | 85 458 944 | boot logo |
| 15 | METAZONE | 1 MiB | 88 604 672 | |
| 16 | ODMDTBO | 512 KiB | 89 653 248 | dtbo overlay |
| 17 | VENDOR | 512 MiB | 90 177 536 | HALs/drivers |
| 18 | EXPDB | 10 MiB | 627 048 448 | crash dumps |
| 19 | KB | 1 MiB | 637 534 208 | |
| 20 | DKB | 1 MiB | 638 582 784 | |
| 21 | FRP | 1 MiB | 639 631 360 | factory reset protection |
| 22 | ANDROID | 3 GiB | 640 679 936 | `/system` |
| 23 | CACHE | 256 MiB | 3 861 905 408 | |
| 24 | userdata | 54.4 GiB | 4 130 340 864 | `/data` |

Critical partitions for backup (p1–p16, p21) total ~90 MiB; `/system` (p22) is 3 GiB. LK, preloader, NVRAM,
PRO_INFO, SEC_RO are **never** part of a Magisk attempt — an untouched preloader + LK is what guarantees
SP Flash Tool / BROM recovery stays available.

---

## 2. What Magisk would add over the vendor `su` — and what it cannot do here

Already have: uid 0 from adb. Missing:

| Magisk gives | Why it matters on this radio |
|---|---|
| **MagiskSU + Manager policy** (per-app grant/deny, `su -c`, logging) | vendor `su` is shell-group-only — no app can call it; a Magisk module or system app that needs root (our conduit service, a terminal, Tasker-style tools) gets no root at all today |
| **Systemless module host** (`/data/adb/modules`, magic mount) | add/replace files in `/system` without touching the read-only ANDROID partition — the only practical mod path given the vendor's "modify /system → wipes data" protection ([S] XDA 8227L threads, sandrrei repo §7b) |
| **Updateable `su`, busybox, resetprop, magiskpolicy** | vendor su is a fixed 2009-era AOSP binary baked into `/system` |
| **DenyList / Zygisk / LSPosed** | root hiding is irrelevant here (no Play Integrity, no banking apps), but Zygisk/LSPosed would allow hooking system apps/services (e.g. injecting into canbus/launcher services without reflashing) |
| **Bootloop guard / safe mode / uninstall** | Magisk disables modules after 2 failed boots; `uninstall.zip` cleanly reverts |

What it **cannot** do on this SoC/platform:

- **No kernel mods, no custom kernels, no KernelSU/APatch**: kernel 3.18.79 with no public source; Magisk only
  patches the **ramdisk** (boot image), not the kernel.
- **No `/system` rw remount**: `/system` is ext4 mounted ro and the vendor firmware's protection factory-resets
  the unit when system files change ([S] XDA 8227L "changed bootanimation → wipe", sandrrei repo). Magisk is
  systemless, so this is fine — but do not expect to edit `/system` directly.
- **No 64-bit anything**: no arm64 userspace, no 64-bit apps/GSIs without a full port.
- **Zygisk / LSPosed is unproven on a 32-bit-only Android 8.1 build**: the Magisk v31.1 APK *does* ship
  `lib/armeabi-v7a/libmagisk.so` containing `zygisk32` + `Launching zygiskd32` strings [R from the APK], and
  LSPosed claims Android 8.1+ [S], but community modules (Shamiko, ZygiskNext, many module zips) are
  arm64-first and 32-bit-only support is the exception. Treat Zygisk as "try it, do not count on it".
- **No 64-bit GSI / custom ROM** as a side effect; that is the separate, much larger project ([S] sandrrei).

Practical scope: **Magisk = root manager + module host + app-accessible `su`.** That is worth having; nothing
more should be promised.

---

## 3. Boot image verdict — Magisk can patch it

Dumped read-only from the radio (`su 0 dd if=/dev/block/platform/soc/11230000.mmc/by-name/BOOTIMG of=/data/local/tmp/boot.img bs=65536`,
pull, delete from `/data/local/tmp`). Note: the radio's toybox `dd` rejects `bs=1M`; use `bs=65536`
(or 4096). Dump: `~/.hermes/cache/scratch/radio/boot_q91.img`, 16 777 216 B, sha256
`01323ce3ac73d1e2a43ee6f77ee56de7640781940fd0fefdd4ee17b655765cfa`.

Parsed with `magiskboot` v31.1 (the x86_64 host build taken from `lib/x86_64/libmagiskboot.so` in the
official `Magisk-v31.1.apk`, runs natively on Linux):

```
ANDROID! magic, header_version 0, page_size 2048
kernel_size 6399719, kernel_addr 0x80008000   (MTK_KERNEL_HDR, ZIMAGE_KERNEL, gzip)
ramdisk_size 1030184, ramdisk_addr 0x84000000 (gzip, 1 688 320 B unpacked cpio)
second_size 0, tags_addr 0x86900000, cmdline "buildvariant=user"
os_version 10.0.0 (spoofed), os_patch 2020-02
header CHECKSUM present (recomputed on repack)
no AVB footer ("AVBf"), no AVB0 / vbmeta
```

Ramdisk is a standard AOSP 8.1 non-SAR ramdisk: `init`, `init.rc`, `init.usb*.rc`, `init.zygote32.rc`,
`fstab.enableswap`, `default.prop`, dirs `sbin/ system/ vendor/` — **ramdisk lives in boot** (not in a
separate `init_boot`/`vendor_boot`), so the normal Magisk "patch boot.img" flow applies; no recovery-mode
hijack and no `vbmeta` step needed.

Host test: `magiskboot unpack boot_q91.img` succeeded (kernel, kernel_dtb, ramdisk.cpio extracted) and
`magiskboot repack` produced a same-size 16 MiB image that parses identically. Recompression makes the
repacked bytes differ from stock — expected, not an error. This is the same code path as the Magisk app's
"Select and Patch a File".

Compatibility facts: Magisk v31.1 requires Android 7.0+ (we are 8.1) and still ships **armeabi-v7a**
`magiskboot`/`magiskinit`/`magiskpolicy`/`libmagisk` in the APK [R from APK listing; S F-Droid 30.6 lists
armeabi-v7a]. One known arm32 wart: Magisk's **"Direct Install"** failed on 32-bit devices in 2023
(`BLKGETSIZE64` hardcoded 64-bit, issue #7114) — **use "Select and Patch a File" on our dumped
`boot_q91.img`, not Direct Install** [S]. Also: v31.1 removed interactive su prompts (grant ahead of time
in the Superuser tab) and removed app hiding; if you want classic prompts/hiding, v30.7 is the last of the
old line and still supports arm32/Android 7+.

Other dumps kept for the runbook: `recovery_q91.img` (16 MiB, same kernel, sha256 `5d5ed30d…`),
`lk_q91.img` (393 216 B, sha256 `576033d6…`), `seccfg_q91.img` (all zero, sha256 `fa43239b…`),
`misc_q91.img` (all zero), `gpt.bin` (first 1 MiB of mmcblk0, sha256 `0f8198d6…`).

---

## 4. Routes to get a patched boot image onto the unit — feasibility

| # | Route | Feasible? | Preconditions | Risk / what can brick |
|---|---|---|---|---|
| **A** | **Unlock bootloader → `fastboot flash` patched boot** | **Yes** — LK implements fastboot unlock (`flashing unlock`, `oem unlock`, `flashing get_unlock_ability`, orange state). XDA AC8227L unlock tutorial is the same flow: `adb reboot bootloader` → FASTBOOT MODE on screen → `fastboot devices` → `fastboot oem unlock` → confirm on-screen (Vol Down / buttons). | USB device-mode cable (4-pin or 6-pin — unknown for Q91), fastboot on host, **a way to answer the on-screen confirm**: physical buttons or shorting the Vol-Down test point on the mainboard (no-button units need disassembly/soldering) [S]. Q91 has on-screen capacitive keys; whether the LK dialog accepts them or needs Vol-Down is **unknown**. | Unlock **wipes userdata** (standard; XDA HIZPO thread: auto factory reset, "Orange State") → reinstall apps, canbus profile, radio presets. If the wrong partition name is flashed → boot failure, recoverable with SP Flash. Do not flash LK/preloader. |
| **B** | **SP Flash Tool "Download Only", BOOTIMG ticked only** | **Yes — likely the least-effort route.** No fastboot unlock dialog needed; SP Flash talks to the preloader/BROM download agent. Many AC8227L reports use SP Flash Tool for readback and for single-partition boot/TWRP flashes [S]. Our unit's LK even allows preloader-mode access with `force_ro` on boot0 [R]; community reports show SPFT reaching 8227L units via the USB cable + reset/power cycle (no testpoint needed for normal download; testpoint only for preloader/BROM recovery) [S]. | Windows (SPFT) or Linux equivalent; `MTK_AllInOne_DA.bin`; a **scatter built from our GPT table** (§1; Q91 has no vendor scatter); USB cable in device/download mode; unit power-cycled/reset while SPFT waits. Needs auth? AC8227L reports show DAA/SLA not enforced on these units (XDA: "BROM detected … DAA enabled False"), unverified on Q91. | Selecting the wrong partition in the scatter (never tick preloader, LK, NVRAM, PRO_INFO, TEE, SEC_RO, system, userdata). Power loss mid-write on boot only = soft brick, re-flash stock `boot_q91.img` with SPFT. SP Flash mode can also be blocked if the unit's preloader enforces auth (then route A is the fallback). |
| **C** | **TWRP / custom recovery flash** | **Not directly** — no Q91 TWRP exists. AC8227L TWRPs exist for other XYAuto/YT921x/Josmile boards [S] and are board/resolution/partition specific; a wrong one bricks or black-screens. Also TWRP isn't needed: boot has ramdisk, so Magisk patches `boot.img` directly. A ported TWRP would only be useful as a convenience to install Magisk zips/modules. | Porting TWRP needs matching fstab, screen driver (AHD/LVDS panel), and a validated recovery image. | Flashing a foreign TWRP to RECOVERY: black screen, recovery bootloop; recoverable via SPFT flashing stock `recovery_q91.img`. Not worth it as a first step. |
| **D** | **Pre-rooted / seller firmware (USB update package)** | **Possible, but not first-line.** XYAuto/AC8227L units accept a USB update folder (XYAUTOUPG, or CKXUPG on the BMW seller unit; Josmile: `8227L-8.bin` + `.upd`); one XDA author dropped a Magisk-patched `boot.img` into the firmware folder and ran the normal system update → Magisk root, no SPFT [S]. | A Q91-`00033_V001`-matching firmware package from the seller/xygala; knowledge of the package's verification (hash/signature) and whether the update wipes userdata. | Whole-firmware flash risks everything the package touches; wrong build = NVRAM/calibration or boot issues; can wipe data. Needs seller contact; slow. Use as fallback, not primary. |
| **E** | **mtkclient (BROM exploit)** | **Untested on AC8227L** [S sandrrei]. AC8227L BROM reports exist with DRAM-init failures on some variants; mtkclient's brom_config may not know AC8227L. Good as an *emergency* read/write tool if preloader+LK are alive, not as an install route. | Linux + `mtkclient`, BROM entry (power off, short test point / hold Vol-Down+power, plug USB), pyusb. | Low-level; wrong loader can leave the unit in BROM-only state; only touch it if SPFT doesn't connect. |

**Verdict:** do **A** (fastboot unlock + flash) if the unlock dialog can be answered without opening the
unit, else **B** (SPFT download-only BOOTIMG). Keep **D** as a fallback and **E** as rescue only.

Note on lock enforcement: LK strings include `download for partition '%s' is not allowed` and
`flashing get_unlock_ability`, so a locked LK will likely refuse `fastboot flash`; SPFT bypasses the
fastboot lock gate by talking to the preloader download agent instead — but whether Q91's preloader
enforces a download-agent auth check is **unknown** until tried. Also: `sys.oem_unlock_allowed=0` in the
running OS suggests ADB `fastboot flashing unlock` may be refused until an "OEM unlock" toggle somewhere
(8888 engineering menu → Protection/Install/OEM unlock, or the greyed Developer mode item 709) is set —
the HIZPO XDA thread mentions exactly such toggles in the 8888 menu [S]. Check that first (read-only menu
inspection; flipping it is a settings change, so decide before touching).

---

## 5. Runbook (when we decide to do it)

Do this **after** the vehicle module works (see §7). Blocks are ordered; do not skip the backup.
"Host" = this Linux box; "unit" = radio on `adb -s 192.168.10.185:5555` (or USB serial `ORZ5WWU4G6N7LNHU`).

### Phase 0 — preflight (no changes)

1. Confirm the unit is idle (the canbus recon agent is not using adb), battery/12 V stable, no OTA in flight.
2. Record current facts for comparison: `adb shell getprop | grep -E 'ro.boot|build' `, `adb shell 'su 0 id'`,
   `adb shell 'su 0 cat /proc/cmdline'`.
3. In the radio UI only: look at Engineering/8888 menu and Developer options for an "OEM unlock" /
   "Protection" toggle. Note its current value; do not change yet. (Turning it off may be needed for route A.)
4. On the host: `fastboot --version`, `adb devices`; download SP Flash Tool + `MTK_AllInOne_DA.bin`
   (Windows VM or Wine/Linux build) and keep the scatter (§1 table) ready.
5. Decide route: **A** if the unlock dialog can be answered (buttons or accessible test point), otherwise **B**.
   If **B** is chosen, an unlocked bootloader is *not* required — Magisk's install docs want it unlocked,
   but SPFT writes BOOTIMG regardless; if unsure, do A when possible.
6. Have the Magisk APK (`Magisk-v31.1.apk`, or v30.7 if old-style prompts/hiding preferred) and the
   arm32 caveat written on the wall: **patch a file, do not use Direct Install.**

### Phase 1 — backup first (read-only on the unit, writes only to `/data/local/tmp`)

1. Dump all critical partitions on the unit, then pull and verify sha256 on the host (never pipe dd through
   `adb exec-out` on this radio — it produced empty files for the sandrrei author [S]; dump to a file and `pull`):

```sh
adb -s 192.168.10.185:5555 shell 'su 0 sh -c "
mkdir -p /data/local/tmp/bk
for p in PRO_INFO NVRAM PROTECT_F PROTECT_S SECCFG LK TEE1 TEE2 ARM2 BOOTIMG RECOVERY SEC_RO MISC LOGO METAZONE ODMDTBO FRP; do
  dd if=/dev/block/platform/soc/11230000.mmc/by-name/\$p of=/data/local/tmp/bk/\$p.img bs=65536 2>/dev/null
  chmod 644 /data/local/tmp/bk/\$p.img
done
dd if=/dev/block/mmcblk0 of=/data/local/tmp/bk/GPT.bin bs=512 count=256 2>/dev/null
chmod 644 /data/local/tmp/bk/GPT.bin
ls -l /data/local/tmp/bk"'
```

2. Pull to two places (host disk + external/cloud), verify sha256 against the on-device file and against
   the values in §3 for BOOTIMG/RECOVERY/LK/SECCFG/MISC/GPT. `~/.hermes/cache/scratch/radio/` is scratch
   and gets pruned — move the verified backup to a durable dir (e.g. `~/radio-backup-q91/`, mode 700)
   **not** inside the git repo. NVRAM/PRO_INFO/PROTECT_* are unit-unique: never commit, never share.
3. Optional, budget permitting: also dump `ANDROID` (3 GiB) and `VENDOR` (512 MiB) for a full restore.
   Skip `userdata` (54 GiB) — backup the apps/settings you care about individually instead.
4. Clean `/data/local/tmp/bk` on the unit afterwards (`su 0 rm -rf /data/local/tmp/bk`).
5. Verify the boot dump off the device matches stock: `magiskboot unpack boot_q91.img` works and sha256
   is `01323ce3…` (we already have this copy; re-dump only if the unit was updated).

### Phase 2 — produce the patched boot image

Preferred: **on another Android device** with the Magisk app (the official docs warn to patch on the same
device, but "same device" here is impossible without root-manager conflicts; patching our exact dump on
another arm device is the standard AC8227L practice [S]), or on the unit itself if you can install the APK:

- Magisk app → Install → **Select and Patch a File** → pick `boot_q91.img` → output
  `magisk_patched-<ver>_xxxxx.img` under `Download/`. Pull it to the host.
- Do **not** use "Direct Install" (arm32 `BLKGETSIZE64` bug, #7114) and do not use "Recovery Mode".

Host-only alternative (no second Android): `magiskboot` from `apk/lib/x86_64/libmagiskboot.so` — unpack the
boot image, patch the ramdisk cpio with the Magisk init/overlay bits (same steps the app performs:
`magiskboot cpio ramdisk.cpio "add 0750 init magiskinit"`, add `overlay.d`, `.backup`, security patches
via `magiskboot cpio … patch` / `sha1`), then `magiskboot repack boot_q91.img patched.img`. Treat the
app-patched file as the primary; host-repacked only if no Android device is handy and after a byte-for-byte
diff of the resulting image structure.

Checks on the patched image before flashing: size ≤ 16 777 216 B (BOOTIMG partition size), `ANDROID!`
header present, `magiskboot unpack` succeeds, header page 2048 preserved.

### Phase 3 — flash (pick one route)

**Route A — fastboot (preferred if unlock dialog answerable)**

```sh
adb -s 192.168.10.185:5555 shell 'su 0 id'          # sanity: still rooted
adb -s 192.168.10.185:5555 reboot bootloader        # unit shows FASTBOOT MODE
fastboot devices                                     # serial should appear
fastboot flashing get_unlock_ability                 # 1 = allowed, 0 = OEM unlock toggle off
fastboot oem unlock                                  # or: fastboot flashing unlock
#   on the unit screen choose Yes (Vol Up/Down + confirm, or button/test point)
#   expect: "Orange State" warning; unit may reboot twice and factory reset (data wipe)
fastboot getvar all                                  # learn exact partition names supported
fastboot flash boot magisk_patched.img               # if partition is named "boot"
#   or: fastboot flash BOOTIMG magisk_patched.img    # if LK exposes GPT names (verify with getvar)
fastboot reboot
```

- If `oem unlock` fails with unlock-permission / "not allowed": stop, check the 8888 menu's
  OEM-unlock/protection toggles, retry later; do not flash while locked.
- If `fastboot flash` answers `download for partition '%s' is not allowed`, the bootloader is still locked.
- Keep the original `boot_q91.img` on the host ready for `fastboot flash boot boot_q91.img`.

**Route B — SP Flash Tool, download-only, BOOTIMG only**

1. Windows (or Linux SPFT): load `MTK_AllInOne_DA.bin` as Download-Agent, load the scatter generated from
   §1 (or the vendor scatter if the seller provides one for Q91 `00033` — prefer the vendor one).
2. Mode **Download Only**; tick **only** the BOOTIMG/boot row and point it at `magisk_patched.img`.
   Untick everything else — preloader, LK, recovery, NVRAM, PRO_INFO, TEE, SEC_RO, system, userdata.
3. Press Download, then connect the unit (power-cycled / reset-button, USB cable in the port that stays
   alive into download mode — test both 4-pin and 6-pin harnesses; the HIZPO board needed the 6-pin and
   power [S], the Josmile board the 4-pin + reset [S]). Expect the unit to show a black screen during
   download; the tool goes 0→100 % then disconnects.
4. Power-cycle the unit.

### Phase 4 — verify and finish

1. `adb -s 192.168.10.185:5555 wait-for-device`, `adb shell getprop sys.boot_completed` → `1`; if the unit
   booted, `adb shell 'su -c id'` should now answer (MagiskSU) — the vendor `su` at `/system/xbin/su` is
   still there and untouched (Magisk's is at `/data/adb/magisk`, bind-mounted on top).
2. Install the Magisk app (if not already), confirm "Installed: v31.1 (…)" and Superuser listing. Grant
   root ahead of time in the Superuser tab (v31.1 has no interactive prompt).
3. Only now enable Zygisk and test one throwaway module; if anything bootloops, Magisk's 2-fail safe mode
   disables modules automatically. Do not rely on Zygisk/LSPosed for the vehicle module.
4. Re-check the things that must still work: Wi-Fi + adb tcpip 5555 (if data was wiped, re-enable via USB
   `adb tcpip 5555` and re-pair), canbus app profile (XINPU/Jeep), radio/audio, reverse camera, and
   `getprop`/`uname` unchanged apart from the Magisk delta.

### Recovery if it does not boot

- **Unit still reaches fastboot** (unlocked): `fastboot flash boot /path/to/boot_q91.img` → `fastboot reboot`.
  (Do not relock; relocking may wipe again and is not needed.)
- **Unit does not boot, no fastboot**: SP Flash Tool → same scatter → **BOOTIMG only** → stock `boot_q91.img`
  → Download. This is why preloader/LK were never touched: SPFT/preloader download mode still works.
- **SPFT cannot connect**: try the other USB port/cable, power-cycle while the tool waits; then the
  Vol-Down test-point short (per XDA unbrick tutorial [S]); only then mtkclient BROM.
- **Getting adb back**: data wipe on unlock kills `persist.adb.tcp.port`; connect USB, enable USB
  debugging/factory 8888 menu if needed, `adb tcpip 5555`, reconnect Wi-Fi. Serial is unchanged.
- Worst realistic outcome: soft brick in `BOOTIMG`, fixed by flashing `boot_q91.img` back. **Hard brick**
  requires touching preloader/LK or losing power during a preloader write — excluded by this runbook.

---

## 6. What must be confirmed live before starting (unknowns)

1. **Does the Q91 answer `fastboot oem unlock` without hardware buttons?** On-screen keys (touch) may or
   may not drive LK's "Volume Up/Down … Yes/No" dialog; Q91 may have no Vol-Down hardware line at all.
   Check: read `fastboot getvar all` after entering bootloader, look for unlock ability and partition names.
2. **Exact fastboot partition name**: `boot` vs `BOOTIMG` vs `recovery` alias. `fastboot getvar all` /
   `fastboot getvar partition-type:boot` answers it before any write.
3. **Is an OEM-unlock toggle hiding in the 8888/engineering menu?** `sys.oem_unlock_allowed=0` suggests
   the OS-level flag is off; HIZPO thread names "Protection OFF / Install ON / OEM unlock" in that menu [S].
4. **Does SP Flash Tool connect to Q91** (which USB harness, whether DA auth/DAA is enforced, whether a
   reset-button press triggers download mode)? Known on sibling 8227L boards; unverified on Q91.
5. **Will unlocking wipe userdata** and what needs re-setup afterwards (canbus profile, ZLink, launcher,
   adb tcpip). Assume yes.
6. **Does the vendor boot-verification accept a patched boot?** `verifiedbootstate=green`, but
   `veritymode=disabled` and there is no AVB header; LK still checks the boot header checksum and may
   compare a signature/hash. Sibling 8227L Magisk reports say patched boot boots [S]; confirm on Q91 the
   first time by flashing and watching the boot.
7. **Zygisk/LSPosed on 32-bit Android 8.1** — test only after Magisk boots; module zips that ship only
   `arm64-v8a.so` will simply refuse to load (module `zygisk/` dir needs `armeabi-v7a.so`).
8. **Magisk version choice**: v31.1 (Android 7+, arm32 libs present, no prompts/no hiding) vs v30.7
   (classic prompts). Verify the app installs/patches on Android 8.1 (v31.1 min is 7.0) and that the
   patched image size fits the 16 MiB BOOTIMG partition (original is 16 MiB; Magisk adds ~1 MB to the
   ramdisk, so the repacked image must be checked; the partition is 16 MiB with the stock image padded —
   magiskboot repack keeps the original total size).

---

## 7. Recommendation

**Do it — but after the vehicle module is working.** The radio is already root-from-adb, which is all the
canbus/vehicle work needs; Magisk's real payoff is letting an app/module use root and giving us a
systemless way to ship changes without the vendor's `/system`-modify wipe. Nothing in the vehicle path
depends on it, and a boot-partition accident costs a reflash plus a data wipe.

- **Effort**: Phase 0–1 (preflight + full critical backup + verify) ~45–60 min, mostly transfer time
  (~90 MiB critical, 3 GiB optional system). Phase 2 patch ~10 min. Phase 3 flash 5–15 min (unlock may
  force a 20–30 min re-setup of apps/settings). Total ~1.5–2 h including the data-wipe recovery.
- **Risk**: **moderate, bounded.** Only `BOOTIMG` is written; preloader/LK/NVRAM/protection partitions are
  never touched, so a failed boot is recoverable by re-flashing `boot_q91.img` via the same route (SP
  Flash Download-Only) — proven possible on sibling 8227L units [S]. The real hazards are (a) unlocking
  wipes data, (b) the bootloader unlock dialog may require opening the unit to short Vol-Down (XDA
  tutorials do exactly this on button-less units [S]), (c) flashing a foreign/incorrect image or picking
  the wrong SPFT partition.
- **Fallback**: keep the vendor `su` as-is (Magisk coexists; it does not remove `/system/xbin/su`). If
  anything goes sideways, restore stock `boot_q91.img` and the radio is exactly as it is today.
- **Expected outcome**: Magisk v31.1 installed from a patched boot, app-accessible MagiskSU + module host;
  Zygisk/LSPosed a bonus to test, not a requirement.

---

## 8. Sources

- XDA — [Tutorial: AC8227L head units – how to unlock the bootloader](https://xdaforums.com/t/tutorial-ac8227l-head-units-how-to-unlock-the-bootloader.4156267/) (fastboot oem unlock, on-screen confirm, test point for no-button units, don't flash LK).
- XDA — [Tutorial: 8227L units – how to recover from a brick](https://xdaforums.com/t/tutorial-8227l-units-how-to-recover-from-a-brick.4157539/) (SP Flash Tool Download-Only, readback BOOT_1/BOOT_2/EMMC_USER, Write Memory, test point, never flash preloader unless necessary).
- XDA — [How to flash new type of 8227L board (HIZPO): bootloader unlock, TWRP](https://xdaforums.com/t/how-to-flash-new-type-of-8227l-board-hizpo-tips-inside-bootloader-unlock-twrp.4355109/) (6-pin USB, 8888 menu toggles, orange state + auto factory reset about unlock).
- XDA — [ROOT/FLASH/TWRP Josmile / Xonrich MTK 8227L VW head unit](https://xdaforums.com/t/root-flash-twrp-josmile-xonrich-mtk-8227l-vw-head-unit-android-10.4132083/) (SPFT with MTK_AllInOne_DA + scatter, Download Only, press reset; TWRP is board-specific; Magisk v20.4 via TWRP; USB update 8227L-8.bin).
- XDA — [MTK 8227L 2GB/32GB BONROAD BMW … Magisk root now working!](https://xdaforums.com/t/rom-root-mtk-8227l-2gb-32gb-bonroad-bmw-e60-e65-e90-e92-8-8-touch-screen-head-unit-idrive-integration-magisk-root-now-working.4221573/) (Magisk-patched boot.img swapped into firmware folder → system update; system-modification wipe/protection).
- XDA — [ROOT Head unit 8227l](https://xdaforums.com/t/root-head-unit-8227l.3855054/) (vendor `/system/xbin/su` unusable by SuperSU/Magisk managers).
- GitHub — [sandrrei/ac8227l-headunit](https://github.com/sandrrei/ac8227l-headunit) (same SoC family: SDK 27 = 8.1, armeabi-v7a, test-keys/debuggable, identical partition layout, `/system/xbin/su` root:shell without `-c`, /system not rw-remountable, backup method, BROM caveat).
- GitHub — [topjohnwu/Magisk releases](https://github.com/topjohnwu/Magisk/releases) & [changelog](https://topjohnwu.github.io/Magisk/changes.html) (v31.1 min Android 7.0, no interactive su prompt, no app hiding; armeabi-v7a libs in the v31.1 APK).
- GitHub — [Magisk issue #7114](https://github.com/topjohnwu/Magisk/issues/7114) ("Direct Install" fails on arm32; use Select and Patch a File).
- [Magisk install docs](https://topjohnwu.github.io/Magisk/install.html) (patch boot ramdisk; bootloader must be unlocked for fastboot path).
- [LSPosed](https://github.com/LSPosed/LSPosed) — Android 8.1+, Zygisk; module zips need an `armeabi-v7a.so` for this radio.
- XDA — [Need Help To Recover Bootlooped China Head Unit (Android 8.1 Go) AC8227L](https://xdaforums.com/t/need-help-to-recover-bootlooped-china-head-unit-android-8-1-go-ac8227l.3888286/).
- XDA — [AC8227L 4GB/32GB BROM detected, DRAM init error](https://xdaforums.com/t/help-ac8227l-4gb-32gb-1280x720-head-unit-brom-detected-but-dram-initialization-error-need-correct-firmware-preloader.4799840/) and [bkerler/mtkclient](https://github.com/bkerler/mtkclient) (BROM state; AC8227L support not confirmed).

---

## Appendix — probe artifacts (scratch, not in git)

`~/.hermes/cache/scratch/radio/`:

| File | Size | sha256 |
|---|---|---|
| `boot_q91.img` (BOOTIMG p10) | 16 777 216 | `01323ce3ac73d1e2a43ee6f77ee56de7640781940fd0fefdd4ee17b655765cfa` |
| `recovery_q91.img` (RECOVERY p11) | 16 777 216 | `5d5ed30df457a19d763b796d1ce68b6bd73a19cbb11238f604eb5e93c71ca4a3` |
| `lk_q91.img` (LK p6) | 393 216 | `576033d6b381bb8781a26a2a867e18cc04ea430276039764762c8a993d85abf4` |
| `seccfg_q91.img` (SECCFG p5) | 131 072 | `fa43239bcee7b97ca62f007cc68487560a39e19f74f3dde7486db3f98df8e471` |
| `misc_q91.img` (MISC p13) | 524 288 | `10629a7377367eb82355350d7cd5591f39e66ac77abf19c29c4b6784ce2e78ee` |
| `gpt.bin` (mmcblk0 first 1 MiB) | 1 048 576 | `0f8198d601fda038b4ca4705fdfbfefc1aef2d6c417009fab448aa52a87d181f` |
| `Magisk-v31.1.apk` | 10 679 283 | official release |
| `magiskboot` (x86_64 host, from APK) | — | ran unpack/repack of `boot_q91.img` OK |

Scratch is pruned after 24 h idle — copy anything needed into a durable backup dir.
