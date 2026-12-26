# Concepts Brief: Waraqa Android Accessible Arabic Book Reader & Converter

*   **Author:** ahanafy41
*   **Date:** 2026-12-26
*   **Target Repository Path:** `/root/workspace/waraqa-android`

## Problem & Motivation

Blind and visually impaired Arabic readers using Android screen readers (TalkBack and Jieshuo) cannot read scanned Arabic PDF books (modern or classical turath). Cloud OCR services require internet, impose quotas or safety refusals, and strip Arabic diacritics or scramble footnotes, matn, and sharh. Desktop wrappers such as `waraqa-gui` target Windows with NVDA and cannot run natively with Android screen readers.

## Agreed Product Direction

1.  **Audience:** Blind and visually impaired Android users relying on TalkBack or Jieshuo, published publicly as a standalone Android APK (Apache-2.0).
2.  **Core Experience:** Progressive accessible reading **with** full book conversion:
    *   Read scanned Arabic PDF books and images directly inside the app **line by line** and **page by page** as each page finishes OCR, preserving last reading position `(bookId, pageNumber, lineIndex)`.
    *   Read single text-line or full-page images on demand (including Android `ACTION_SEND` share).
    *   Convert full books or selected page ranges in the background (Android Foreground Service with progress notifications and stop/resume) to all 7 Waraqa output formats (`TXT`, `Markdown`, `HTML`, `DOCX`, `EPUB`, `JSONL`, and `Searchable PDF`).
3.  **Architecture (Decided by Author — Accuracy First):** Hybrid native Android architecture:
    *   **Native Kotlin + Jetpack Compose RTL UI** engineered for TalkBack and Jieshuo.
    *   **Upstream Python `waraqa` engine** running unmodified inside Chaquopy (Python 3.10, `arm64-v8a` with Chaquopy's official `opencv-python-headless`, `numpy`, `pillow`, `lxml`, plus pure-Python `fonttools`), giving 100% upstream fidelity across all 6 ONNX models (`v1.onnx`/`v1-int8.onnx`, `lines.onnx`, `layout.onnx`, `tables.onnx`, `couplets.onnx`, `english.onnx`) and all classical turath rules from v1.0.
    *   **Thin Native Bridges (Shims):** Replace the 4 packages missing from Chaquopy's Android index (`onnxruntime`, `pypdfium2`, `pyclipper`, `pikepdf`) with clean native bridges (`OrtBridge.kt` -> `onnxruntime-android`, `PdfRenderBridge.kt` -> Android `PdfRenderer`, `clipper_shim.py` -> exact NumPy polygon offset, and `SearchablePdfBridge.kt` -> Android `PdfDocument`).
4.  **Flexible Model Manager (Decided by Author):** One-tap "Download All Models" plus per-model toggles (`v1.onnx`, `v1-int8.onnx`, `lines.onnx`, `layout.onnx`, `tables.onnx`, `couplets.onnx`, `english.onnx`) so users freely choose accuracy vs. speed/storage.
5.  **Memory Strategy (Decided by Author):** Resident ONNX sessions in `OrtBridge` with adaptive low-memory unload (`MemoryGuard` listens to `onTrimMemory` and `ActivityManager.MemoryInfo` to release `layout.onnx` between pages when available RAM drops below 450 MB).
6.  **CI Build:** Reproducible APK builds, unit tests, and `check_rules.py` verification via GitHub Actions.

## Alternatives Weighed

1.  **Pure Kotlin Rewrite of Waraqa (with or without OpenCV):** Rejected by author after verifying Chaquopy Python 3.10 `arm64-v8a` wheel availability for `opencv-python-headless`, `numpy`, `pillow`, and `lxml`; author chose to trade larger APK size (~75–100 MB) for 100% upstream Waraqa engine accuracy and full 6-model support in v1.0 without risking porting regressions.
2.  **Raw Chaquopy Pip-Install of All Upstream Dependencies:** Rejected because direct inspection of `https://chaquo.com/pypi-13.1/` returned HTTP 404 for `onnxruntime`, `pikepdf`, `pyclipper`, and `pypdfium2`; solved cleanly via the thin Kotlin/Python shims in the hybrid architecture.
3.  **Local Web UI / Mini-App over Termux/proot:** Rejected by author because the goal is a standalone, installable Android APK for everyday blind users without Termux setup.
4.  **Always-Sequential Model Swapping / Mode-Split Memory Policy:** Rejected by author in favor of resident sessions with adaptive low-memory unload for faster Page-1 progressive reading.
5.  **SQLite / Room Database for Page Storage:** Rejected under YAGNI and `DEP-1` in favor of per-book `meta.json` + atomic `pages.jsonl`.
