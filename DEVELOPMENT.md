# Developer & AI Agent Technical Documentation

This document contains in-depth architecture details, system compliance strategies, implementation decisions, and guidelines for software engineers and AI assistants maintaining or extending **PicToTop**.

---

## 1. System Architecture & Core Mechanics

PicToTop uses a **Clean Architecture + MVI/MVVM** approach with Unidirectional Data Flow (UDF).

```
                      ┌─────────────────────────┐
                      │    UI Layer (Compose)   │
                      │  - MainActivity         │
                      │  - HomeScreen           │
                      │  - SettingsScreen       │
                      └────────────┬────────────┘
                                   │ Observes UiState via StateFlow
                                   ▼
                      ┌─────────────────────────┐
                      │     ViewModel Layer     │
                      │  - HomeViewModel        │
                      │  - SettingsViewModel    │
                      └────────────┬────────────┘
                                   │ Calls Repositories
                                   ▼
                      ┌─────────────────────────┐
                      │       Data Layer        │
                      │  - MediaRepository      │ ◄── ContentResolver / MediaStore
                      │  - MediaUriResolver     │ ◄── URI & Metadata Queries
                      │  - SettingsRepository   │ ◄── Jetpack DataStore Preferences
                      └─────────────────────────┘
```

---

## 2. Technical Decisions & MediaStore Strategy

### A. Timestamp Triad Override (`DATE_ADDED`, `DATE_MODIFIED`, `DATE_TAKEN`)
Different OEM galleries and third-party image pickers (such as Bilibili, WeChat, Matisse, PictureSelector) sort media queries differently:
- Some sort by `MediaStore.Images.Media.DATE_MODIFIED DESC`.
- Others sort by `MediaStore.Images.Media.DATE_ADDED DESC`.
- System galleries often sort by `MediaStore.Images.Media.DATE_TAKEN DESC` (milliseconds).

**Implementation**:
`MediaRepository.kt` writes the enabled timestamp fields simultaneously to the current system epoch:
```kotlin
values.put(MediaStore.Images.Media.DATE_ADDED, timestampSec)
values.put(MediaStore.Images.Media.DATE_MODIFIED, timestampSec)
values.put(MediaStore.Images.Media.DATE_TAKEN, timestampMillis)
```
If the image is a JPEG and EXIF is enabled in settings, `ExifInterface` additionally rewrites `TAG_DATETIME`, `TAG_DATETIME_ORIGINAL`, and `TAG_DATETIME_DIGITIZED`.

### B. Batch Timestamp Offset Algorithm
When multiple memes are bumped in one batch, inserting identical timestamps can cause database ordering ambiguity.
To ensure the items strictly reflect the user's selected sequence:
$$\text{Timestamp}_i = \text{BaseNow} + (i \times 1\text{s})$$

### C. Zero-Decode Binary Stream Transfer
To avoid out-of-memory errors (OOM) and quality loss, and to retain full GIF/WebP animation frames and transparency:
- Images are transferred strictly via raw binary streams without `BitmapFactory` decoding:
  ```kotlin
  contentResolver.openInputStream(sourceUri)?.use { input ->
      contentResolver.openOutputStream(targetUri)?.use { output ->
          input.copyTo(output, bufferSize = 8192)
      }
  }
  ```

### D. Scoped Storage & Directory A (`Pictures/PicToTop`) Lifecycle
- **Directory A (`Pictures/PicToTop`)**: All bumped images are placed into this public album.
- **Media Permissions (`READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE`)**:
  - Required to read existing images in `Pictures/PicToTop` created by previous app installations (or across re-installs).
  - Automatically requested on startup or manual refresh.
