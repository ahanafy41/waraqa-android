# Waraqa Android Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build and ship `ورقة — Waraqa Reader` (`io.github.ahanafy41.waraqa`), a standalone offline Arabic OCR book reader and 7-format converter APK for blind Android users (`TalkBack` / `Jieshuo`), embedding unmodified upstream `waraqa v0.1.2` via Chaquopy Python 3.10 bridged to `onnxruntime-android` and `PdfRenderer`.

**Architecture:** Four-layer hybrid native Android architecture: (1) Three-tab Jetpack Compose RTL UI with screen-reader-first line-by-line focus and 5 structured settings sections; (2) Kotlin orchestration (`OcrExecutor` single-worker `Mutex`, `OcrForegroundService` with Android 15 `onTimeout()` + `PARTIAL_WAKE_LOCK`), native bridges (`OrtBridge` with chunked `<= 512 KB` Direct `ByteBuffer` transfer and `MemoryGuard`, `PdfRenderBridge`, `ImageInputSource`), atomic per-page `BookStore`, `WorkManager` SHA-256 model downloader, and verified GitHub Releases in-app updater; (3) Thin Python bridge/shim layer (`shim_loader`, `ort_shim`, `clipper_shim`, `pdf_stubs`, `page_codec`, `book_exporter`, `waraqa_facade`, and 3-file `O(1)` RAM `streaming_pdf_writer` using `fonttools` + bundled `NotoNaskhArabic-Regular.ttf`); (4) Unmodified upstream `vendor/waraqa` (`v0.1.2`, commit `03920c57bfd9389d5ac5b9d358204af5ccfe4758`).

**Tech Stack:** Kotlin `2.0.21`, Jetpack Compose BOM `2024.12.01`, Gradle `8.11.1`, AGP `8.7.3`, Chaquopy `16.0.0` (Python `3.10`, `arm64-v8a`), `onnxruntime-android:1.20.0`, `work-runtime-ktx:2.10.0`, `exifinterface:1.3.7`, `kotlinx-coroutines-android:1.9.0`, `kotlinx-serialization-json:1.7.3`, JUnit `4.13.2`, Python wheels (`opencv-python-headless==4.5.1.48`, `numpy==1.26.2`, `pillow==10.3.0`, `lxml==5.2.1`, `fonttools==4.55.3`), GitHub Actions CI (`ubuntu-24.04`).

**Spec:**
- Architecture & Contracts: [docs/designs/waraqa-android.md](../../designs/waraqa-android.md)
- UI & Accessibility Spec: [docs/specs/ui-accessibility-spec.md](../../specs/ui-accessibility-spec.md)

## Global Constraints

- **Platform & ABI:** Android `minSdk = 26`, `targetSdk = 35`, `arm64-v8a` only, `applicationId = "io.github.ahanafy41.waraqa"`, `LayoutDirection.Rtl` forced everywhere.
- **Production Code Discipline (`CODE-1`–`CODE-3`):** Every authored `.kt` and `.py` file MUST be `<= 150 lines`, every function `<= 30 lines`, one statement per line, nesting depth `<= 3`. Unmodified upstream code resides strictly in gitignored `app/src/main/python/vendor/waraqa/`.
- **Dependencies (`DEP-1`):** Strictly limited to the pinned Gradle/Chaquopy versions and static font (`NotoNaskhArabic-Regular.ttf`) listed in `docs/designs/waraqa-android.md` Layer 4.
- **Security (`SEC-1`–`SEC-4`):** Zero hardcoded secrets or keystore credentials; release signing reads env vars only; HTTPS-only redirects (max 5 hops, reject `http://`); full-file SHA-256 verification from byte 0 on all model and APK downloads; `PathSanitizer` on all filenames/titles; zero book text or user paths in logs.
- **Verification Gate (`TEST-5`):** Every task ends with unit tests passing AND `python3 scripts/check_rules.py app/src/main/java app/src/main/python/bridge tests/python app/src/test/java` exiting `0`.

## Review Focus

