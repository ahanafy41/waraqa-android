# Waraqa Android: Offline Accessible Arabic Book Reader & Converter

*   **Author:** ahanafy41
*   **Status:** Proposed (Final Post-Re-Audit Revision)
*   **Date:** 2026-12-26

--------------------------------------------------------------------------------

## Overview

Waraqa Android is a standalone, offline Android application (Apache-2.0) for blind and visually impaired readers who use TalkBack or Jieshuo (a widely used third-party Android screen reader). It pairs a native **Kotlin + Jetpack Compose Arabic RTL UI** with the unmodified upstream [Waraqa](https://github.com/ieasybooks/waraqa) (`v0.1.2`) Arabic Optical Character Recognition (OCR) Python engine running via **Chaquopy** (an Android Gradle plugin that embeds CPython 3.10 on `arm64-v8a`), bridged to **`onnxruntime-android`** and Android's built-in **`PdfRenderer`**.

The application supports two unified workflows inside one three-tab Arabic RTL interface designed to minimize swipe count:

1.  **Progressive Accessible Reading & Unified Book Conversion:** Add a scanned Arabic PDF or ordered set of page images once. Pages process sequentially in a Foreground Service; as soon as Page 1 finishes, the user reads **line by line** and **page by page** inside the built-in reader with position persistence and semantic navigation across classical Arabic (*turath*) book elements: headings, *matn* (primary core text), *sharh* (commentary text), *marginalia* (side-margin notes), poetry couplets, tables, and footnotes. At any time—or automatically upon completion—the book exports to all seven Waraqa output formats: `TXT`, `Markdown`, `HTML`, `DOCX`, `EPUB`, `JSONL`, and `Searchable PDF`.
2.  **Quick Single-Line / Single-Page Image OCR:** Pick an image or share one from another app (`ACTION_SEND`) to recognize printed Arabic text offline with immediate line-by-line screen-reader focus and one-tap copy/save actions.

Running unmodified upstream Waraqa Python modules while bridging only the four desktop native packages missing from Chaquopy's Android wheel index (`onnxruntime`, `pypdfium2`, `pyclipper`, `pikepdf`) reuses upstream Waraqa's recognition, layout, and export logic across all **6 model roles (7 downloadable ONNX checkpoint files)**—subject to `PdfRenderer` rasterization, `clipper_shim` (`IoU >= 0.98`), and streaming PDF tolerances—without rewriting ~500 KB of classical book rules.

## The Problem

Blind Arabic readers rely on Android phones with TalkBack or Jieshuo to study modern and classical (*turath*) Arabic books, yet most distributed Arabic books exist only as scanned bitmap PDFs:

*   **Inaccessible scans:** Screen readers cannot read bitmap PDF pages.
*   **Cloud OCR and vision-LLM limitations:** Cloud OCR and multimodal vision-LLM APIs require internet access and impose quotas; LLM-based OCR services can also trigger `SAFETY`/`RECITATION` content-policy refusals on classical or religious texts, strip Arabic diacritics (*tashkeel*), or hallucinate repeated text.
*   **Accuracy and layout gaps in existing offline mobile OCR:** Existing offline engines (such as Tesseract 5, reported at ~16.7% Character Error Rate [CER] on printed Arabic books in the upstream Waraqa benchmarks) do not preserve classical page structure (*matn*, *sharh*, footnotes, couplets).
*   **Desktop-only Waraqa tools:** Waraqa's Python CLI and the community `waraqa-gui` PySide6 desktop app target desktop platforms (such as Windows with NVDA, a Windows screen reader) and cannot run natively on Android with TalkBack or Jieshuo.

Waraqa Android addresses these gaps by embedding Waraqa's unmodified Python OCR and book-structuring modules behind a native Android interface engineered specifically for TalkBack and Jieshuo.

## Goals

*   **G1 — Standalone Public APK:** Deliver an open-source (Apache-2.0) Android APK targeting `arm64-v8a` (API 26+ / Android 8.0+, application ID `io.github.ahanafy41.waraqa`, display name **ورقة — Waraqa Reader**) that installs and runs offline with zero external runtime setup (no Termux, no external Python, no API keys).
*   **G2 — Screen-Reader-First Arabic UX:** Pass Android Accessibility Scanner (Google's automated Android accessibility auditing tool) checks and provide predictable Arabic RTL navigation in TalkBack and Jieshuo across three top-level tabs, including individual focusable items for **line-by-line reading**, semantic block role labels attached to block entry lines, audio/haptic cues, minimum `48.dp` touch targets, and throttled progress announcements.
*   **G3 — Progressive Reading + Full 7-Format Conversion:** Let users read Page 1 line by line as soon as Page 1 completes while remaining pages process in a Foreground Service, and export to `TXT`, `Markdown`, `HTML`, `DOCX`, `EPUB`, `JSONL`, and `Searchable PDF`.
*   **G4 — Upstream Waraqa Pipeline Parity & Complete Engine Settings:** Execute upstream Waraqa (`v0.1.2`) unmodified preprocessing, DBNet (Differentiable Binarization text detector) line detection, CTC (Connectionist Temporal Classification) decoding, UAX #9 BiDi (Unicode Bidirectional Algorithm) reconstruction, 20-class *turath* layout rules, tables, couplets, and exporters over native bridges verified for parity (`clipper_shim` `IoU >= 0.98`; on-device golden book `|CER_android - CER_desktop| <= 0.5%`). Expose all user-facing Waraqa CLI configuration flags (`v1`/`v1-int8`, `--page-breaks`, `--page-separator`, `--no-english`, `--no-crop`, `--no-split`, `--page`, optional model toggles, custom local `.onnx` overrides, and reader/audio preferences) in Settings.
*   **G5 — Flexible Offline Model Manager:** Keep ONNX weights out of the APK; download SHA-256-verified checkpoints inside the app via `WorkManager` from an immutable Hugging Face Git commit (`e4832897906b6de6fdbe4245653031ddc70ede33`), offering a one-tap **"تحميل جميع النماذج" (Download All Models)** button plus individual download/delete controls for all **7 ONNX files across 6 model roles**.
*   **G6 — Bounded Mobile Memory & Automated CI:** Run single-worker OCR (`workers = 1` serialized via one Kotlin `Mutex`) with tier-aware ONNX memory management (`setCPUArenaAllocator(false)` + adaptive `layout.onnx` eviction) and build, test, lint, and verify release APKs automatically via GitHub Actions.

## Non-Goals

*   **NG1 — Handwriting, Manuscripts, and Scene Text:** Waraqa v1 models target printed Arabic typography only (~40% CER on manuscripts/handwriting).
*   **NG2 — 32-bit ARM (`armeabi-v7a`) or x86 APKs:** Target `arm64-v8a` only to bound APK size and CI build times.
*   **NG3 — Cloud Sync, Accounts, or Telemetry:** The app collects zero user data, requires no login, and uses the network strictly for two explicit user-controlled actions: (a) downloading ONNX model files and (b) optional in-app release update checks against GitHub Releases (toggleable in Settings).
*   **NG4 — Competing Internal TTS Player:** Blind users run TalkBack or Jieshuo with their preferred Arabic TTS voice; the app exposes focusable semantic text nodes rather than running a competing internal TTS audio stream.
*   **NG5 — Android NDK Cross-Compilation of `pikepdf`, `pypdfium2`, `pyclipper`, or Python `onnxruntime`:** These four libraries are bridged to Android native APIs (`onnxruntime-android`, `PdfRenderer`), pure-NumPy geometry (`clipper_shim`), and a streaming pure-Python PDF writer (`streaming_pdf_writer.py` using `fonttools`).

## Open Questions

None.

## Critical User Journeys (CUJs)

### CUJ 1: First-Time Offline Model Setup

*   **Given:** A blind user installs Waraqa Android for the first time with TalkBack or Jieshuo active and an internet connection.
*   **When:** The app opens to the onboarding Model Setup view (or Tab 3: **الإعدادات والنماذج**), and the user activates **"تحميل جميع النماذج" (Download All Models)** or downloads at least the mandatory core pair (`lines.onnx` + either `v1.onnx` or `v1-int8.onnx`) plus any optional models.
*   **Then:** A `WorkManager` expedited/foreground download worker fetches each selected `.onnx` file via HTTPS from the pinned Hugging Face commit into `filesDir/models/v1/<name>.part` with HTTP `Range` resume, announces progress at 10% milestones, verifies the full-file SHA-256 digest from byte 0 before atomic rename, plays a completion chime, and unlocks the Library tab. Subsequent reading and conversion run offline.

### CUJ 2: Progressive Line-by-Line Reading of a PDF or Multi-Image Book

*   **Given:** Mandatory models (`lines.onnx` + one reader) are installed and the user has a scanned Arabic PDF book (e.g., 200 pages) or a folder of scanned page images.
*   **When:** The user taps **"إضافة كتاب" (Add Book)** in Tab 1 (**المكتبة والقارئ**), selects a PDF or multiple page images via Android Storage Access Framework (SAF, `ACTION_OPEN_DOCUMENT`), optionally enters a page range (`1-20,25`), title, and optional auto-export formats, and starts processing.
*   **Then:** `OcrForegroundService` processes pages sequentially (`workers = 1`). As soon as Page 1 completes, `ReaderScreen` displays each extracted line as an individually focusable row in a `LazyColumn`. Entering a new block prefixes the first line's `contentDescription` with its Arabic semantic role ("عنوان" [heading], "متن" [core text], "شرح" [commentary], "هامش" [footnote], "حاشية" [marginalia], "بيت شعر" [couplet], "جدول" [table], "تعليق" [caption], "كود" [code]). The user swipes line by line, jumps across pages or headings/footnotes, copies any line or full page, and resumes later at the exact persisted `(pageNumber, lineIndex)`.

### CUJ 3: Background Full-Book Conversion & Export (All 7 Formats)

*   **Given:** A book is open in the Library (new or previously read).
*   **When:** The user enables conversion/export for selected formats (`TXT`, `Markdown`, `HTML`, `DOCX`, `EPUB`, `JSONL`, `Searchable PDF`), configures page breaks (`--page-breaks`) and page separator (`--- ص {page} ---` for `TXT`), starts conversion, and locks the phone screen.
*   **Then:** `OcrForegroundService` holds a `PARTIAL_WAKE_LOCK` during active page inference, updates a persistent notification (`صفحة X من Y` — "Page X of Y" — with a **"إيقاف" [Stop]** button), persists each completed page as an independent atomic file (`pages/page_XXXX.json`), and upon completion plays a chime and populates the book's Export Results sheet where the user saves files via SAF (`ACTION_CREATE_DOCUMENT`) or shares them via `FileProvider`.

### CUJ 4: Cancel, Crash Recovery, and Resume Mid-Book

*   **Given:** A 200-page PDF book is converting in `OcrForegroundService` and has completed 45 pages when the user taps **"إيقاف" (Stop)**, Android 15 triggers `onTimeout()`, or the OS kills the process.
*   **When:** The user reopens Waraqa Android and activates **"استئناف" (Resume)** on that book in the Library tab.
*   **Then:** `BookStore` reads `meta.json` (which stores the persistable SAF URI grant or private fallback copy) and scans `pages/page_XXXX.json` to find pages 1–45 intact, then resumes OCR strictly from Page 46 without reprocessing completed pages or losing prior reading progress.

### CUJ 5: Quick Single-Line or Single-Page Image OCR (Including Pre-Setup Guardrail)

*   **Given:** The user selects an image in Tab 2 (**قراءة صورة**) or shares a screenshot/photo from another app via `ACTION_SEND`.
*   **When:** The image arrives at `QuickImageScreen` (with user-configurable full-page `--page`, `--no-crop`, and `--no-split` options).
*   **Then:** If mandatory models are not yet installed, the app announces an Arabic prompt and routes directly to Model Setup. If models are ready, `ImageInputSource` applies EXIF rotation and caps dimensions at `2400 px`, `OcrExecutor` serializes execution against any active background book job, Waraqa extracts text lines, focus moves immediately to Line 1, and one-tap buttons copy the focused line, copy all lines, or save `.txt`.

## Production Code Discipline Constraints

All authored Kotlin, Python bridge, Gradle, and CI files MUST enforce these rules (`production-code-discipline`):

*   **File & Function Length (`CODE-1`):** Maximum **150 lines** per authored source file (`.kt`, `.py`) and **30 lines** per function with single responsibility. Unmodified upstream `waraqa` source files live in an isolated read-only directory (`app/src/main/python/vendor/waraqa/`) excluded from refactoring.
*   **One Statement Per Line (`CODE-2`):** Semicolon or inline-suite statement cramming is forbidden.
*   **Nesting Depth (`CODE-3`):** Maximum control-flow nesting depth of **3**; use early returns and guard clauses.
*   **Feature Isolation (`PLAN-2`):** Every UI screen component, bridge, shim, storage repository, and service lives in its own isolated file connected via typed interfaces.
*   **External Dependencies Gate (`DEP-1`):** Only the pinned dependencies listed in `Technical Plan §5` may be added to Gradle or Chaquopy `pip`.
*   **Security & Stability (`SEC-1`–`SEC-4`):**
    *   `SEC-1`: Zero hardcoded secrets, tokens, or credentials.
    *   `SEC-2`: Catch and handle corrupt PDFs, password-protected PDFs, OOM signals, missing models, and network failures without crashing, releasing native resources and surfacing an Arabic error message naming the cause.
    *   `SEC-3`: Diagnostic logs record app version, OS/device, and stack traces only; extracted book text and personal file paths are strictly excluded.
    *   `SEC-4`: Validate all inputs, enforce `PathSanitizer` (blocking `..`, separators, control chars, null bytes, UTF-8 byte length > 100), and verify full-file SHA-256 checksums on downloaded models.
*   **Testing & Verification Gate (`TEST-1`, `TEST-5`):** Unit tests required for every custom Kotlin and Python bridge component, plus zero-violation pass of repo-local `scripts/check_rules.py` before any phase completes.

## Technical Plan (Architecture)

Waraqa Android uses a four-layer **Hybrid Native + Chaquopy Bridge** architecture. Every layer in the diagram corresponds 1-to-1 with the four numbered architecture subsections below.

```text
+-------------------------------------------------------------------------+
|  Layer 1: Native UI Layer (Kotlin + Jetpack Compose RTL + TalkBack)     |
|  3 Tabs: [Library & Line Reader (+Add/Export)] [Quick Image] [Settings] |
+------------------------------------+------------------------------------+
                                     | StateFlow / Service Intents
+------------------------------------v------------------------------------+
|  Layer 2: Orchestration, Native Bridges & Storage (Kotlin)              |
|  [OcrExecutor (Mutex)] [OcrForegroundService + WakeLock + onTimeout]    |
|  [OrtBridge + OrtTensorCodec + MemoryGuard] [PdfRenderBridge]           |
|  [ImageInputSource] [PathSanitizer] [BookStore (pages/page_XXXX.json)]  |
|  [ModelDownloadWorker (WorkManager + SHA-256)] [SettingsStore]          |
|  [InAppUpdateChecker & InAppUpdateInstaller (GitHub Releases+SHA-256)]  |
+------------------------------------+------------------------------------+
                                     | Chaquopy JNI (Python 3.10 arm64)
+------------------------------------v------------------------------------+
|  Layer 3: Thin Python Shim & Facade Layer (python/bridge/, <=150L/file) |
|  [shim_loader.py] [ort_shim.py] [clipper_shim.py] [pdf_stubs.py]        |
|  [waraqa_facade.py] [page_codec.py] [book_exporter.py]                  |
|  [pdf_stream_core.py] [pdf_arabic_font.py] [streaming_pdf_writer.py]    |
+------------------------------------+------------------------------------+
                                     | Standard Python imports (local dir)
+------------------------------------v------------------------------------+
|  Layer 4: Unmodified Upstream Waraqa Engine (vendor/waraqa/, v0.1.2)    |
|  Chaquopy arm64 wheels: opencv-python-headless, numpy, pillow, lxml +   |
|  pure-Python fonttools. Runs all 6 model roles (7 files) & 6 text/doc   |
|  exporters verbatim via local ModelPaths (filesDir/models/v1/).         |
+-------------------------------------------------------------------------+
```

### Layer 1: Native UI Layer (Three-Tab Screen-Reader-First Arabic RTL)

Consolidating book reading and conversion into one Library workflow keeps navigation to three top-level tabs (`ViewModel`-backed to survive rotation and font-scale changes):

*   **Tab 1 — المكتبة والقارئ (`LibraryScreen` + `AddBookDialog` + `ReaderScreen` + `ExportResultsSheet`):**
    *   `LibraryScreen`: Lists saved books with progress (`45 / 200 صفحة`), resume/stop/delete buttons, and one **"إضافة كتاب" (Add Book)** button opening `AddBookDialog` (SAF picker for PDF or multi-image set, optional page range, title, and optional auto-export formats). Incoming `ACTION_SEND` PDFs open `AddBookDialog` pre-filled with the shared PDF URI.
    *   `ReaderScreen` (split into `ReaderScreen.kt`, `ReaderLineList.kt`, `ReaderControlsBar.kt`, `JumpToPageDialog.kt`, `ReaderViewModel.kt`): Renders each line of the active page as an independent focusable row inside a `LazyColumn`. When a line begins a new semantic block, its `contentDescription` prefixes the Arabic role label (no disruptive `liveRegion` during fast swipes). Controls provide previous/next page, jump to page, jump to next heading/footnote, copy focused line, copy page, and open `ExportResultsSheet` (triggering export to any of the 7 formats and saving via SAF `ACTION_CREATE_DOCUMENT` or sharing via `FileProvider`).
*   **Tab 2 — قراءة صورة (`QuickImageScreen` + `QuickImageViewModel`):**
    *   Handles images picked via SAF or received via `ACTION_SEND`. Exposes toggles for full-page vs single-line (`--page`), auto-crop (`--no-crop`), and line splitting (`--no-split`). Moves focus to Line 1 immediately upon recognition, with one-tap copy line, copy all, or save `.txt`.
*   **Tab 3 — الإعدادات والنماذج (`SettingsScreen` + 5 Semantic Sections + `SettingsViewModel`):**
    Organized into five screen-reader-navigable sections (each headed by `SectionHeading` with `semantics { heading() }`):
    1.  **إدارة النماذج (`ModelManagerSection`):** Lists all **7 ONNX checkpoint files across 6 model roles** with byte sizes, verified SHA-256 status, one-tap **"تحميل جميع النماذج" (Download All Models)**, per-model download/cancel/delete controls, and custom local `.onnx` file pickers (`--model`, `--layout-model`) via SAF copy.
    2.  **إعدادات المحرك والذاكرة (`OcrEnginePrefsSection`):** Active recognizer (`v1.onnx` FP16 default vs `v1-int8.onnx` INT8), optional model toggles (`layout.onnx`, `tables.onnx`, `couplets.onnx`, `english.onnx` / `--no-english`), and memory policy override (`تلقائي حسب ذاكرة الجهاز` [Auto], `توفير ذاكرة دائم` [Always Evict Layout], `إبقاء النماذج في الرام` [Keep Resident]).
    3.  **إعدادات القراءة والوصول الشامل (`ReaderPrefsSection`):** Hide/show running `HEADER`/`PAGE_NUMBER` lines in `ReaderScreen` (default hidden), enable/disable Arabic block-role prefixes on block entry (default enabled), audio completion/error chimes (default enabled, respects silent/DND), subtle haptic vibration on completion (default enabled), and Keep Screen On while reading (default disabled).
    4.  **إعدادات التصدير وقراءة الصور (`ExportAndQuickPrefsSection`):** `--page-breaks` (default `true`), `--page-separator` (default `"--- ص {page} ---"`, applies to `TXT`, empty disables), default export format checkboxes (all 7 formats), and Quick Image defaults (`--page` default `true`, `--no-crop` default `false`, `--no-split` default `false`).
    5.  **التحديثات وحول التطبيق (`AppUpdateSection`):** Toggle weekly automatic in-app update checks (default enabled on Wi-Fi, fully disableable for strict offline use), manual **"التحقق من التحديثات الآن" (Check for Updates Now)** button, current app version & signing fingerprint info, diagnostic log export/clear (sanitized per `SEC-3`), and Apache-2.0 license/credits.

### Layer 2: Orchestration, Native Bridges & Local Storage (Kotlin)

*   **Single Serialized Gate (`OcrExecutor`):** All Python/ONNX calls from `OcrForegroundService` and `QuickImageScreen` run through a single `Mutex` (`workers = 1`) backed by a dedicated single-thread coroutine dispatcher, preventing concurrent Chaquopy GIL / `OrtBridge` races. If `QuickImageScreen` is invoked while a book job is active, it pauses between pages cleanly (waiting on the mutex after the current page finishes) and displays `"في انتظار انتهاء الصفحة الحالية..."` ("Waiting for current page to finish...").
*   **`OcrForegroundService` & `BookJobRunner`:**
    *   Uses `foregroundServiceType="dataSync"` with `ServiceCompat.startForeground(...)` and runtime `POST_NOTIFICATIONS` request on API 33+.
    *   Acquires a `PARTIAL_WAKE_LOCK` (`"waraqa:ocr_job"`) during active page inference and releases it strictly in `finally`, `onDestroy()`, and Android 15's mandatory `Service.onTimeout(startId, fgsType)`. Because `onTimeout()` runs on the main thread with a tight OS deadline, it does **not** wait for any in-flight native ONNX call: it synchronously sets the cancellation flag, releases the wake lock, posts a "توقف مؤقت — اضغط استئناف" ("Paused — tap Resume") notification, and calls `stopSelf()` immediately, relying on already-persisted atomic `pages/page_XXXX.json` files for resume.
    *   Emits `JobProgress` over `StateFlow` and throttles notification/accessibility announcements to page milestones or 10% intervals.
*   **`OrtBridge`, `OrtTensorCodec`, and `MemoryGuard` (Tier-Aware Memory Policy & Exact JNI Contract):**
    *   `OrtBridge` manages `OrtEnvironment` and a `ReentrantReadWriteLock`-protected session map storing `(modelPath, optionsJson, isLayoutRole, session?)` per integer `sessionId`, identifying the layout session by `isLayoutRole` (matched against the active `layout.onnx` or user-chosen `customLayoutPath`, never a hardcoded filename).
    *   **Deterministic Device-Tier Threshold & ORT Options:** Single contiguous threshold `totalMem < 5_000_000_000L` bytes (~4.65 GiB, covering 3 GB and 4 GB phones cleanly while keeping 6 GB+ devices reporting ~5.3–5.7 GiB in the high-RAM tier) OR `ActivityManager.isLowRamDevice`:
        *   **High-RAM tier (`totalMem >= 5_000_000_000L` and not low-RAM):** CPU arena enabled, `setMemoryPatternOptimization(true)` for fixed-shape `layout.onnx` and `false` for variable-width `v1.onnx`; enabled sessions stay resident across pages (~750 MB–1.1 GB peak RSS).
        *   **Low-RAM tier (`totalMem < 5_000_000_000L`, `isLowRamDevice`, user "Always Evict", or runtime `onTrimMemory >= TRIM_MEMORY_RUNNING_LOW` / `MemoryInfo.lowMemory` / `/proc/self/status VmRSS > 65%` of safe app budget):** `setCPUArenaAllocator(false)` disables BFC arena retention (omitting `setMemoryPatternOptimization` since it is a no-op when CPU arena is disabled).
    *   **Automatic Eviction Trigger & Transparent Reload Contract:** Inside `OrtBridge.runSession(sessionId, ...)`, if `MemoryGuard.shouldEvictLayoutAfterPage()` is active, `OrtBridge` automatically closes the layout `OrtSession` immediately after the layout session's `runSession()` returns (before unmodified `analyze_page()` proceeds to `lines.onnx` and `v1.onnx`)—and transparently reopens the native `OrtSession` from its stored `(modelPath, optionsJson)` on the next page's call.
    *   **Pinned Kotlin ↔ Chaquopy JNI Signatures (`OrtBridge.kt` & `OrtTensorCodec.kt`):**
        *   `openSession(modelPath: String, optionsJson: String, isLayoutRole: Boolean): Int`
        *   `getMetadataJson(sessionId: Int): String`
        *   `getInputsJson(sessionId: Int): String` — returns JSON array `[{"name": "image", "shape": [1,3,640,640], "type": "tensor(float)"}]` for `ort_shim._InputDesc(name, shape, type)`.
        *   `beginRunInput(slotIndex: Int, byteLength: Int): Unit` + `writeRunInputChunk(slotIndex: Int, offset: Int, chunk: ByteArray): Unit` — streams tensor bytes from Python `memoryview(arr).cast('B')` in chunks `<= 512 KB` into per-slot disjoint Direct `ByteBuffer` slices (bounding transient ART heap allocations to `<= 512 KB` and eliminating multi-input buffer aliasing).
        *   `executeRun(sessionId: Int, outputNames: Array<String>?, inputNames: Array<String>, inputDtypes: Array<String>, inputShapesJson: String): Array<OrtOutputMeta>` — runs inference wrapping every `OnnxTensor` and `OrtSession.Result` in Kotlin `use {}`, writes output bytes into per-slot output Direct `ByteBuffer`s, and returns `OrtOutputMeta(slotIndex: Int, dtype: String, shape: LongArray, byteLength: Int)`.
        *   `readRunOutputChunk(slotIndex: Int, offset: Int, length: Int): ByteArray` + `finishRun(): Unit` — reads output slices in `<= 512 KB` chunks back to Python NumPy arrays; supports `float32`, `int64`, `int32`, `uint8`, `bool`, `float16`, and 0-element output shapes (e.g., `(1, 0, 4)`).
        *   `releaseLayoutSession(): Unit`, `closeSession(sessionId: Int): Unit`, `closeAll(): Unit`.
*   **`PdfRenderBridge` & `ImageInputSource`:**
    *   `PdfRenderBridge`: Calls `contentResolver.takePersistableUriPermission(uri, FLAG_GRANT_READ_URI_PERMISSION)` on pick (falling back to copying the PDF into `filesDir/books/<bookId>/source.pdf` if the document provider rejects persistable grants). Renders requested 1-based pages via `PdfRenderer` into `Bitmap.Config.ARGB_8888`, calls `bitmap.eraseColor(Color.WHITE)` before `page.render(...)` to prevent black transparent backgrounds, scales by `min(200f / 72f, 2400f / max(page.width, page.height))`, writes a fast uncompressed BMP (or JPEG q=95) to `cacheDir/page_tmp.bmp`, recycles the `Bitmap` immediately, and deletes temp files immediately after page processing (with orphan cleanup on app startup). Catches `SecurityException` (password-protected PDF) and `IOException` (corrupt PDF) with clear Arabic messages.
    *   `ImageInputSource`: Handles single images (`ACTION_SEND`, Quick Image) and multi-image books (persisting ordered copies/URIs in `books/<bookId>/inputs/`), reading EXIF orientation via `ExifInterface`, downscaling large photos (e.g., 50 MP) via `BitmapFactory.Options.inSampleSize` to `maxDim <= 2400 px`, and enforcing `PIL.Image.MAX_IMAGE_PIXELS = 40_000_000` in Python.
*   **`BookStore`, `PathSanitizer`, and `ModelDownloadWorker`:**
    *   `BookStore`: Stores each book in `filesDir/books/<bookId>/` (`bookId` = UUIDv4):
        *   `meta.json`: `bookId`, sanitized `title`, `sourceType` (`"pdf"|"images"`), `persistableUri` / local fallback path, `totalPages`, `requestedPages`, `completedPages` count, `lastReadPage`, `lastReadLineIndex`, `createdAt`, `updatedAt`.
        *   `pages/page_0001.json` ... `pages/page_NNNN.json`: One atomic temp+rename file per completed page (`O(1)` write I/O and `O(1)` random page load in `ReaderScreen`). Each file stores Python's canonical upstream `waraqa.book.Page` JSON dict alongside a lightweight `uiBlocks` projection (`roleAr`, `lines: List<String>`) so `export_book()` reconstructs upstream `Page` objects losslessly and `pages.jsonl` is stream-assembled only on export.
    *   `PathSanitizer`: Strips `..`, `/`, `\`, control characters, and null bytes; clamps UTF-8 byte length to `<= 100` bytes; falls back to `"book_<timestamp>"` if empty; verifies `canonicalPath` stays inside target directory.
    *   `ModelDownloadWorker` (`WorkManager` foreground job): Checks free disk space via `StatFs` (requiring `2 * modelBytes + 50 MB` headroom), downloads from pinned commit URLs via `HttpsURLConnection` with manual redirect handling (max 5 hops, rejecting any `http://` downgrade), handles HTTP `206` (append `.part`), `200` (truncate `.part` and write from 0), and `416` (verify or restart), computes **full-file SHA-256 over `.part` from byte 0** upon completion, and atomically renames to `filesDir/models/v1/<localName>`.
*   **In-App Update Checker & Verified Installer (`InAppUpdateChecker.kt`, `InAppUpdateInstaller.kt`):**
    *   Queries `https://api.github.com/repos/ahanafy41/waraqa-android/releases/latest` over HTTPS when manually triggered or on optional weekly schedule (`WorkManager` with `NetworkType.UNMETERED` default).
    *   Compares release tag/version metadata against `BuildConfig.VERSION_CODE`. If newer, downloads the release's `SHA256SUMS.txt` and `waraqa-android-arm64-v8a.apk` over HTTPS-only redirects into `filesDir/exports/updates/`, verifies the full-file SHA-256 digest, and launches Android's system package installer (`ACTION_VIEW` with `application/vnd.android.package-archive` via `FileProvider` + `REQUEST_INSTALL_PACKAGES`). Because every release APK is signed with the permanent keystore, Android installs updates in place while preserving all books and downloaded models.

### Layer 3: Thin Python Shim & Facade Layer (`app/src/main/python/bridge/`)

`shim_loader.py` runs once before any lazy `import waraqa` inside `waraqa_facade.py`, following this strict 4-step bootstrap order:

1.  Prepend `app/src/main/python/vendor/` to `sys.path`.
2.  Register four shim/stub modules in `sys.modules`:
    *   `sys.modules["onnxruntime"] = ort_shim` (`SessionOptions` supporting `log_severity_level`, `intra_op_num_threads`, `inter_op_num_threads`, `graph_optimization_level`; `InferenceSession` with `get_modelmeta().custom_metadata_map`, `get_inputs()` returning `_InputDesc(name, shape, type)`, `run(output_names, feed_dict)`, and `close()`).
    *   `sys.modules["pyclipper"] = clipper_shim` (`JT_ROUND`, `ET_CLOSEDPOLYGON`, `PyclipperOffset` implementing `AddPath`/`Execute(distance)`). Verified in `waraqa/book/text_lines.py` (`_mini_box` -> `_unclip`), upstream always passes a 4-point rotated rectangle from `cv2.minAreaRect`; `clipper_shim` normalizes signed-area winding order (CW/CCW), guards `perimeter <= 1e-6`, and expands the rectangle symmetrically along its two orthogonal side unit vectors by `distance = area * ratio / perimeter` (producing a clean rectangle approximation to `JT_ROUND` verified at `IoU >= 0.98`, which slightly adds corner padding and never clips Arabic *tashkeel*).
    *   `sys.modules["pypdfium2"]` and `sys.modules["pypdfium2.raw"] = pdf_stubs` (lightweight sentinel stubs allowing `waraqa.book.__init__` / `convert.py` to import cleanly without desktop PDFium because Kotlin `PdfRenderBridge` renders all PDF pages).
    *   `sys.modules["pikepdf"] = pdf_stubs` (lightweight sentinel stub because `streaming_pdf_writer.py` replaces `pikepdf` for Searchable PDF export).
3.  Bind the Kotlin `OrtBridge` singleton into `ort_shim`.
4.  Perform lazy `import waraqa...` strictly inside `waraqa_facade.py` / `book_exporter.py` functions after initialization.

**Facade Operations & Pinned Cross-Boundary JSON Schemas:**

*   **`config_json` Input Schema:** `{"modelsDir": String, "recognizerFile": "v1.onnx"|"v1-int8.onnx", "useLayout": Boolean, "useTables": Boolean, "useCouplets": Boolean, "noEnglish": Boolean, "pageBreaks": Boolean, "pageSeparator": String, "fullPage": Boolean, "noCrop": Boolean, "noSplit": Boolean, "customModelPath": String?, "customLayoutPath": String?, "arabicFontPath": String}`.
*   **Canonical `pages/page_XXXX.json` & `analyze_page_file` / `read_single_image` Unified Output Schema:**
    *   Success envelope: `{"ok": true, "pageNumber": Int, "width": Int, "height": Int, "upstreamPage": { ...lossless Waraqa Page dict... }, "uiBlocks": [{"rawRole": String, "roleAr": String?, "isRunningHeader": Boolean, "lines": [String], "boxes": [[Float, Float, Float, Float]]}]}`.
    *   `read_single_image` always returns this identical envelope (`pageNumber = 1`, `uiBlocks` populated for both `fullPage=true` and `fullPage=false`) so `QuickImageScreen` parses one schema.
*   **Canonical Error Envelope:** `{"ok": false, "errorCode": "MODEL_MISSING"|"CORRUPT_IMAGE"|"OOM"|"INVALID_CONFIG"|"ENGINE_ERROR", "message": String}`.
*   **`meta.json` Schema:** `{"bookId": String, "title": String, "sourceType": "pdf"|"images", "persistableUri": String?, "localSourcePath": String?, "totalPages": Int, "requestedPages": [Int], "completedPages": Int, "status": "QUEUED"|"RUNNING"|"PAUSED"|"COMPLETED"|"ERROR", "lastReadPage": Int, "lastReadLineIndex": Int, "createdAtEpochMs": Long, "updatedAtEpochMs": Long}`.
*   **`waraqa_facade.py` (Three Entry Points):**
    1.  `analyze_page_file(image_path: str, page_number: int, config_json: str) -> str`
    2.  `read_single_image(image_path: str, config_json: str) -> str`
    3.  `export_book(book_dir: str, out_dir: str, title: str, formats_json: str, config_json: str, render_page_cb: Any) -> str` — `render_page_cb` exposes `renderPageToJpeg(pageNumber: Int): String` (temp JPEG path owned and deleted by `streaming_pdf_writer.py` immediately after embedding each page); returns `{"ok": true, "files": [{"format": String, "path": String}]}`.
*   **Streaming Searchable PDF (`pdf_stream_core.py`, `pdf_arabic_font.py`, `streaming_pdf_writer.py` — `O(1)` RAM):** Replaces `pikepdf` and Android `PdfDocument`. Uses a bundled static Arabic TrueType font (`app/src/main/assets/fonts/NotoNaskhArabic-Regular.ttf`, SIL OFL 1.1, copied to `filesDir/fonts/` on first run) so `pdf_arabic_font.py` generates a valid CIDFontType2 subset + exact `/ToUnicode` CMap via `fonttools`, `pdf_stream_core.py` writes PDF 1.4 objects and xref table incrementally to disk, and `streaming_pdf_writer.py` embeds one page JPEG XObject + post-`fix_book()` `3 Tr` invisible Arabic text stream at a time and deletes each temp JPEG immediately.

**20-Class Turath Layout to Arabic Screen-Reader Role Mapping (`page_codec.py`):**

| Upstream Waraqa `Role` / Layout Class | Arabic Announcement Prefix | English Gloss |
| :--- | :--- | :--- |
| `HEADING` (`title`, `section_header`) | `عنوان` | Heading |
| `MATN` (`matn`) | `متن` | Core classical text |
| `SHARH` (`sharh`) | `شرح` | Commentary |
| `BODY` (`text`, `list_item`, `formula`) | *(none — default body flow)* | Body text |
| `FOOTNOTE` (`footnote`) | `هامش` | Footnote |
| `MARGINALIA` (`marginalia`) | `حاشية` | Side marginalia |
| `VERSE` (couplets) | `بيت شعر` | Poetry couplet |
| `TABLE` (`table`) | `جدول` | Table |
| `CAPTION` (`caption`) | `تعليق` | Figure/table caption |
| `CODE` (`code`) | `كود` | Code block |
| `HEADER` / `PAGE_NUMBER` (`page_header`, `page_footer`) | `ترويسة` / `رقم صفحة` *(hidden by default in Reader, toggleable in Settings)* | Running header / page number |

### Layer 4: Unmodified Upstream Waraqa Engine (`vendor/waraqa/`) & Pinned Dependencies (`DEP-1`)

Upstream `ieasybooks/waraqa` (`v0.1.2`, commit `03920c57bfd9389d5ac5b9d358204af5ccfe4758`) is fetched by `scripts/sync_vendor_waraqa.sh` into `app/src/main/python/vendor/waraqa/` (gitignored; synced automatically in CI and locally before Gradle builds) with Apache-2.0 `LICENSE` and `NOTICE` intact. Local model paths are passed directly through upstream `ModelPaths` (`filesDir/models/v1/`), so `huggingface_hub` is never imported or invoked at runtime.

**Bundled Static Asset:**
*   `app/src/main/assets/fonts/NotoNaskhArabic-Regular.ttf` (SIL Open Font License 1.1, static TTF ~165 KB) — used by `pdf_arabic_font.py` for deterministic Searchable PDF Arabic `/ToUnicode` CMap embedding across Android 8–15 and Ubuntu CI.

**Pinned Build & Runtime Versions (`DEP-1`):**

*   **Build Tooling:** Gradle `8.11.1` (invoked via `gradle/actions/setup-gradle@v4` in CI and local wrapper), AGP (Android Gradle Plugin) `8.7.3`, Kotlin `2.0.21`, Compose Compiler plugin `2.0.21`, Kotlin Serialization plugin `2.0.21`, Chaquopy `16.0.0` (Python `3.10`, `abiFilters "arm64-v8a"`).
*   **Android Gradle Dependencies:**
    *   `com.microsoft.onnxruntime:onnxruntime-android:1.20.0`
    *   `androidx.compose:compose-bom:2024.12.01` (`ui`, `material3`, `material-icons-extended`)
    *   `androidx.activity:activity-compose:1.9.3`
    *   `androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7`
    *   `androidx.core:core-ktx:1.15.0`
    *   `androidx.work:work-runtime-ktx:2.10.0`
    *   `androidx.exifinterface:exifinterface:1.3.7`
    *   `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0`
    *   `org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3`
    *   Test: `junit:junit:4.13.2`, `org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0`
*   **Chaquopy Python 3.10 `arm64-v8a` Wheels (verified on `chaquo.com/pypi-13.1`):**
    *   `opencv-python-headless==4.5.1.48` (`opencv_python_headless-4.5.1.48-2-cp310-cp310-android_24_arm64_v8a.whl`)
    *   `numpy==1.26.2` (pinned `<2` to match Chaquopy OpenCV wheel ABI)
    *   `pillow==10.3.0`
    *   `lxml==5.2.1`
    *   `fonttools==4.55.3` (pure Python, required by `pdf_arabic_font.py` for Arabic `/ToUnicode` CMap generation)

**Pinned ONNX Model Catalog (`ModelManifest.kt` — HF Commit `e4832897906b6de6fdbe4245653031ddc70ede33`):**

Base URL: `https://huggingface.co/ieasybooks-org/waraqa/resolve/e4832897906b6de6fdbe4245653031ddc70ede33/`

| Model Role | HF Relative Path | Local File (`filesDir/models/v1/`) | Bytes | Mandatory? | SHA-256 Digest |
| :--- | :--- | :--- | ---: | :--- | :--- |
| Recognizer (FP16) | `models/v1.onnx` | `v1.onnx` | 24,262,301 | One recognizer required | `4b365feb518204c465543c94174d839234c07d3f00444d1ed9b7d963ee3b65d5` |
| Recognizer (INT8) | `models/v1-int8.onnx` | `v1-int8.onnx` | 14,430,201 | Alternative recognizer | `37acb6288f5d557b0dbf16cbd864baa7aedd6cd10e630fbf8f4f2b5ce5b9f8a6` |
| Line Detector | `book/lines.onnx` | `lines.onnx` | 4,826,590 | Yes | `6e58ad7b36ebe196f8dfabc26bb5a47e2dde247d8aba0c084149a00ef67af85e` |
| Turath Layout | `book/layout.onnx` | `layout.onnx` | 171,773,250 | Optional | `5ce841cb310364d095f77e3093f5c105f87ee31292b3699cc8827713740b399e` |
| Tables | `book/tables.onnx` | `tables.onnx` | 7,758,305 | Optional | `d57a942af6a2f57d6a4a0372573c696a2379bf5857c45e2ac69993f3b334514b` |
| Couplets | `book/couplets.onnx` | `couplets.onnx` | 7,651,657 | Optional | `dde9a28ca81d40702cce02293f76321425727a976eb74cddb74b15693f649139` |
| English Fallback | `book/english.onnx` | `english.onnx` | 7,851,242 | Optional | `4fe33db7096d5f684c4432f857f395c82a6cdfae783bee493aff207ee1e888fb` |

## Alternatives Considered

### Alternative A: Pure Kotlin Rewrite of Waraqa (With or Without OpenCV)

*   **Pros:** Smaller APK (~30–55 MB), lower baseline RAM (~60–100 MB less without CPython), faster cold start without Python initialization.
*   **Cons:** Rewriting ~500 KB of upstream classical Arabic book analysis (`rules.py`, `book_rules.py`, `footnotes.py`, `tables.py`, `couplets.py`, `export.py`, `epub.py`) introduces high regression risk on *tashkeel*, reading order, and *turath* structure, and forces splitting delivery across multiple releases without full 6-model support in v1.0.
*   **Reason for Rejection:** Direct verification showed Chaquopy provides Python 3.10 `arm64-v8a` wheels for `opencv-python-headless`, `numpy`, `pillow`, and `lxml`. Preserving upstream OCR and book-structuring parity across all 6 model roles in v1.0 outweighs saving ~40 MB of one-time APK download size.

### Alternative B: Unbridged Chaquopy `pip install waraqa`

*   **Pros:** Zero shim code required.
*   **Cons:** Direct HTTP checks against `https://chaquo.com/pypi-13.1/` returned 404 for `onnxruntime`, `pikepdf`, `pyclipper`, and `pypdfium2`. Cross-compiling QPDF, PDFium, and Python `onnxruntime` for Android NDK adds high maintenance overhead and slow CI compilation times.
*   **Reason for Rejection:** Technical packaging infeasibility for reproducible CI; bridging the four missing libraries to native Android APIs and pure Python eliminates NDK cross-compilation completely.

### Alternative C: Searchable PDF via Android `android.graphics.pdf.PdfDocument`

*   **Pros:** Zero extra Python PDF code; uses Android SDK directly.
*   **Cons:** `PdfDocument` buffers every finished page bitmap in native RAM until `writeTo()`, causing OOM on 200+ page scanned books. In addition, Skia's PDF backend drops `alpha = 0` invisible text and does not emit PDF `3 Tr` streams with reliable Arabic logical `/ToUnicode` CMaps.
*   **Reason for Rejection:** Unacceptable OOM risk on large books and broken Arabic text searchability; replaced by `streaming_pdf_writer.py` writing one page at a time to disk in `O(1)` RAM with `3 Tr` and `fonttools` `/ToUnicode` CMaps.

### Alternative D: Bundling Core ONNX Models Inside the APK vs. On-Demand Download

*   **Pros:** Works offline immediately after APK install with zero first-run download step.
*   **Cons:** Bundling even the minimal pair (`v1.onnx` + `lines.onnx` = 29.1 MB) pushes APK size past 130 MB; bundling all 7 files (~238.6 MB) exceeds Play Store base APK limits (200 MB) and forces users to re-download weights on every app update.
*   **Reason for Rejection:** On-demand `WorkManager` downloads keep app updates light (~85–105 MB) and let users choose between all 7 files or only the models they need.

### Alternative E: Local Web UI / Mini-App Over Termux or proot

*   **Pros:** Runs upstream Python CLI directly on a developer phone.
*   **Cons:** Requires every end user to install Termux, Linux proot, Python, and a background server—impractical for non-technical blind users and incompatible with standard APK distribution.
*   **Reason for Rejection:** Violates G1 (standalone installable Android APK).

### Alternative F: SQLite / Room Database for Page Storage

*   **Pros:** Supports FTS5 full-text search across thousands of books.
*   **Cons:** Adds Room/KSP (Kotlin Symbol Processing) build dependencies and migration overhead for sequential per-page workloads.
*   **Reason for Rejection:** Per-page atomic files (`pages/page_XXXX.json`) + `meta.json` give `O(1)` writes, `O(1)` random page reads, zero external DB dependencies (`DEP-1`), and direct lossless compatibility with upstream `waraqa.book.Page`.

## Risks & Mitigations

| Risk | Impact | Mitigation |
| :--- | :--- | :--- |
| **OOM / `lmkd` kill on 3–4 GB RAM phones running `layout.onnx` (172 MB -> 350–600 MB runtime RSS) + Chaquopy** | Crash mid-book | Device-tier memory policy: `setCPUArenaAllocator(false)` + automatic stage-sequenced eviction of `layout.onnx` on `<= 4 GB` / `isLowRamDevice` or `onTrimMemory` / `VmRSS` threshold; single-worker `Mutex`; immediate `Bitmap.recycle()`. |
| **ART heap OOM from repeated JNI tensor copies (`ort_shim` <-> `OrtBridge`)** | GC freeze or `OutOfMemoryError` | Reuse a single Direct `ByteBuffer` inside `OrtTensorCodec`, enforce `use {}` disposal on all `OnnxTensor`/`OrtSession.Result` handles, and benchmark peak JVM heap on a 10-page classical book in Phase 2. |
| **Android 15 `dataSync` Foreground Service 6-hour cap & screen-off Doze stall** | Conversion stalls or throws `RemoteServiceException` | Hold `PARTIAL_WAKE_LOCK` only during active page inference; implement `Service.onTimeout()` to checkpoint completed page, release wake lock, call `stopSelf()`, and notify user to resume seamlessly from next page. |
| **SAF URI permission expiry after process death or reboot** | Resume fails with `SecurityException` | Call `takePersistableUriPermission()` immediately on pick; if provider denies persistable grants, copy source file into app-private `filesDir/books/<bookId>/` with disk-space pre-check. |
| **Upstream Hugging Face model edits breaking pinned SHA-256** | New installs fail model verification | Pin URLs to immutable HF Git commit `e4832897906b6de6fdbe4245653031ddc70ede33`; reject `http://` redirect downgrades; hash complete `.part` file from byte 0 after HTTP `Range` resume. |
| **Untrusted 50 MP photo or decompression bomb via `ACTION_SEND`** | Instant OOM in Pillow/OpenCV | Downscale all input images via `BitmapFactory.inSampleSize` to `<= 2400 px` before Python and enforce `PIL.Image.MAX_IMAGE_PIXELS = 40_000_000`. |
| **Arabic Searchable PDF CMap/BiDi extraction mismatch** | Search/copy in external PDF viewers breaks | Generate explicit PDF `3 Tr` streams + `fonttools` `/ToUnicode` CMaps in `streaming_pdf_writer.py`; verify extracted Arabic text via automated PDF text-extraction test in CI. |
| **Upstream `waraqa` transitive import breakage or Chaquopy wheel ABI mismatch** | App crashes on Python startup | Pin `numpy==1.26.2` (`<2`) for OpenCV wheel ABI; pin `vendor/waraqa` to commit `03920c5` with tarball SHA-256 check; depend only on public `waraqa` APIs in `waraqa_facade.py`; run weekly `upstream-sync-check.yml` to test upstream updates in draft PRs before merging. |
| **Release signing key loss or mismatch across updates** | Android rejects in-place APK upgrades, forcing uninstall and losing saved books and downloaded models | Generate one permanent PKCS12 release keystore once (valid 10,000 days) stored offline by the maintainer and in GitHub Secrets (`RELEASE_KEYSTORE_BASE64`); fail `v*` release workflows if signing secrets are missing or SHA-256 signing fingerprint mismatches. |

## Non-Functional Requirements

*   **Security & Privacy (`SEC-1`–`SEC-4`):**
    *   Offline OCR and reading after model download; zero analytics, accounts, or telemetry.
    *   HTTPS-only model downloads from pinned commit URLs with full-file SHA-256 verification before atomic rename; `StatFs` storage pre-check before download.
    *   `FileProvider` authority `${applicationId}.fileprovider` restricted exclusively to read-only grants inside `filesDir/exports/`.
    *   `PathSanitizer` enforced on all titles, export filenames, and page ranges; diagnostic logs exclude extracted text and personal paths.
*   **Performance & Storage Budgets:**
    *   APK download size target: `<= 105 MB` (`arm64-v8a` only); on-device storage footprint with all 7 models: `~350–450 MB`.
    *   Cold-start Page-1 time-to-first-line (2022+ Cortex-A78 class mid-range ARM64, `v1.onnx` + `lines.onnx` + `layout.onnx`, budgeted ~1.5–3s one-time Python init + model load): `<= 20 seconds`; warm per-page latency: `<= 6 seconds` (`v1-int8` without layout `<= 3 seconds`).
*   **Accessibility Compliance:**
    *   Arabic RTL layout throughout, explicit `contentDescription` on every interactive control, minimum `48.dp` touch targets, `heading()` semantics on section titles, individual focusable lines in `ReaderLineList`, block-role prefixes attached to first-line semantics, and throttled progress announcements (10% / page milestones) to reduce TalkBack and Jieshuo speech-queue congestion.
*   **Build, Signing, Rollout & Rollback:**
    *   GitHub Actions CI (`ubuntu-24.04`, Temurin JDK 17, Python 3.10) runs repo-local `scripts/check_rules.py`, `pytest`, and `./gradlew testDebugUnitTest lintDebug assembleDebug` on every push/PR.
    *   **Permanent Release Signing Key (`SEC-1` Compliant):** One permanent PKCS12 keystore (RSA 4096, 10,000-day validity) is generated once offline by the maintainer (backed up outside Git) and stored in GitHub Secrets (`RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`, `RELEASE_CERT_SHA256`). `app/build.gradle.kts` reads signing credentials exclusively from environment variables (zero secrets in source). Tagged `v*` release builds fail fast if secrets are missing or the signing certificate SHA-256 fingerprint does not match, guaranteeing reliable in-place Android upgrades without losing saved books or models.
    *   **Automated Weekly Upstream Sync:** `.github/workflows/upstream-sync-check.yml` checks `ieasybooks/waraqa` and `ieasybooks-org/waraqa` weekly, tests any new upstream commit + model hashes against the full test suite, and opens a draft PR only when changes are detected, leaving production releases pinned and unaffected until reviewed.
    *   Models are versioned under `filesDir/models/v1/` so corrupted files can be redownloaded and replaced atomically without affecting saved books.

## Additional Resources

*   [Upstream Waraqa OCR Repository (`v0.1.2`, Apache-2.0)](https://github.com/ieasybooks/waraqa)
*   [Upstream Waraqa ONNX Model Checkpoints](https://huggingface.co/ieasybooks-org/waraqa)
*   [Reference Accessible Desktop Wrapper (`waraqa-gui`)](https://github.com/kamalyaser31/waraqa-gui)

## Future Improvements

*   **Cross-Book Full-Text Search:** Evaluate Android native SQLite FTS5 if users store >100 converted books.
*   **Hardware Acceleration Toggle (NNAPI / XNNPACK):** Benchmark ONNX Runtime XNNPACK / Android NNAPI (Neural Networks API) execution providers after verifying zero CER regression against `CPUExecutionProvider`.

--------------------------------------------------------------------------------

## Detailed Implementation Plan

All authored files follow `Production Code Discipline Constraints` (`CODE-1`–`CODE-3`, `SEC-1`–`SEC-4`, `TEST-1`, `TEST-5`) inside `/root/workspace/waraqa-android/`. Monolithic screens, services, and facades are pre-split so every authored file stays strictly `<= 150 lines`. Work proceeds in 5 incremental, buildable phases.

### Target Files to Create/Modify

#### Phase 1: Project Scaffold, Tooling, Upstream Vendor Sync & CI Pipeline

1.  **`settings.gradle.kts`** (Create, `<= 40L`) — Configure Google, MavenCentral, and Chaquopy plugin repositories; include `:app`.
2.  **`build.gradle.kts`** (Create, `<= 35L`) — Pin AGP `8.7.3`, Kotlin `2.0.21`, Compose `2.0.21`, Serialization `2.0.21`, Chaquopy `16.0.0`.
3.  **`gradle.properties`** (Create, `<= 30L`) — Enable AndroidX, non-transitive R classes, Kotlin style, and JVM heap settings (`-Xmx3072m`).
4.  **`gradle/wrapper/gradle-wrapper.properties`** (Create, `<= 15L`) — Pin Gradle `8.11.1-bin.zip`; CI uses `gradle/actions/setup-gradle@v4` with `gradle-version: 8.11.1` so no binary `gradle-wrapper.jar` is committed.
5.  **`.gitignore`** (Create, `<= 40L`) — Ignore `.gradle/`, `build/`, `local.properties`, `*.keystore`, `*.jks`, and synced `app/src/main/python/vendor/waraqa/`.
6.  **`app/build.gradle.kts`** (Create, `<= 130L`) — Set `applicationId = "io.github.ahanafy41.waraqa"`, `minSdk = 26`, `targetSdk = 35`, `abiFilters += "arm64-v8a"`, `isMinifyEnabled = false`, `buildConfig = true`, environment-variable-driven `signingConfigs.create("release")` (`RELEASE_KEYSTORE_PATH`, `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` — zero hardcoded secrets per `SEC-1`), Chaquopy Python `3.10` pinned wheels (`opencv-python-headless==4.5.1.48`, `numpy==1.26.2`, `pillow==10.3.0`, `lxml==5.2.1`, `fonttools==4.55.3`), and pinned Android/JUnit 4 (`4.13.2`) dependencies.
7.  **`app/proguard-rules.pro`** (Create, `<= 30L`) — Keep `OrtBridge` and `OrtOutputMeta` JNI/Chaquopy reflection signatures for future R8 opt-in.
8.  **`app/src/main/AndroidManifest.xml`** (Create, `<= 85L`) — Declare `INTERNET`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `REQUEST_INSTALL_PACKAGES` (for verified in-app APK upgrades), `android:supportsRtl="true"`, `MainActivity` (`ACTION_SEND` for `image/*`, `application/pdf`), `OcrForegroundService`, and `FileProvider` (`${applicationId}.fileprovider`).
9.  **`app/src/main/res/xml/file_paths.xml`** (Create, `<= 20L`) — Restrict `FileProvider` read-only URI grants strictly to `filesDir/exports/` (including `filesDir/exports/updates/` for verified APK installs).
10. **`app/src/main/res/values/strings.xml`** (Create, `<= 135L`) — Arabic RTL strings (app name `ورقة — Waraqa Reader`, 3 tab titles, 5 settings section titles, accessibility descriptions, notification labels, error templates).
11. **`app/src/main/res/values/themes.xml`** (Create, `<= 25L`) — Base Material3 NoActionBar Android theme referenced by `AndroidManifest.xml`.
12. **`app/src/main/res/drawable/ic_launcher_foreground.xml`**, **`ic_launcher_background.xml`**, **`app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`**, and **`ic_launcher_round.xml`** (Create, `<= 30L` each) — Adaptive launcher icon resources required by AAPT2.
12b. **`app/src/main/assets/fonts/NotoNaskhArabic-Regular.ttf`** (Bundle — SIL OFL 1.1 static TTF) + **`app/src/main/assets/fonts/OFL.txt`** — Static Arabic font for deterministic Searchable PDF `/ToUnicode` CMap embedding.
13. **`scripts/sync_vendor_waraqa.sh`** (Create, `<= 65L`) — Shallow-fetch exact 40-char commit `03920c57bfd9389d5ac5b9d358204af5ccfe4758` from `https://github.com/ieasybooks/waraqa.git` (`git init` + `git fetch --depth 1` + `git rev-parse HEAD` exact SHA assertion), check `.vendor_commit` for idempotency, extract `src/waraqa/`, `LICENSE`, and `NOTICE` into `app/src/main/python/vendor/waraqa/`, and remove `.git`/temp files.
14. **`scripts/check_rules.py`** (Create — vendored copy of the production-code-discipline verifier) — Enforces `CODE-1`–`CODE-3` and `SEC-1`–`SEC-4` identically in local development and GitHub Actions CI.
15. **`.github/workflows/android-ci.yml`** (Create, `<= 140L`) — On `ubuntu-24.04` with Temurin JDK 17, `gradle/actions/setup-gradle@v4` (`gradle-version: 8.11.1`), and Python 3.10: run `python3 scripts/check_rules.py app/src/main/java app/src/main/python/bridge tests/python app/src/test/java`, install `pytest numpy==1.26.2 opencv-python-headless==4.10.0.84 pillow==10.3.0 lxml==5.2.1 fonttools==4.55.3 pyclipper pypdf`, run `scripts/sync_vendor_waraqa.sh`, run `pytest -q tests/python`, run `gradle testDebugUnitTest lintDebug assembleDebug` on pushes/PRs; on `v*` release tags decode `RELEASE_KEYSTORE_BASE64` into a temp file, verify signing cert SHA-256 against `RELEASE_CERT_SHA256`, fail fast if secrets are missing, run `gradle assembleRelease`, generate `SHA256SUMS.txt`, upload signed `arm64-v8a` APK + `SHA256SUMS.txt` to GitHub Releases, and shred the temp keystore in an `if: always()` step.
15b. **`.github/workflows/upstream-sync-check.yml`** (Create, `<= 95L`) — Weekly scheduled workflow (`cron: '0 6 * * 1'`) plus manual `workflow_dispatch`: query latest commit/release of `ieasybooks/waraqa` and `ieasybooks-org/waraqa`, compare against pinned commits in `sync_vendor_waraqa.sh` and `ModelManifest.kt`, and if newer, test compatibility (`pytest` + `gradle testDebugUnitTest`) and open a draft PR with updated pins and SHA-256 digests without modifying `main`.

#### Phase 2: Python Shims, Facade, Streaming PDF Writer & Native Bridges

16. **`app/src/main/python/bridge/clipper_shim.py`** (Create, `<= 95L`) — Implement `JT_ROUND`, `ET_CLOSEDPOLYGON`, and `PyclipperOffset` via CW/CCW signed-area winding normalization, zero-perimeter guards, and orthogonal rectangle side expansion (`IoU >= 0.98`).
17. **`app/src/main/python/bridge/pdf_stubs.py`** (Create, `<= 65L`) — Sentinel stubs for `pypdfium2`, `pypdfium2.raw`, and `pikepdf` so unmodified `waraqa.book` imports succeed without desktop binaries.
18. **`app/src/main/python/bridge/ort_shim.py`** (Create, `<= 145L`) — Implement `SessionOptions`, `ModelMeta`, `InputDesc(name, shape, type)`, and `InferenceSession` delegating `openSession(path, opts, isLayoutRole)`, `getMetadataJson`, `getInputsJson`, chunked `<= 512 KB` input/output Direct-buffer transfer (`beginRunInput`, `writeRunInputChunk`, `executeRun`, `readRunOutputChunk`, `finishRun`), and `closeSession` to Kotlin `OrtBridge`.
19. **`app/src/main/python/bridge/shim_loader.py`** (Create, `<= 65L`) — Enforce strict 4-step bootstrap: `sys.path` vendor prepend -> register `onnxruntime`, `pyclipper`, `pypdfium2`, `pypdfium2.raw`, `pikepdf` -> bind `OrtBridge` -> expose `is_initialized()`.
20. **`app/src/main/python/bridge/page_codec.py`** (Create, `<= 135L`) — Lossless `waraqa.book.Page` <-> JSON dict serialization plus 20-class-to-Arabic `uiBlocks` projection (`rawRole`, `roleAr`, `isRunningHeader`, `lines`, `boxes`).
21a. **`app/src/main/python/bridge/pdf_stream_core.py`** (Create, `<= 130L`) — Incremental PDF 1.4 object writer, JPEG XObject stream encoder, and xref/trailer generator in `O(1)` RAM.
21b. **`app/src/main/python/bridge/pdf_arabic_font.py`** (Create, `<= 140L`) — Load bundled `NotoNaskhArabic-Regular.ttf` via `fonttools`, subset glyphs, and emit CIDFontType2 + `/ToUnicode` CMap objects for searchable Arabic Unicode text.
21c. **`app/src/main/python/bridge/streaming_pdf_writer.py`** (Create, `<= 125L`) — Coordinate per-page `render_page_cb.renderPageToJpeg(pageNum)` -> `pdf_stream_core` + `pdf_arabic_font` + `3 Tr` scaled line streams, deleting each temp JPEG immediately.
22. **`app/src/main/python/bridge/book_exporter.py`** (Create, `<= 140L`) — Load `pages/page_XXXX.json`, run `waraqa.book.book_rules.fix_book()`, and export requested formats (`txt`, `md`, `html`, `docx`, `epub`, streaming `jsonl`, and `searchable_pdf` via `streaming_pdf_writer.py` + `render_page_cb`) returning `{"ok": true, "files": [{"format": ..., "path": ...}]}`.
23. **`app/src/main/python/bridge/waraqa_facade.py`** (Create, `<= 130L`) — Three Kotlin entry points (`analyze_page_file`, `read_single_image`, `export_book`) using pinned JSON schemas, lazy public `vendor/waraqa` imports, local `ModelPaths`, `Image.MAX_IMAGE_PIXELS = 40_000_000`, and canonical error envelopes.
24. **`app/src/main/java/io/github/ahanafy41/waraqa/bridge/MemoryGuard.kt`** (Create, `<= 120L`) — Read `ActivityManager.MemoryInfo` (`totalMem < 5_000_000_000L`, `lowMemory`, `isLowRamDevice`), parse `/proc/self/status` `VmRSS`, handle `onTrimMemory`, and respect user memory-mode override (`AUTO`, `ALWAYS_EVICT`, `KEEP_RESIDENT`).
25. **`app/src/main/java/io/github/ahanafy41/waraqa/bridge/OrtTensorCodec.kt`** (Create, `<= 145L`) — Define `OrtOutputMeta(slotIndex, dtype, shape, byteLength)`, manage per-slot disjoint Direct `ByteBuffer` slices with `<= 512 KB` chunked read/write, support all 6 dtypes + 0-element shapes, and guarantee `use {}` native disposal.
26. **`app/src/main/java/io/github/ahanafy41/waraqa/bridge/OrtBridge.kt`** (Create, `<= 150L`) — Manage `OrtEnvironment` and `ReentrantReadWriteLock`-guarded session registry storing `(modelPath, optionsJson, isLayoutRole, session?)`; configure `setCPUArenaAllocator(false)` on low-RAM tier (`setMemoryPatternOptimization(true)` only when arena enabled); expose pinned JNI methods including `getInputsJson`, automatic post-layout eviction inside `executeRun`, and transparent reopen on next call.
27. **`app/src/main/java/io/github/ahanafy41/waraqa/bridge/PdfRenderBridge.kt`** (Create, `<= 135L`) — Acquire persistable SAF permission (or local fallback copy), render 1-based PDF pages via `PdfRenderer` with `ARGB_8888`, `bitmap.eraseColor(Color.WHITE)`, 200 DPI / `maxDim = 2400 px` cap, fast BMP/JPEG cache handoff, immediate `Bitmap.recycle()`, and `SecurityException`/`IOException` error mapping.
28. **`app/src/main/java/io/github/ahanafy41/waraqa/bridge/ImageInputSource.kt`** (Create, `<= 130L`) — Handle single-image and multi-image SAF URIs: EXIF rotation (`ExifInterface`), `BitmapFactory.inSampleSize` downscaling (`<= 2400 px`), private input copying for resume, and temp file cleanup.
29. **`app/src/main/java/io/github/ahanafy41/waraqa/bridge/PythonEngineClient.kt`** (Create, `<= 130L`) — Start Chaquopy `AndroidPlatform`, call `shim_loader.init(ortBridge)`, wrap all facade calls behind a single `OcrExecutor` `Mutex` (`workers = 1`), and return typed Kotlin results.

#### Phase 3: Domain Models, Security Utilities, Model Manager & Storage

30. **`app/src/main/java/io/github/ahanafy41/waraqa/domain/Models.kt`** (Create, `<= 145L`) — `@Serializable` `BookMeta`, `UiPage`, `UiBlock`, `OcrConfig`, `ExportFormat`, `ModelDescriptor`, `JobProgress`, and `ExportFileResult`.
31. **`app/src/main/java/io/github/ahanafy41/waraqa/domain/PathSanitizer.kt`** (Create, `<= 95L`) — Enforce `SEC-4`: strip traversal/separators/control/null bytes, clamp UTF-8 `<= 100` bytes, fallback `"book_<ts>"`, verify `canonicalPath` containment.
32. **`app/src/main/java/io/github/ahanafy41/waraqa/domain/PageRangeParser.kt`** (Create, `<= 95L`) — Parse `"1-20, 25"` against `totalPages` into deduplicated sorted 1-based `List<Int>` with Arabic validation errors.
33. **`app/src/main/java/io/github/ahanafy41/waraqa/models/ModelManifest.kt`** (Create, `<= 115L`) — Pinned HF commit `e4832897906b6de6fdbe4245653031ddc70ede33`, exact 7-file catalog with byte sizes, mandatory flags, and verified SHA-256 hex digests, plus `hasMandatoryModels(modelsDir)`.
34. **`app/src/main/java/io/github/ahanafy41/waraqa/models/FileHasher.kt`** (Create, `<= 75L`) — Streaming full-file SHA-256 calculator from byte 0 + `StatFs` free-space pre-check helper.
35. **`app/src/main/java/io/github/ahanafy41/waraqa/models/HttpRangeTransfer.kt`** (Create, `<= 135L`) — Injectable `UrlConnectionOpener`, manual HTTPS-only redirect following (max 5 hops, rejecting `http://`), HTTP `206`/`200`/`416` `.part` handling, and throttled progress callbacks.
36. **`app/src/main/java/io/github/ahanafy41/waraqa/models/ModelDownloadWorker.kt`** (Create, `<= 135L`) — `WorkManager` foreground `CoroutineWorker` coordinating `FileHasher` + `HttpRangeTransfer`, deleting corrupt `.part` on digest mismatch, and atomically promoting verified files to `filesDir/models/v1/`.
37. **`app/src/main/java/io/github/ahanafy41/waraqa/storage/BookStore.kt`** (Create, `<= 145L`) — Manage `filesDir/books/<bookId>/` (`meta.json` + atomic `pages/page_XXXX.json`), `O(1)` page read/write, completed-page resume scan, `(pageNumber, lineIndex)` persistence, and book deletion (cleaning `exports/<bookId>/` and temp inputs).
38. **`app/src/main/java/io/github/ahanafy41/waraqa/storage/SettingsStore.kt`** (Create, `<= 130L`) — Persist full `OcrConfig` and app preferences (`v1`/`v1-int8`, optional model toggles, memory mode, `--page-breaks`, `--page-separator`, default export formats, `--no-crop`, `--no-split`, `--page`, custom local model paths, hide/show headers, role announcements, audio chimes, haptics, keep-screen-on, auto-update toggle) in `SharedPreferences` via JSON.
38b. **`app/src/main/java/io/github/ahanafy41/waraqa/update/InAppUpdateChecker.kt`** (Create, `<= 125L`) — Query GitHub Releases latest JSON over HTTPS, compare version code, fetch and parse `SHA256SUMS.txt` for the `arm64-v8a` APK asset, and return `UpdateAvailable` or `UpToDate`.
38c. **`app/src/main/java/io/github/ahanafy41/waraqa/update/InAppUpdateInstaller.kt`** (Create, `<= 120L`) — Download release APK via `HttpRangeTransfer` into `filesDir/exports/updates/`, verify SHA-256 via `FileHasher`, delete on mismatch, and launch Android package installer via `FileProvider` (`ACTION_VIEW`).

#### Phase 4: Background Foreground Service & Job Orchestration

39. **`app/src/main/java/io/github/ahanafy41/waraqa/service/OcrNotificationFactory.kt`** (Create, `<= 105L`) — Notification channel setup, ongoing progress notification (`صفحة X من Y`) with Stop `PendingIntent`, and completion/error/timeout notifications.
40. **`app/src/main/java/io/github/ahanafy41/waraqa/service/BookExportCoordinator.kt`** (Create, `<= 125L`) — Invoke `PythonEngineClient.exportBook` (providing per-page image re-render callback for `streaming_pdf_writer.py`), save results into `filesDir/exports/<bookId>/`, and return `List<ExportFileResult>`.
41. **`app/src/main/java/io/github/ahanafy41/waraqa/service/BookJobRunner.kt`** (Create, `<= 140L`) — Execute sequential page loop over `PdfRenderBridge` or `ImageInputSource`, skip already-completed pages for resume, call `PythonEngineClient.analyzePage`, enforce `MemoryGuard` layout eviction, persist `pages/page_XXXX.json`, delete temp page image, emit `JobProgress`, and optionally invoke `BookExportCoordinator`.
42. **`app/src/main/java/io/github/ahanafy41/waraqa/service/OcrForegroundService.kt`** (Create, `<= 145L`) — Foreground service (`FOREGROUND_SERVICE_TYPE_DATA_SYNC`), `PARTIAL_WAKE_LOCK` lifecycle, synchronous non-blocking Android 15 `onTimeout()` (set cancel flag, release wake lock, post paused notification, `stopSelf()` immediately), idempotent Start/Stop intents, `StateFlow<JobProgress>`, and completion audio/haptic cue.

#### Phase 5: Three-Tab Accessible Arabic RTL UI & App Entry

43. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/theme/WaraqaTheme.kt`** (Create, `<= 80L`) — High-contrast Material3 color scheme, accessible Arabic typography, forced `LayoutDirection.Rtl`.
44. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/components/AccessibleControls.kt`** (Create, `<= 135L`) — `48.dp+` `AccessibleButton`, `SectionHeading` (`heading()`), `AudioCuePlayer` (`ToneGenerator` on `STREAM_NOTIFICATION` with `release()` lifecycle and silent/DND check), and `ThrottledStatusBanner`.
45. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/library/AddBookDialog.kt`** (Create, `<= 140L`) — Unified book ingestion dialog: SAF PDF or multi-image picker, optional page range, book title, and optional auto-export formats.
46. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/library/LibraryScreen.kt`** (Create, `<= 145L`) — Saved books list with progress, Resume/Stop/Open Reader/Export/Delete actions, and Add Book FAB/header button.
47. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/ReaderViewModel.kt`** (Create, `<= 130L`) — `ViewModel` managing active `UiPage`, live progress subscription, heading/footnote jump indices, and `(pageNumber, lineIndex)` persistence.
48. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/ReaderLineList.kt`** (Create, `<= 125L`) — Accessible `LazyColumn` rendering each line as an independently focusable item with Arabic block-role prefixes on block-start lines and per-line copy action.
49. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/ReaderControlsBar.kt`** & **`JumpToPageDialog.kt`** (Create, `<= 120L` & `<= 95L`) — Prev/next page, jump-to-page dialog, jump to next heading/footnote, copy page, and open export sheet.
50. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/ExportResultsSheet.kt`** (Create, `<= 140L`) — Format selector (all 7 formats), export trigger, and finished file list with Save (`ACTION_CREATE_DOCUMENT`) and Share (`FileProvider`).
51. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/reader/ReaderScreen.kt`** (Create, `<= 115L`) — Thin coordinator composing `ReaderControlsBar`, `ReaderLineList`, `JumpToPageDialog`, and `ExportResultsSheet`.
52. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/quick/QuickImageScreen.kt`** & **`QuickImageViewModel.kt`** (Create, `<= 140L` & `<= 110L`) — Single-image/line OCR tab with pre-setup guardrail, `--page`/`--no-crop`/`--no-split` toggles, immediate Line-1 focus, copy line/all, and save `.txt`.
53. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/ModelManagerSection.kt`** (Create, `<= 145L`) — Section 1: One-tap Download All Models, 7 per-model rows with sizes/SHA-256 status/download/delete, and custom local `.onnx` SAF pickers.
54a. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/OcrEnginePrefsSection.kt`** (Create, `<= 130L`) — Section 2: Active reader switcher (`v1` vs `v1-int8`), optional model toggles (`layout`, `tables`, `couplets`, `english`), and memory policy selector (`AUTO`, `ALWAYS_EVICT`, `KEEP_RESIDENT`).
54b. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/ReaderPrefsSection.kt`** (Create, `<= 120L`) — Section 3: Hide/show running headers, block-role announcement toggle, audio chimes toggle, completion haptic toggle, and keep-screen-on toggle.
54c. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/ExportAndQuickPrefsSection.kt`** (Create, `<= 135L`) — Section 4: `--page-breaks`, `--page-separator`, default export formats, and Quick Image `--page`/`--no-crop`/`--no-split` defaults.
54d. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/AppUpdateSection.kt`** (Create, `<= 130L`) — Section 5: Weekly auto-update check toggle, manual Check/Install Update button with download progress, app version/license info, and sanitized diagnostic log share/clear.
55. **`app/src/main/java/io/github/ahanafy41/waraqa/ui/settings/SettingsScreen.kt`** & **`SettingsViewModel.kt`** (Create, `<= 100L` & `<= 140L`) — Settings tab `LazyColumn` hosting all 5 semantic sections + `WorkManager` model download & in-app update state.
56. **`app/src/main/java/io/github/ahanafy41/waraqa/MainActivity.kt`** (Create, `<= 135L`) — 3-tab navigation shell retrieving dependencies from `WaraqaApplication`, enforcing first-run Model Setup when `!hasMandatoryModels()`, and routing `ACTION_SEND` images to Tab 2 and PDFs to `AddBookDialog`.
57. **`app/src/main/java/io/github/ahanafy41/waraqa/WaraqaApplication.kt`** (Create, `<= 95L`) — Singleton dependency container (`BookStore`, `SettingsStore`, `MemoryGuard`, `OrtBridge`, `PdfRenderBridge`, `ImageInputSource`, `PythonEngineClient`), startup `cacheDir` orphan cleanup, and `onTrimMemory` forwarding.

#### Tests (Unit, Parity, Security & PDF Extraction)

58. **`tests/python/test_clipper_shim.py`** (Create, `<= 120L`) — Golden polygon fixture parity (`IoU >= 0.98` across 0°–360° rotations, CW/CCW winding, degenerate boxes) plus live `pyclipper` parity check in CI.
59. **`tests/python/test_ort_shim.py`** (Create, `<= 120L`) — Verify `SessionOptions`, metadata, input descriptors, multi-dtype/0-element tensor marshaling, and `close()`.
60. **`tests/python/test_facade_and_pdf.py`** (Create, `<= 145L`) — Verify `shim_loader` import of unmodified `vendor/waraqa` (zero `ModuleNotFoundError`), lossless `page_codec` roundtrip (`rawRole`, `isRunningHeader`), unified `read_single_image` envelope, and `streaming_pdf_writer.py` + `pdf_arabic_font.py` generating valid Arabic PDF whose text extracts cleanly via `pypdf`.
61. **`app/src/test/java/io/github/ahanafy41/waraqa/domain/PathSanitizerTest.kt`** (Create, `<= 95L`) — Traversal, separator, null-byte, UTF-8 byte clamping, empty fallback, and valid Arabic titles.
62. **`app/src/test/java/io/github/ahanafy41/waraqa/domain/PageRangeParserTest.kt`** (Create, `<= 95L`) — Valid/overlapping/reversed/out-of-bounds ranges and empty input.
63. **`app/src/test/java/io/github/ahanafy41/waraqa/storage/BookStoreTest.kt`** (Create, `<= 125L`) — Atomic `meta.json` and per-page `pages/page_XXXX.json` writes, resume scan, reading position persistence, and deletion cleanup.
64. **`app/src/test/java/io/github/ahanafy41/waraqa/models/ModelDownloadTest.kt`** (Create, `<= 135L`) — Uses injectable `UrlConnectionOpener` mock verifying HTTPS redirect enforcement (rejecting `http://`), `206` resume + full-file SHA-256 verification, `200` truncate, and corrupt `.part` deletion.
64b. **`app/src/test/java/io/github/ahanafy41/waraqa/update/InAppUpdateCheckerTest.kt`** (Create, `<= 115L`) — Verify GitHub Release JSON parsing, `versionCode` comparison, `SHA256SUMS.txt` parsing, and rejection of missing/mismatched checksums.
65. **`app/src/test/java/io/github/ahanafy41/waraqa/bridge/MemoryGuardAndCodecTest.kt`** (Create, `<= 125L`) — Verify `VmRSS` parsing, low-RAM tier detection, `onTrimMemory` eviction trigger, and `OrtTensorCodec` little-endian roundtrip including empty shapes.
66. **`app/src/test/java/io/github/ahanafy41/waraqa/service/BookJobRunnerTest.kt`** (Create, `<= 130L`) — Verify single-worker resume skipping completed pages, cancellation preserving prior pages, and `MemoryGuard` layout eviction call order.

### Verification Plan

*   **Production Code Discipline Gate (`TEST-5`):**
    `python3 scripts/check_rules.py app/src/main/java app/src/main/python/bridge tests/python app/src/test/java` — must exit `0` with zero `CODE-1`–`CODE-3` or `SEC-1`–`SEC-4` violations.
*   **Python Shim, Facade & Searchable PDF Tests:**
    `pytest -q tests/python` — must exit `0` with all tests passing (including `clipper_shim` `IoU >= 0.98` and Arabic text extraction from `streaming_pdf_writer.py`).
*   **Kotlin JVM Unit Tests:**
    `./gradlew testDebugUnitTest` — must exit `0` with all JUnit 4 suites passing.
*   **Static Analysis & Android Lint:**
    `./gradlew lintDebug` — zero fatal/error accessibility or security lint issues.
*   **Release APK Build (GitHub Actions CI):**
    `./gradlew assembleRelease` — produces installable `arm64-v8a` APK `<= 105 MB`.
*   **On-Device Accessibility & Golden Book Smoke Test:**
    Install CI-built APK on Android device with TalkBack/Jieshuo enabled; verify CUJ 1 (`WorkManager` download + SHA-256 + offline launch), CUJ 2 (Page-1 line-by-line swipe reading + position restore), CUJ 3 (screen-off 10-page classical Arabic PDF conversion to all 7 formats, verifying `|CER_android - CER_desktop| <= 0.5%` against upstream `waraqa` CLI and Arabic search/copy in Google Drive PDF Viewer), CUJ 4 (Stop/Resume from Page 6), and CUJ 5 (`ACTION_SEND` 12 MP photo OCR).

--------------------------------------------------------------------------------

*Drafted and refined via Elephant-Goldfish Model (EGM)*
