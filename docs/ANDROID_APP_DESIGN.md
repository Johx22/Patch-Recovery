# Patch-Recovery Android App — Design Specification

## 1. Understanding Summary
- **What is being built**: An offline-first, native Android application (Kotlin + Jetpack Compose, `minSdk 26`) that replaces the GitHub Actions + file-hosting workflow for patching Samsung `recovery` and `vendor_boot` images to enable hidden `fastbootd`.
- **Why it exists**: Beginners who want to flash GSIs or custom system images on Samsung devices currently have to upload large images to third-party file hosts, trigger GitHub Actions, and download `.tar.md5` outputs. The app turns this into a single-tap local flow.
- **Who it is for**: Samsung device tinkerers and beginners who have extracted `recovery.img` / `vendor_boot.img` (or `.img.lz4`) from stock firmware and want an Odin-ready output without needing a custom recovery first.
- **Key constraints**:
  - 100% on-device execution (no backend servers).
  - Accepts `.img` and `.img.lz4` inputs for both `recovery` and `vendor_boot`.
  - Native Kotlin/Java AVB hash-footer signing (no bundled Python runtime).
  - Outputs patched `.img`, Odin-ready `.tar.md5`, optional `vbmeta_disabled_R.tar` export, and beginner-friendly flashing instructions.
- **Explicit non-goals**:
  - No root access required.
  - No direct USB/Odin flashing from phone-to-PC or on-device partition flashing.
  - No built-in Samsung firmware downloader or full `AP_*.tar.md5` extractor.

---

## 2. Assumptions & Non-Functional Requirements
- **Performance**: Decompressing, unpacking, hex-patching, AVB-signing, and `.tar.md5` packaging for a 64–128 MB image should complete in ~5–15 seconds on `Dispatchers.IO` without blocking the UI.
- **Privacy & Security**: Zero network calls or telemetry; user images and generated RSA-4096 signing keys (`phh.pem`) stay in app-private storage, using Android's Storage Access Framework (SAF) / `Downloads` for input/output.
- **Reliability**: Every stage is validated (no silent `|| true`). If the image is invalid, `system/bin/recovery` is missing, or zero hex-patches match, the pipeline aborts with an actionable error.
- **Architecture Support**: Targets `arm64-v8a` primarily (all Samsung devices with `fastbootd` / Android 10+ are 64-bit).
- **Maintainability**: Hex-patch rules are stored as a structured data table in Kotlin (with fixes for the 3 typos in `script2.sh`) rather than hardcoded shell commands.

---

## 3. Decision Log

| Decision | Alternatives Considered | Why Chosen |
|---|---|---|
| **Offline on-device patching** | Remote backend server; Hybrid | Eliminates server hosting costs, upload latency for large images, and privacy concerns. |
| **Output & Guide only** | Output `.tar.md5` only; Direct root flashing | Matches beginner Odin workflow without requiring root or risking bricking via direct device writes. |
| **Native Kotlin AVB v2 signing** | Skip AVB signing; Bundle Python runtime for `avbtool` | Avoids APK bloat from a Python runtime while preserving `recovery.yml`'s AVB signing intent. |
| **Kotlin + Jetpack Compose (`minSdk 26`)** | Kotlin + XML Views; Flutter / React Native | Modern native Android UI with straightforward JNI / `nativeLibraryDir` and SAF integration. |
| **Approach A: `libmagiskboot.so` subprocess + Kotlin pipeline** | Pure-Kotlin/JNI reimplementation of `magiskboot`; Shell script runner | `magiskboot` reliably handles all boot/vendor_boot/CPIO variants, while Kotlin gives full control over LZ4, hex-patching, AVB, `.tar.md5`, and error reporting. |

---

## 4. Final Design

### 4.1 Architecture & Core Components
Single-activity MVVM architecture using **Kotlin**, **Jetpack Compose**, and **Coroutines** (`Dispatchers.IO`):
- **UI Layer**:
  - *Home / Patcher Screen*: SAF file picker (`OpenDocument`), auto-detected image type (`recovery` vs `vendor_boot`, with manual override), primary **"Patch Image"** action, and step-by-step progress log.
  - *Result & Guide Sheet*: Save/share `.tar.md5`, raw patched `.img`, and bundled `vbmeta_disabled_R.tar`, plus concise Odin flashing instructions (`AP` slot for patched tar, `USERDATA` for `vbmeta` if needed).
- **Domain Layer (`PatchRepository` / `PatchUseCase`)**:
  - Orchestrates the 6-stage pipeline and emits typed `PatchProgress` states.
- **Engine Layer**:
  - `Lz4Extractor`: Detects LZ4 magic (`0x184D2204`) and decompresses `.img.lz4`.
  - `MagiskBootRunner`: Invokes `nativeLibraryDir/libmagiskboot.so` (`android:extractNativeLibs="true"`) inside an isolated per-run temp directory.
  - `RecoveryHexPatcher`: Applies the data-driven hex-patch table to `system/bin/recovery` and reports exact match counts.
  - `AvbSigner`: Generates/reuses an RSA-4096 key in `filesDir` and appends an AVB v2 `SHA256_RSA4096` hash footer (`recovery` only).
  - `OdinTarPackager`: Writes a USTAR `.tar` archive and appends the Odin `md5sum -t` trailer to produce `.tar.md5`.

### 4.2 Data Flow (6-Stage Pipeline)
Each run executes inside `cacheDir/work_<uuid>/` and cleans up in `finally`:
1. **Ingest & Decompress**: Copy SAF `Uri` to `work/input.bin`; decompress if LZ4 magic is present, otherwise rename to `work/r.img`.
2. **Unpack**: Run `libmagiskboot.so unpack r.img`; locate `vendor_ramdisk/recovery.cpio` → `vendor_ramdisk_recovery.cpio` → `ramdisk.cpio`.
3. **Extract & Hex-Patch**: Extract `system/bin/recovery` via `magiskboot cpio`, apply the Kotlin hex-patch table (including fixes for the 3 typos in `script2.sh`), verify `matches > 0`, and re-insert with mode `0755`.
4. **Repack**: Run `libmagiskboot.so repack r.img` → `r-patched.img`.
5. **AVB Sign (`recovery` only)**: Strip any existing AVB footer and append a `SHA256_RSA4096` hash footer sized to the **decompressed** `r.img`.
6. **Package & Export**: Create USTAR `.tar`, append Odin MD5 trailer, and write outputs to `Downloads/PatchRecovery/`.

### 4.3 Error Handling, Edge Cases & Testing Strategy
- **Fail-Fast Validation**: Check every `magiskboot` exit code and expected artifact; map failures to beginner-friendly messages.
- **Zero-Match Guard**: Abort if 0 hex-patches match `system/bin/recovery` and allow exporting a diagnostic log for unsupported binaries.
- **Storage & Cancellation**: Pre-check ~3× input free space in `cacheDir`; support coroutine cancellation and guaranteed temp cleanup.
- **Testing**:
  - *JVM Unit Tests*: `Lz4ExtractorTest`, `RecoveryHexPatcherTest` (all 21 rules), `AvbSignerTest` (cross-checked with `avbtool info_image`/`verify_image`), and `OdinTarPackagerTest`.
  - *ARM64 Instrumented Tests*: End-to-end `MagiskBootRunner` execution on an ARM64 device/emulator.