1. **Corrupt or password-protected PDF / 50 MP decompression-bomb image via `ACTION_SEND`:** Must fail cleanly with an Arabic error message, recycle bitmaps, and never crash or OOM (`PdfRenderBridge` + `ImageInputSource` + `waraqa_facade`).
2. **Mid-book interruption (Stop button, Android 15 `onTimeout()`, or process kill) followed by Resume after SAF permission expiry:** Must release `PARTIAL_WAKE_LOCK` synchronously on `onTimeout()`, preserve all completed `pages/page_XXXX.json` files, and resume from the exact next page using persistable SAF URI or private fallback copy.
3. **Concurrent `QuickImageScreen` OCR triggered while `OcrForegroundService` is processing a 200-page book:** Must serialize cleanly behind `OcrExecutor` `Mutex` without GIL/ORT race or mid-inference session eviction.
4. **Low-RAM (`totalMem < 5_000_000_000L`) layout eviction + transparent reopen across multiple pages (including custom `--layout-model` path):** Must close the layout `OrtSession` immediately after layout inference inside `OrtBridge.executeRun()` and transparently reopen it on the next page without throwing closed-session errors in unmodified `vendor/waraqa`.
5. **Resumed model/update download receiving HTTP `200 OK` instead of `206`, cross-host `http://` downgrade redirect, or corrupted `.part` file:** Must reject `http://` redirects, truncate `.part` on `200`, delete `.part` on SHA-256 mismatch, and never overwrite an already verified file.

---

### Task 1: Repository Scaffold, Gradle Pinning, Vendor Sync & CI Workflows