- **Self-Owned Asset Privilege & Duplicate-Free Re-Bump**: Files created within `Pictures/PicToTop` by the current installation are owned by PicToTop under Android Scoped Storage CDD guidelines.
  - When re-bumping an existing file in Directory A that cannot be updated in place (e.g., `overrideDateAdded` is enabled), `MediaRepository.copyReplaceWithOriginalName` uses a two-phase temporary display name (`_pictotop_tmp_<ts>`) to insert the new copy, delete the old entry silently, and rename the new entry back to the exact original filename without MediaStore appending ` (1)`.
- **External Asset Safety & Reinstall Fallback**:
  - Files originating from other directories (e.g., `Downloads`, `DCIM`) or from previous installations where ownership was severed require user consent.
  - Deletions are batched through `MediaStore.createDeleteRequest` (Android 11+ / API 30+) to prompt only once for all external or previous items.

### E. Memory & GPU Pipeline Optimization (Coil 2.x & Downsampling)
Thumbnails in `PicToTopApplication.kt` and `MemePhotoGrid.kt` strictly configure hardware acceleration:
- **Global ImageLoader**: Configures 25% RAM memory cache, 250MB disk cache, and `.allowHardware(true)` for zero-copy GPU rendering pipeline.
- **Fixed 360px Downsampling**: Grid thumbnails decode at `360px` (`AlbumSettings.thumbnailSize = 360`) for crisp rendering and low memory footprint across 120Hz scrolling.
- **Cache Key Invalidation**: `memoryCacheKey("${uri}_${thumbnailSize}")` ensures exact cache resolution matching.
- **Zero-Allocation Bind Path**: `MemePhotoGrid.kt` caches selection border and badge `GradientDrawable` instances per `PhotoViewHolder` to avoid GC churn during fast scrolling.
- **Zero-RAM Dimension Fallback**: `BitmapFactory.Options(inJustDecodeBounds = true)` parses width/height without allocating bitmap memory.

### F. Duplicate Import Collision Resolution
When importing external files with matching filenames in `Pictures/PicToTop`:
- `DuplicateImportDialog` presents side-by-side thumbnail comparison with file size and modified timestamps.
- **Keep Both**: Auto-names new file to `name (1).ext`.
- **Replace**: Deletes old file and overwrites with incoming file.
- **Skip**: Cancels import for duplicate file.

### G. Full-Screen Interactive Preview & Gesture Coordination
The preview dialog (`ImagePreviewDialog.kt`) provides an immersive, conflict-free touch gesture experience:
- **Horizontal Swipe Navigation (`HorizontalPager`)**: Enables smooth left/right swiping between all album photos. Pages are keyed by immutable `item.uri` to prevent desynchronization during asynchronous album mutations.
- **Pinch-to-Zoom & Pan Isolation**: Supports 1x–5x pinch zooming (`Modifier.transformable`) and double-tap toggle (1x ↔ 2.5x). When zoomed in (`scale > 1.05f`), `HorizontalPager.userScrollEnabled` is temporarily set to `false`, allowing smooth panning without accidentally flipping pages.
- **Vertical Drag Down to Dismiss**: When at 1x zoom, downward drags dismiss the preview (`detectVerticalDragGestures`), isolated cleanly from horizontal paging.
- **Immutable URI Identity**: `HomeScreen` tracks the active preview with `previewItemUri: Uri?` rather than integer indices, completely immunizing the UI from index drift when items are bumped, reordered, or deleted.

---

## 3. Project Structure

