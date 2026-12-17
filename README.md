# SanFile — Rust + GPU Android File Manager

> **Version:** `v1.0.0` • **Package ID:** `sanstudio.sanfile.com` • **Developer:** [SanStudio](https://sanstudio-hub.github.io/in/)

**SanFile** is an ultra-fast, native Android File Manager powered by **Rust (Rayon multi-core parallelism)**, **OpenGL ES 3.1 GPU Compute Shaders**, **AGSL (HLSL-style) GPU UI shaders**, and **Jetpack Compose (Material 3)**.

---

## Key Features

- **Native Rust Core (`libsanfile_core.so`)**: Parallel multi-core filesystem indexing, sorting (`par_sort_unstable_by`), search, ZIP compression/extraction, and parallel bulk deletion via Rayon.
- **Native GPU Compute (OpenGL ES 3.1 SSBO) + AGSL Shaders**: Executes compute workgroups on the phone's Adreno/Mali GPU (`glDispatchCompute`) to compute file priority metrics and a 64-bin live storage density spectrum rendered via hardware AGSL fragment shaders.
- **Hot RAM Index Cache**: Instant `Recents`, `Files`, Search, and post-delete updates with zero redundant disk crawls.
- **Smart Storage Cleaner**:
  - Live search + category chips (`All`, `High-GB 100MB+`, `Videos`, `Audio`, `Documents`, `ZIP / Archives`, `APKs`, `Duplicates`, `Unwanted / Temp`, `Empty Folders`).
  - Sort options (`Highest`, `Lowest`, `Newest`, `Oldest`).
  - **Normal (Safe) vs Developer Mode**: Keeps `.xml`, `.json`, `.html`, and code files hidden from casual document cleanup unless Developer filter is toggled on.
  - **Mandatory Delete Confirmation Dialog** before every deletion (recoverable Recycle Bin or permanent delete).
- **Clean Modern UI/UX**: Familiar two-tab navigation (`Recents` & `Files`), Quick Access cards, Safe Box encrypted vault (SHA-256 PIN), Installed Apps APK backup, and live Rust + GPU Performance Lab benchmark.

---

## Tech Stack & Languages

| Layer | Technology / Language | Purpose |
|---|---|---|
| **UI & App Shell** | **Kotlin** + Jetpack Compose (Material 3) | Declarative UI, ViewModel state, Android Storage APIs |
| **GPU Shaders (UI & Photos)** | **AGSL (HLSL-style Fragment Shaders)** | 60+ FPS storage wave spectrum & real-time photo filters |
| **Native Compute GPU** | **GLSL ES 3.1 Compute (`#version 310 es`)** via `libEGL` / `libGLESv3` | Hardware parallel SSBO file scoring & 64-bin storage density heatmap |
| **Core Engine & I/O** | **Rust (2021 Edition)** + Rayon + `sha2` + `zip` + JNI | Multi-core directory walking, deduplication, ZIP, encryption, parallel delete |

---

## Quick Start in Android Studio (Automatic Rust + NDK Build)

This repository includes an automatic Gradle task (`buildRustCore` in `app/build.gradle.kts`) so any user can download the source code, open it in Android Studio, and click **Run ▶**:

### Prerequisites
1. **Android Studio** (Ladybug / Meerkat or newer with JDK 17+)
2. **Android SDK 36** & **NDK (Side by side)** (install via *Settings → Languages & Frameworks → Android SDK → SDK Tools → NDK (Side by side)*)
3. **Rust toolchain** (`rustup` + `cargo`) — if missing, Gradle attempts to install `rustup` automatically on supported Windows/macOS/Linux setups, or install manually in one step from [https://rustup.rs](https://rustup.rs).

### Run Steps
1. Download or clone the repository and extract it.
2. Open the `SanFileManager` folder in **Android Studio**.
3. Let Gradle sync (`buildRustCore` automatically installs `aarch64-linux-android` & `armv7-linux-androideabi` Rust targets, locates your Android NDK, compiles `libsanfile_core.so`, and bundles it into the APK).
4. Connect an Android device (Android 8.0 / API 26+) and click **Run ▶** (or build a Release APK via `./gradlew assembleRelease`).

---

## Developed By

**[SanStudio](https://sanstudio-hub.github.io/in/)**  
License: [MIT](LICENSE)
