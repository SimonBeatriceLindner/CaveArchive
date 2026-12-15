# Versions and Changelog - CaveArchive

All notable changes to this project will be documented in this file.

---

## [Version 1.2.4] - 2026-12-14

### 🌟 New Features & Enhancements
- **Shared & Public OneDrive Folder Support**:
  - Full support for syncing and uploading to shared or public OneDrive folders not owned by the active user.
  - Upgraded MSAL scope to `Files.ReadWrite.All` and migrated Microsoft Graph API calls to Microsoft Graph SDK v6 `GraphServiceClient` (`drives().byDriveId(...)` and `shares().bySharedDriveItemId(...)` with `Prefer: redeemSharingLink`).
- **Release Build & APK Size Optimization**:
  - Optimized R8 ProGuard keep rules by removing broad class keeps for Microsoft Graph, Kiota, and Guava.
  - Added locale resource filters (`resourceConfigurations += listOf("it", "en")`), shrinking the Release APK size down to ~4.05 MB.

### 🛠️ Bug Fixes
- **OneDrive Personal Folder Resolution Fix**:
  - Fixed 404 "Item Not Found" error when querying subfolders (e.g., `caves`) on OneDrive Personal accounts by correctly handling composite `driveId!itemNumber` item identifiers.

## [Version 1.2.3] - 2026-12-13

### 🌟 New Features
- **Lightweight Mode (Survey Polygon / Legs Only)**:
  - Archive setting option to reduce local storage and network bandwidth usage by up to 95%.
  - Dynamically filters out wall splays (`extend = 2`), photos (`.jpg`/`.png`), audio notes (`.wav`), and 2D drawing files (`.tdr`), keeping only main survey skeleton legs (`extend = -1` / `1`), geopoints (`fixeds`), and text notes (`.txt`).
  - Dedicated yellow **`LIGHT MODE`** badge in setting lists and full QR Code payload encoding (`"l": true`).
- **Real-Time Extraction Progress**:
  - Real-time unzipping percentage progress from 0% to 100% powered by `java.util.zip.ZipFile` uncompressed size tracking.
- **UI & Folder Validation Notice**:
  - Added yellow warning banner in archive settings when the TopoDroid working folder (`distox14.sqlite`) is not yet selected.
  - Standardized sync terminology to **Download**, with `softWrap = false` and Compose `FlowRow` badge wrapping.

### 🛠️ Improvements & Bug Fixes
- **R8 Full Mode & Room Reflection Crash Fix**:
  - Added explicit `-keep` rules in `proguard-rules.pro` to preserve `<init>(...)` constructors for `androidx.work.impl.WorkDatabase_Impl` and all `RoomDatabase` subclasses, preventing reflection crashes in release builds.
- **Dynamic Column Mapping & Data Safety (`copyTempTableToDestDb`)**:
  - Dynamic string-based column name matching (`sc.getColumnIndex(destCol)`) for direct `.sqlite` database imports (e.g. `Shanghai.sqlite`).
  - Completely eliminates 1-column positional shifting issues regardless of SQLite schema variations between raw `.sqlite` files and zipped `survey.sql` dumps.
- **High-Speed Direct File I/O & SAF Fixes**:
  - Resolved infinite hangs/deadlocks at 100% download/save by replacing invalid SAF mode `"wt"` with standard `"w"` mode in `openOutputStream`.
  - High-speed direct File I/O fallback on Primary Storage (`/storage/emulated/0/...`) transferring large DEM files in milliseconds with zero Binder/SAF delays.
- **Silent Background Sync & Startup Control**:
  - Disabled immediate downloads on app launch or settings save (`triggerImmediate = false`).
  - Configured WorkManager periodic download with `ExistingPeriodicWorkPolicy.KEEP` to keep startup background tasks quiet and console logs clean.

---

## [Version 1.2.2] - 2026-03-01