```
pic-to-top/
├── app/
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   └── java/com/pictotop/
│   │       ├── MainActivity.kt               # Entry point, navigation, and IntentSender handling
│   │       ├── PicToTopApplication.kt         # Application class & Coil ImageLoaderFactory
│   │       ├── data/
│   │       │   ├── MediaRepository.kt        # MediaStore mutations, stream copy, EXIF, IntentSender builders
│   │       │   ├── MediaUriResolver.kt       # URI normalization and read-only metadata queries
│   │       │   ├── SettingsRepository.kt     # DataStore Preferences persistence
│   │       │   └── fetcher/
│   │       │       └── MediaStoreThumbnailFetcher.kt # Optimized thumbnail fetcher
│   │       ├── domain/model/
│   │       │   ├── AlbumSettings.kt            # Settings data model and thumbnail size preference
│   │       │   └── ImageItem.kt               # @Immutable media item model with metadata
│   │       ├── ui/
│   │       │   ├── home/
│   │       │   │   ├── HomeScreen.kt          # Main gallery orchestration & Uri-keyed preview
│   │       │   │   ├── HomeViewModel.kt       # UiState, bump, delete, and collision orchestration
│   │       │   │   ├── GridEntry.kt           # Header vs Photo sealed entries for time grouping
│   │       │   │   └── components/
│   │       │   │       ├── DuplicateImportDialog.kt # Side-by-side import collision dialog
│   │       │   │       ├── EmptyAlbumView.kt   # Empty state view
│   │       │   │       ├── FloatingStatusCapsule.kt # Floating status pill overlay
│   │       │   │       ├── HomeDialogs.kt      # Keyed rename and delete confirm dialogs
│   │       │   │       ├── HomeTopBar.kt       # Multi-select & main action top bar
│   │       │   │       ├── MemePhotoGrid.kt    # High-performance AndroidView RecyclerView grid (120Hz)
│   │       │   │       └── ImagePreviewDialog.kt # Full-screen preview with horizontal swipe & zoom gestures
│   │       │   ├── settings/
│   │       │   │   ├── SettingsScreen.kt      # Material 3 preference screen with time & rename dialogs
│   │       │   │   └── SettingsViewModel.kt   # Preference mutation bindings
│   │       │   └── theme/
│   │       │       ├── Color.kt               # AMOLED pure black palette
│   │       │       ├── Theme.kt               # System bar & theme styling
│   │       │       └── Type.kt                # Typography tokens
│   │       └── util/
│   │       │   └── FormatUtils.kt             # Shared file size and date formatting utilities
│   ├── src/test/java/com/pictotop/
│   │   ├── data/MediaRepositoryTempNameTest.kt # Unit tests for temporary bump filename generation
│   │   ├── ui/home/HomeViewModelGroupingTest.kt # Unit tests for 30-minute recency grouping
│   │   └── util/FormatUtilsTest.kt            # Unit tests for size and date formatting
│   └── build.gradle.kts                       # App module configuration
├── .github/workflows/
│   └── build-apk.yml                          # GitHub Actions cloud APK compiler
├── gradle/
│   ├── libs.versions.toml                     # Version catalog
│   └── wrapper/
│       └── gradle-wrapper.properties
├── AGENTS.md                                  # AI agent development guidelines & invariants
├── build.gradle.kts                           # Root Gradle configuration
├── settings.gradle.kts                        # Plugin management & project include
├── DEVELOPMENT.md                             # This developer & AI guide
└── README.md                                  # End-user documentation
```

---

## 4. Building and Testing

### Build via Command Line (or Android Studio)
```bash
./gradlew assembleDebug
```
Output location:
`app/build/outputs/apk/debug/app-debug.apk`

### Run Unit Tests
```bash
./gradlew testDebugUnitTest
```
Note: On Windows, keep the project in an ASCII-only path if running `testDebugUnitTest` via Gradle's forked `TestWorker`.

### Cloud Build (GitHub Actions)
Only pushing a new version tag such as `v1.2.3` starts a build. Tag the commit that contains the release workflow. The Gradle Wrapper uses the project's JetBrains JDK 21 daemon settings. On Windows use `.\gradlew.bat`.

The tag sets `versionName` and `versionCode` (major × 1,000,000 + minor × 1,000 + patch). Use decimal components without leading zeros, minor and patch below 1000, and a positive code within the signed 32-bit range. Untagged local builds retain the default version.

Actions uploads the debug APK for 30 days before running unit tests. Only passing runs publish a GitHub Release with the APK and commit subjects since the highest previous reachable version tag.