**Files:**
- Create: `.gitignore`, `LICENSE`, `NOTICE`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`
- Create: `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/file_paths.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/res/values/themes.xml`
- Create: `app/src/main/res/drawable/ic_launcher_foreground.xml`, `app/src/main/res/drawable/ic_launcher_background.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`, `app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml`
- Create: `app/src/main/assets/fonts/NotoNaskhArabic-Regular.ttf`, `app/src/main/assets/fonts/OFL.txt`
- Create: `scripts/check_rules.py`, `scripts/sync_vendor_waraqa.sh`
- Create: `.github/workflows/android-ci.yml`, `.github/workflows/upstream-sync-check.yml`

**Interfaces:**
- Consumes: Pinned versions and commit SHAs from `docs/designs/waraqa-android.md` Layer 4.
- Produces: Buildable Android project skeleton, idempotent `scripts/sync_vendor_waraqa.sh` fetching commit `03920c57bfd9389d5ac5b9d358204af5ccfe4758`, repo-local `scripts/check_rules.py`, permanent release signing env-var contract (`RELEASE_KEYSTORE_PATH/PASSWORD`, `RELEASE_KEY_ALIAS/PASSWORD`, `RELEASE_CERT_SHA256`), and CI + weekly upstream sync workflows.

- [ ] **Step 1:** Create root Gradle, wrapper properties, `.gitignore`, `LICENSE`, `NOTICE`, and `app/build.gradle.kts` (with env-var release signing config and pinned Chaquopy Python 3.10 wheels).
- [ ] **Step 2:** Create `AndroidManifest.xml`, `file_paths.xml` (`filesDir/exports/`), `strings.xml`, `themes.xml`, adaptive launcher icons (`mipmap-anydpi-v26` + vector drawables), `proguard-rules.pro`, and bundle `NotoNaskhArabic-Regular.ttf` + `OFL.txt`.
- [ ] **Step 3:** Vendor `scripts/check_rules.py` from production-code-discipline and implement `scripts/sync_vendor_waraqa.sh` (exact 40-char SHA assertion + `.vendor_commit` idempotency).
- [ ] **Step 4:** Create `.github/workflows/android-ci.yml` (`gradle/actions/setup-gradle@v4`, `check_rules.py`, `pytest`, `gradle testDebugUnitTest lintDebug assembleDebug`, permanent keystore verification on `v*` tags + `SHA256SUMS.txt` + shred in `always()`) and `.github/workflows/upstream-sync-check.yml`.
- [ ] **Step 5:** Run `bash scripts/sync_vendor_waraqa.sh && test -f app/src/main/python/vendor/waraqa/__init__.py && python3 scripts/check_rules.py scripts` — verify exit `0`.
- [ ] **Step 6:** Initialize Git repository, create public GitHub repo `ahanafy41/waraqa-android`, generate permanent offline PKCS12 keystore (backup to safe location outside Git) and configure GitHub Secrets, and commit Phase 1.

---

### Task 2: Python Shims (`clipper_shim`, `pdf_stubs`, `ort_shim`, `shim_loader`)

**Files:**
- Create: `app/src/main/python/bridge/clipper_shim.py` (`<= 95L`)
- Create: `app/src/main/python/bridge/pdf_stubs.py` (`<= 65L`)
- Create: `app/src/main/python/bridge/ort_shim.py` (`<= 145L`)
- Create: `app/src/main/python/bridge/shim_loader.py` (`<= 65L`)
- Test: `tests/python/test_clipper_shim.py` (`<= 120L`), `tests/python/test_ort_shim.py` (`<= 120L`)

**Interfaces:**
- Consumes: Kotlin `OrtBridge` JNI contract (`openSession`, `getMetadataJson`, `getInputsJson`, `beginRunInput`, `writeRunInputChunk`, `executeRun`, `readRunOutputChunk`, `finishRun`, `closeSession`).
- Produces: `shim_loader.init(ort_bridge, layout_model_path=None) -> bool`, `sys.modules["onnxruntime"]`, `sys.modules["pyclipper"]`, `sys.modules["pypdfium2"]`, `sys.modules["pypdfium2.raw"]`, `sys.modules["pikepdf"]`.

- [ ] **Step 1:** Write failing tests in `tests/python/test_clipper_shim.py` (golden rotated rectangles 0°–360°, CW/CCW winding, zero-perimeter guard, `IoU >= 0.98`) and `tests/python/test_ort_shim.py` (mock `OrtBridge` verifying chunked `<= 512 KB` transfers, 6 dtypes, 0-element shape `(1, 0, 4)`, metadata, and `get_inputs()`).
- [ ] **Step 2:** Run `pytest -q tests/python/test_clipper_shim.py tests/python/test_ort_shim.py` — verify FAIL.
- [ ] **Step 3:** Implement `clipper_shim.py`, `pdf_stubs.py`, `ort_shim.py`, and `shim_loader.py` strictly under line/nesting limits.
- [ ] **Step 4:** Run `pytest -q tests/python/test_clipper_shim.py tests/python/test_ort_shim.py` and `python3 scripts/check_rules.py app/src/main/python/bridge tests/python` — verify exit `0`.
- [ ] **Step 5:** Commit `feat(bridge): add Python ONNX, clipper, and PDF shims`.

---

### Task 3: Python Facade, Page Codec & Streaming Searchable PDF Writer

**Files:**
- Create: `app/src/main/python/bridge/page_codec.py` (`<= 135L`)
- Create: `app/src/main/python/bridge/pdf_stream_core.py` (`<= 130L`)
- Create: `app/src/main/python/bridge/pdf_arabic_font.py` (`<= 140L`)
- Create: `app/src/main/python/bridge/streaming_pdf_writer.py` (`<= 125L`)
- Create: `app/src/main/python/bridge/book_exporter.py` (`<= 140L`)
- Create: `app/src/main/python/bridge/waraqa_facade.py` (`<= 130L`)
- Test: `tests/python/test_facade_and_pdf.py` (`<= 145L`)

**Interfaces:**
- Consumes: `shim_loader.init()`, unmodified `vendor/waraqa`, `NotoNaskhArabic-Regular.ttf`, Kotlin `render_page_cb.renderPageToJpeg(pageNumber: Int): String`.
- Produces: `waraqa_facade.analyze_page_file(image_path, page_number, config_json) -> str`, `read_single_image(image_path, config_json) -> str`, `export_book(book_dir, out_dir, title, formats_json, config_json, render_page_cb) -> str` adhering to pinned JSON envelopes in Spec Layer 3.

- [ ] **Step 1:** Write failing tests in `tests/python/test_facade_and_pdf.py`: verify `shim_loader` + `vendor/waraqa` clean import, lossless `page_codec` roundtrip (`rawRole`, `roleAr`, `isRunningHeader`), unified `read_single_image` envelope, `Image.MAX_IMAGE_PIXELS` bomb rejection returning `CORRUPT_IMAGE` error envelope, and `streaming_pdf_writer` producing a valid PDF whose Arabic text extracts via `pypdf` and deletes temp JPEGs.
- [ ] **Step 2:** Run `pytest -q tests/python/test_facade_and_pdf.py` — verify FAIL.
- [ ] **Step 3:** Implement `page_codec.py`, `pdf_stream_core.py`, `pdf_arabic_font.py`, `streaming_pdf_writer.py`, `book_exporter.py`, and `waraqa_facade.py`.
- [ ] **Step 4:** Run `pytest -q tests/python` and `python3 scripts/check_rules.py app/src/main/python/bridge tests/python` — verify exit `0`.
- [ ] **Step 5:** Commit `feat(bridge): add Waraqa facade, lossless page codec, and streaming Arabic PDF writer`.

---

### Task 4: Domain Models, Security Utilities & Page Range Parser (Kotlin)

**Files:**
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/domain/Models.kt` (`<= 145L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/domain/PathSanitizer.kt` (`<= 95L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/domain/PageRangeParser.kt` (`<= 95L`)
- Test: `app/src/test/java/io/github/ahanafy41/waraqa/domain/PathSanitizerTest.kt` (`<= 95L`)
- Test: `app/src/test/java/io/github/ahanafy41/waraqa/domain/PageRangeParserTest.kt` (`<= 95L`)

**Interfaces:**
- Consumes: `kotlinx.serialization.json`.
- Produces: `@Serializable` `BookMeta`, `UiPage`, `UiBlock`, `OcrConfig`, `MemoryPolicy`, `ExportFormat`, `ModelDescriptor`, `JobProgress`, `ExportFileResult`, `PathSanitizer.sanitizeName(raw)` / `requireInsideDir(base, target)`, `PageRangeParser.parse(expr, totalPages)`.

- [ ] **Step 1:** Write failing JUnit 4 tests in `PathSanitizerTest.kt` (traversal `../`, null bytes, UTF-8 byte clamping `<= 100`, Arabic preservation, empty fallback) and `PageRangeParserTest.kt` (valid/overlapping/reversed/out-of-bounds/empty).
- [ ] **Step 2:** Implement `Models.kt`, `PathSanitizer.kt`, and `PageRangeParser.kt`.
- [ ] **Step 3:** Run `python3 scripts/check_rules.py app/src/main/java/io/github/ahanafy41/waraqa/domain app/src/test/java/io/github/ahanafy41/waraqa/domain` (and `gradle testDebugUnitTest` in CI/local).
- [ ] **Step 4:** Commit `feat(domain): add serializable models, PathSanitizer, and PageRangeParser`.

---

### Task 5: Native ONNX, MemoryGuard, PDF & Image Bridges (Kotlin)

**Files:**
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/bridge/MemoryGuard.kt` (`<= 120L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/bridge/OrtTensorCodec.kt` (`<= 145L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/bridge/OrtBridge.kt` (`<= 150L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/bridge/PdfRenderBridge.kt` (`<= 135L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/bridge/ImageInputSource.kt` (`<= 130L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/bridge/PythonEngineClient.kt` (`<= 130L`)
- Test: `app/src/test/java/io/github/ahanafy41/waraqa/bridge/MemoryGuardAndCodecTest.kt` (`<= 125L`)

**Interfaces:**
- Consumes: `Models.kt`, `onnxruntime-android`, Android `PdfRenderer`, `ExifInterface`, Chaquopy `Python`.
- Produces: Pinned `OrtBridge` JNI methods, `MemoryGuard` (`totalMem < 5_000_000_000L` threshold + `VmRSS` + `onTrimMemory`), `PdfRenderBridge` (`ARGB_8888` + `eraseColor(Color.WHITE)` + persistable SAF + fallback copy), `ImageInputSource` (`inSampleSize` `<= 2400 px` + EXIF), and serialized `PythonEngineClient` (`OcrExecutor` `Mutex`).

- [ ] **Step 1:** Write failing unit tests in `MemoryGuardAndCodecTest.kt` covering `/proc/self/status` `VmRSS` parsing, `totalMem < 5_000_000_000L` tiering, `onTrimMemory` eviction trigger, user `MemoryPolicy` overrides, and `OrtTensorCodec` chunked `<= 512 KB` multi-slot Direct `ByteBuffer` roundtrip + 0-element shapes.
- [ ] **Step 2:** Implement `MemoryGuard.kt`, `OrtTensorCodec.kt`, `OrtBridge.kt` (including automatic post-layout eviction + transparent reopen in `executeRun`), `PdfRenderBridge.kt`, `ImageInputSource.kt`, and `PythonEngineClient.kt`.
- [ ] **Step 3:** Run `python3 scripts/check_rules.py app/src/main/java/io/github/ahanafy41/waraqa/bridge app/src/test/java/io/github/ahanafy41/waraqa/bridge`.
- [ ] **Step 4:** Commit `feat(bridge): add native ONNX, MemoryGuard, PDF, image, and Chaquopy bridges`.

---

### Task 6: Model Manager, Atomic BookStore, SettingsStore & In-App Updater

**Files:**
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/models/ModelManifest.kt` (`<= 115L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/models/FileHasher.kt` (`<= 75L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/models/HttpRangeTransfer.kt` (`<= 135L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/models/ModelDownloadWorker.kt` (`<= 135L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/storage/BookStore.kt` (`<= 145L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/storage/SettingsStore.kt` (`<= 130L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/update/InAppUpdateChecker.kt` (`<= 125L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/update/InAppUpdateInstaller.kt` (`<= 120L`)
- Test: `app/src/test/java/io/github/ahanafy41/waraqa/storage/BookStoreTest.kt` (`<= 125L`)
- Test: `app/src/test/java/io/github/ahanafy41/waraqa/models/ModelDownloadTest.kt` (`<= 135L`)
- Test: `app/src/test/java/io/github/ahanafy41/waraqa/update/InAppUpdateCheckerTest.kt` (`<= 115L`)

**Interfaces:**
- Consumes: `Models.kt`, `PathSanitizer.kt`, Android `WorkManager`, `HttpsURLConnection`, `FileProvider`.
- Produces: Pinned 7-model `ModelManifest` (HF commit `e4832897906b6de6fdbe4245653031ddc70ede33`), `ModelDownloadWorker`, `BookStore` (`meta.json` + atomic `pages/page_XXXX.json`), `SettingsStore` (all Waraqa + UI + update prefs), `InAppUpdateChecker`, `InAppUpdateInstaller`.

- [ ] **Step 1:** Write failing JUnit 4 tests in `BookStoreTest.kt`, `ModelDownloadTest.kt` (injectable `UrlConnectionOpener` verifying `http://` redirect rejection, `206` resume + full-file byte-0 SHA-256, `200` truncate, corrupt `.part` deletion), and `InAppUpdateCheckerTest.kt` (GitHub Release JSON + `SHA256SUMS.txt` parsing & mismatch rejection).
- [ ] **Step 2:** Implement `ModelManifest.kt`, `FileHasher.kt`, `HttpRangeTransfer.kt`, `ModelDownloadWorker.kt`, `BookStore.kt`, `SettingsStore.kt`, `InAppUpdateChecker.kt`, and `InAppUpdateInstaller.kt`.
- [ ] **Step 3:** Run `python3 scripts/check_rules.py app/src/main/java app/src/test/java`.
- [ ] **Step 4:** Commit `feat(storage): add ModelManager, atomic BookStore, SettingsStore, and verified updater`.

---

### Task 7: Background Foreground Service & Job Orchestration

**Files:**
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/service/OcrNotificationFactory.kt` (`<= 105L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/service/BookExportCoordinator.kt` (`<= 125L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/service/BookJobRunner.kt` (`<= 140L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/service/OcrForegroundService.kt` (`<= 145L`)
- Test: `app/src/test/java/io/github/ahanafy41/waraqa/service/BookJobRunnerTest.kt` (`<= 130L`)

**Interfaces:**
- Consumes: `BookStore`, `SettingsStore`, `PdfRenderBridge`, `ImageInputSource`, `PythonEngineClient`, `MemoryGuard`.
- Produces: `OcrForegroundService` (`FOREGROUND_SERVICE_TYPE_DATA_SYNC`, `PARTIAL_WAKE_LOCK`, synchronous non-blocking Android 15 `onTimeout()`, `StateFlow<JobProgress>`), `BookExportCoordinator`.

- [ ] **Step 1:** Write failing unit tests in `BookJobRunnerTest.kt` verifying skip-completed-pages resume, cancellation preserving prior atomic pages, temp image cleanup, and `MemoryGuard` low-RAM layout eviction integration.
- [ ] **Step 2:** Implement `OcrNotificationFactory.kt`, `BookExportCoordinator.kt`, `BookJobRunner.kt`, and `OcrForegroundService.kt`.
- [ ] **Step 3:** Run `python3 scripts/check_rules.py app/src/main/java/io/github/ahanafy41/waraqa/service app/src/test/java/io/github/ahanafy41/waraqa/service`.
- [ ] **Step 4:** Commit `feat(service): add OcrForegroundService with Android 15 onTimeout and resume runner`.

---

### Task 8: Accessible Arabic RTL UI (3 Tabs, Line-by-Line Reader & 5 Settings Sections)

**Files:**
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/theme/WaraqaTheme.kt` (`<= 80L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/components/AccessibleControls.kt` (`<= 135L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/library/AddBookDialog.kt` (`<= 140L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/library/LibraryScreen.kt` (`<= 145L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/ReaderViewModel.kt` (`<= 130L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/ReaderLineList.kt` (`<= 125L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/ReaderControlsBar.kt` (`<= 120L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/JumpToPageDialog.kt` (`<= 95L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/ExportResultsSheet.kt` (`<= 140L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/ReaderScreen.kt` (`<= 115L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/quick/QuickImageViewModel.kt` (`<= 110L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/quick/QuickImageScreen.kt` (`<= 140L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/ModelManagerSection.kt` (`<= 145L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/OcrEnginePrefsSection.kt` (`<= 130L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/ReaderPrefsSection.kt` (`<= 120L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/ExportAndQuickPrefsSection.kt` (`<= 135L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/AppUpdateSection.kt` (`<= 130L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/SettingsViewModel.kt` (`<= 140L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/SettingsScreen.kt` (`<= 100L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/WaraqaApplication.kt` (`<= 95L`)
- Create: `app/src/main/java/io/github/ahanafy41/waraqa/MainActivity.kt` (`<= 135L`)

**Interfaces:**
- Consumes: All Phase 2–4 components via `WaraqaApplication` singleton container; copy and semantics defined verbatim in `docs/specs/ui-accessibility-spec.md`.
- Produces: Complete 3-tab Arabic RTL Jetpack Compose application, `ACTION_SEND` routing (images -> Tab 2, PDFs -> `AddBookDialog`), first-run Model Setup guardrail, and `ToneGenerator` (`STREAM_NOTIFICATION` + silent/DND check + `release()`).

- [ ] **Step 1:** Implement theme & accessible primitives (`WaraqaTheme.kt`, `AccessibleControls.kt`).
- [ ] **Step 2:** Implement Tab 1 Library & Progressive Line-by-Line Reader (`AddBookDialog.kt`, `LibraryScreen.kt`, `ReaderViewModel.kt`, `ReaderLineList.kt`, `ReaderControlsBar.kt`, `JumpToPageDialog.kt`, `ExportResultsSheet.kt`, `ReaderScreen.kt`).
- [ ] **Step 3:** Implement Tab 2 Quick Image OCR (`QuickImageViewModel.kt`, `QuickImageScreen.kt`) and Tab 3 Settings (`ModelManagerSection.kt`, `OcrEnginePrefsSection.kt`, `ReaderPrefsSection.kt`, `ExportAndQuickPrefsSection.kt`, `AppUpdateSection.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`).
- [ ] **Step 4:** Implement `WaraqaApplication.kt` and `MainActivity.kt`.
- [ ] **Step 5:** Run full verification gate locally (`python3 scripts/check_rules.py app/src/main/java app/src/main/python/bridge tests/python app/src/test/java` + `pytest -q tests/python`) and push to GitHub to verify green CI (`testDebugUnitTest`, `lintDebug`, `assembleDebug`) and tagged signed `assembleRelease` APK build.
- [ ] **Step 6:** Commit `feat(ui): add 3-tab accessible Arabic RTL reader, quick image OCR, and 5-section settings`.
