# AGENTS.md

Guidelines for AI coding agents and contributors working on **PicToTop**.

## 1. Project Overview & Architecture

PicToTop is an Android Kotlin + Jetpack Compose app (`minSdk = 24`, `compileSdk = 34`, `targetSdk = 34`, JDK 17, Gradle 8.13) that bumps memes to the top of the device photo gallery by updating MediaStore timestamps inside `Pictures/<albumName>/`.

Architecture follows **Clean Architecture + MVVM / UDF**:
- **UI Layer (`ui/`)**: Compose screens (`HomeScreen`, `SettingsScreen`) and components (`MemePhotoGrid` using `AndroidView` + `RecyclerView` for 120Hz scrolling, `ImagePreviewDialog`, `DuplicateImportDialog`).
- **ViewModel Layer (`ui/home/HomeViewModel.kt`, `ui/settings/SettingsViewModel.kt`)**: Exposes immutable `StateFlow` state and coordinates coroutine workflows. `MainActivity` delegates MediaStore `IntentSender` creation to `HomeViewModel` rather than holding its own `MediaRepository`.
- **Data Layer (`data/`)**:
  - `MediaRepository.kt`: MediaStore writes, stream copy, EXIF updates, deletion, and `PendingIntent` builders.
  - `MediaUriResolver.kt`: Pure URI normalization (SAF/MediaStore) and read-only metadata queries.
  - `SettingsRepository.kt`: Jetpack DataStore Preferences persistence.

## 2. Android Scoped Storage & MediaStore Invariants

Do NOT break these rules when modifying media logic:
1. **Zero-Decode Binary Copy**: Always transfer bytes via `openInputStream` -> `openOutputStream` (`copyTo`). Never decode/re-encode bitmaps so GIF/WebP animations, transparency, and quality stay intact.
2. **Preserve Original Filenames on Re-Bump**: When a copy-replace is required inside Directory A, insert with a temporary name (`MediaRepository.buildTempDisplayName`), delete the old entry, then rename the new entry back to the original name to prevent MediaStore ` (1)` suffix collisions.
3. **`DATE_ADDED` Is Read-Only on Android 10+ In-Place Updates**: Only update `DATE_MODIFIED` / `DATE_TAKEN` in-place; if `overrideDateAdded` is enabled, use the copy-replace path.
4. **Always Read Fresh Settings for Mutations**: Use `settingsRepository.settingsFlow.first()` (not `StateFlow.value` or `StateFlow.first()`) inside mutation coroutines so DataStore disk values are guaranteed to be loaded.
5. **Batch System Permission Prompts**: Use `MediaStore.createDeleteRequest` / `MediaStore.createWriteRequest` (API 30+) with resolved MediaStore URIs only.
6. **Immutable URI Identity in UI**: Never track active previews or selections by integer list index; always key by `Uri`.

## 3. Build & Test Commands

- Build Debug APK:
  - In Android Studio / Gradle: `:app:assembleDebug`
  - CLI (when Gradle 8.13 is installed): `gradle assembleDebug`
  - Output: `app/build/outputs/apk/debug/app-debug.apk`
- Run JVM Unit Tests:
  - `:app:testDebugUnitTest` (or `gradle testDebugUnitTest`)
  - Unit tests live in `app/src/test/java/com/pictotop/` and must stay pure JVM (JUnit 4 only, no Robolectric) so they run in under 1 second.
- Windows Note: `gradle.properties` sets `android.overridePathCheck=true` and `kotlin.compiler.execution.strategy=in-process` for local Windows compatibility. If the project resides in a non-ASCII Windows path, Gradle's forked `TestWorker` may fail with `ClassNotFoundException`; use an ASCII path or CI (Linux) to run `:app:testDebugUnitTest` directly.

## 4. Coding Style & Naming Conventions

- Follow the **Google Android Kotlin Style Guide**:
  - Classes and `@Composable` functions: `PascalCase` (`MediaUriResolver`, `HomeTopBar`).
  - Functions and properties: `camelCase` (`bumpImages()`, `settingsRepository`).
  - Constants: `UPPER_SNAKE_CASE` (`RECENT_THRESHOLD_SECONDS`).
- Keep public APIs and class names descriptive; concise local variable names (e.g., `cnt`, `msg`, `tmpSuffix`, `ctx`) are welcome inside function bodies.
- Write comments in **English**, and only for non-obvious logic (e.g., Scoped Storage workarounds, gesture arbitration, section headers).
- Keep `RecyclerView` `onBindViewHolder` / `PhotoViewHolder.bind` allocation-free (cache `GradientDrawable` and parsed colors).
