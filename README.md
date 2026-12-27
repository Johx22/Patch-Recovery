<p align="center">
  <img src="docs/app_icon.jpg" alt="Patch Recovery Icon" width="120" />
</p>

# Patch-Recovery (Revived!)

**We're back!** After a long hiatus, this project has been revived with a brand-new, **100% offline Android app** that patches Samsung `recovery` and `vendor_boot` images directly on your phone to enable the hidden `fastbootd` mode—no GitHub Actions, no third-party file hosting, and no PC required for patching.

> [!NOTE]
> **Initial Release & Feedback Welcome**  
> This Android app is our initial attempt at bringing the entire patching pipeline on-device. Since Samsung firmware varies across devices and Android versions, please [open an issue](../../issues) if you run into any bugs, crashes, or unsupported recovery binaries!

---

## Why Use This?
Many newer Samsung devices ship with `fastbootd` disabled in stock recovery, making it difficult to flash **GSIs (Generic System Images)** or custom system partitions when a custom recovery (like TWRP) isn't available yet. **Patch-Recovery** patches out Samsung's engineering-mode check inside `system/bin/recovery`, re-signs `recovery.img` with AVB v2 (`SHA256_RSA4096`), and packages an Odin-ready `.tar.md5`.

Based on [Phhusson's script](https://github.com/phhusson/samsung-galaxy-a51-gsi-boot) (you can also check out [engineer4t/fastboot-patcher](https://github.com/engineer4t/fastboot-patcher)).

---

## Screenshots

| Light Mode | Dark Mode |
| :---: | :---: |
| <img src="docs/screenshots/light_mode.jpg" alt="Light Mode" width="280" /> | <img src="docs/screenshots/dark_mode.jpg" alt="Dark Mode" width="280" /> |

---

## How to Use (Android App)
1. Download the latest APK from the [**Releases**](../../releases) section and install it on your Android device (`arm64-v8a`, Android 8.0+).
2. Extract `recovery.img`, `recovery.img.lz4`, `vendor_boot.img`, or `vendor_boot.img.lz4` from your Samsung stock firmware.
3. Open **Patch Recovery**, tap **Choose .img or .img.lz4 file**, and tap **Patch Image**.
4. Once complete, your patched `.img` and Odin-ready `.tar.md5` are saved to `Downloads/PatchRecovery/`. (You can also tap **Save vbmeta_disabled** if your device requires a disabled `vbmeta`.)
5. Flash via Odin on your PC:
   ```text
   ODIN AP Slot:       fastbootd-recovery.tar.md5 (or fastbootd-vendor_boot.tar.md5)
   ODIN USERDATA Slot: vbmeta_disabled_R.tar (if needed)
   ```
6. Reboot to Recovery → **Enter Fastboot** to access `fastbootd`!

---

## Legacy GitHub Actions CI Method
The original GitHub Actions workflows ([recovery.yml](.github/workflows/recovery.yml) and [vendor_boot.yml](.github/workflows/vendor_boot.yml)) are still in the repository:
1. Fork this repo and upload your `recovery.img` / `recovery.img.lz4` to a direct-download host (compatible with `wget`).
2. Go to **Actions** → **RECOVERY** (or **VENDOR_BOOT**) → **Run workflow**, paste the URL, and download the generated `.tar.md5` from **Releases**.

---

## Credits
- [Phhusson](https://github.com/phhusson) — Without his original script, this wouldn't have been possible.
- [James Nguyen](https://github.com/thongass000) — For helping simplify and tweak the original scripts.
- [topjohnwu](https://github.com/topjohnwu/Magisk) — For `magiskboot`, which powers boot/recovery unpacking and repacking.
