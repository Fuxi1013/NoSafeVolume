# NoSafeVolume · XTC watch "hearing protection" prompt remover

An LSPosed module for XTC (小天才) smartwatches: when Bluetooth headphones are connected
and the volume is raised above the safe level, the launcher pops up a
“Hearing Protection Reminder”. This module removes that dialog and lets the volume change
take effect immediately.

> Tested on XTC Z11 (`monaco_go`, Android 11, launcher `14.6.00.946000`).

![dialog](docs/dialog.png)

---

## What it does

The watch launcher (`com.xtc.i3launcher`) ships its own copy of
`com.android.systemui.volume.VolumeDialogActivity`, which shows:

> **Hearing Protection Reminder**
> Listening at high volume for a long time can damage your hearing. Turn up the volume?
>
> [Cancel] [OK]

The module performs the “OK” action automatically — without showing the dialog — and the
pending volume command is applied, so a single volume-key press works.

## Compatibility

| Device | OS | Launcher | Status |
| --- | --- | --- | --- |
| XTC Z11 (`monaco_go`) | Android 11 (SDK 30) | `14.6.00.Develop_Qcom_AW_Launcher_J2527_G91a2a639a1` (946000) | ✅ tested |
| Other devices with the same XTC launcher | Android 11 | same | ⚠️ untested |

Requirements: rooted (Magisk) + LSPosed. Module scope: `com.xtc.i3launcher`.

## Install

1. Download and install [`release/NoSafeVolume-1.1.1.apk`](release/NoSafeVolume-1.1.1.apk).
2. Enable the module in LSPosed Manager.
3. Tick **XTC Launcher** (`com.xtc.i3launcher`) in its scope — the module ships an
   `xposedscope` list, so it shows up under **recommended apps** automatically.
4. Reboot the watch.

> Upgrading from v1.0.0: uninstall the old APK first (signing key changed in v1.1.0).
> v1.1.0 → v1.1.1 can be installed as an update.

With the watch-specific LSPosed build that ships `lspd-cli`:

```bat
adb install -r -t NoSafeVolume-1.0.apk
adb shell su -c "/data/adb/modules/riru_lsposed/lspd-cli activate com.xtc.nosafevolume --scope com.xtc.i3launcher"
adb reboot
```

## Verify

Connect Bluetooth headphones and raise the volume: no dialog, volume goes up.
Check the hook log:

```bat
adb logcat -d | findstr NoSafeVolume
```

## How it works

```text
AudioService
  └─ IVolumeController.displaySafeVolumeWarning()
       └─ com.xtc.i3launcher.vf$a.displaySafeVolumeWarning()
            └─ com.xtc.i3launcher.vf.b()
                 └─ startActivity(VolumeDialogActivity)   // the dialog
```

The dialog's **OK** button calls:

```java
AudioManagerEx.getInstance(context).disableSafeMediaVolume();
finish();
```

`disableSafeMediaVolume()` also flushes `mPendingVolumeCommand`, i.e. it applies the
volume change that the safe-volume check had held back.

The module replaces `vf.b()` (the entry that starts the dialog) with that same action,
and keeps a fallback hook on `VolumeDialogActivity.a()`.

## Build

No Gradle needed — only JDK 17+, Android SDK build-tools + any platform `android.jar`,
and Python 3.8+:

```bash
python scripts/build.py     # -> build/NoSafeVolume.apk
```

The Xposed API is provided by compile-time stubs in [`stubs/`](stubs/README.md), so the
build is fully offline. CI: [`.github/workflows/build.yml`](.github/workflows/build.yml).

## FAQ

- **No effect?** Check module enabled + scope `com.xtc.i3launcher`, reboot, and inspect
  `logcat | findstr NoSafeVolume`.
- **Stopped working after a launcher update?** Symbol names (`vf`, `vf$a`) are specific to
  launcher `14.6.00`; the module logs `hook vf.b failed` and does nothing harmful.
- **Uninstall/disable:** disable the module in LSPosed and reboot.

## Disclaimer

This module disables Android's safe-media-volume protection. Listening at high volume for
long periods can damage your hearing — use at your own risk. Provided “as is”, without
warranty of any kind.

## License

[MIT](LICENSE)