### 🌟 New Features
- **Deterministic Terrain Model (DEM/DTM) & Project File Management**:
  - Comprehensive, case-insensitive support for all terrain and project file formats (`.asc`, `.asc.zip`, `name00001.asc`, `.asci`, `.ascii`, `.tdconfig`).
  - Intelligent remote version matching to automatically download the latest version available.
  - Streaming zip extraction with real-time percentage progress and extracted MB indicator.

### 🛠️ Improvements & Bug Fixes
- **Elimination of Sync Deadlocks during Download & Extraction**:
  - DEM and project file downloading and extraction moved entirely outside of local SQLite database transactions, preventing database locks and network timeouts.
  - Added explicit connection and socket read timeouts (30s) for FTP and HTTP repositories.
- **Safe File Storage & Storage Access Framework (SAF) Writes**:
  - Advanced file saving fallback mechanism with clean stream reopening and truncating output streams (`"wt"`) to prevent database file corruption.
  - File cleanup protection: active local terrain files are never accidentally deleted when updating versions.
- **Startup Stability & Memory Optimizations**:
  - Memory-efficient system log reading on `Dispatchers.IO` using a rolling 500-line buffer with auto-truncation at 512 KB to prevent app ANR/OOM on startup.
  - Complete Android device compatibility via `SimpleDateFormat` and safe MSAL initialization.
  - Added `"sync_channel"` notification channel for proper upload notifications on Android 8+.

---

## [Version 1.2.1] - 2026-02-27

### 🌟 New Features
- **Archive QR Code Generation & Sharing**:
  - High-resolution QR Code generation (512x512) containing archive metadata (Name, Host URL, Repository Type).
  - Native PNG image sharing via messaging and email apps (WhatsApp, Telegram, Quick Share, etc.) using secure `FileProvider`.
- **Camera Scanner with Auto-Fill (ZXing Integration)**:
  - Integrated camera scanner to scan team member QR Codes.
  - Camera orientation locked strictly in **Portrait** mode.
  - Automatic provider type detection (e.g. switching from OneDrive to FTP) and auto-filling Name, Host URL, and credentials.
- **Abstract Multi-Provider Architecture (`RepositoryProvider`)**:
  - Adapter architecture isolating remote repository operations.
  - Native support for **Microsoft OneDrive** (MSAL + Graph API v1.0) and **FTP Servers** (Username/Password authentication via Apache Commons Net).
- **Automatic ZIP Compression & Extraction for DEM/DTM**:
  - Native `.zip` compression for `.asc` terrain files before uploading to reduce bandwidth and cloud storage usage.
  - Automatic `.zip` extraction on download with live percentage progress in console logs before saving to TopoDroid `DTM/` folder.
  - Full backward compatibility for uncompressed terrain files.

### 🛠️ Improvements & Bug Fixes
- **Synchronization Deadlock Fix**:
  - Eliminated infinite hangs and freezes by refactoring sync into 2 distinct phases (Phase 1: Pre-fetch network downloads; Phase 2: Fast in-memory SQLite batch transaction).
  - Removed blocking `runBlocking` calls from stream progress callbacks.
- **HTTP Redirect (302 Found) & Socket Management**:
  - Manual handling of Microsoft Graph 302 redirects to pre-signed Azure CDN URLs without forwarding unnecessary Bearer authorization tokens.
  - Guaranteed socket cleanup via `finally { conn.disconnect() }`.
- **UI & UX Refinements**:
  - Relocated login controls directly into single archive configuration dialogs.
  - Instant settings saving on OK tap with immediate homepage selected archive name updates.
  - Red trashcan button with 5-second hold safety ring for deletion.

---

## [Version 1.2.0] - 2026-02-15
- Complete migration from Google Drive to Microsoft OneDrive (MSAL & Microsoft Graph API v1.0).
- Background periodic sync and offline uploads powered by `WorkManager` and `UploadWorker`.
- Complete removal of all Google Drive and Play Services dependencies.
