# Contributing & Production Code Discipline

All contributions to **Waraqa Android** (`io.github.ahanafy41.waraqa`) must comply with the repository's non-negotiable engineering gates:

1.  **File & Function Size (`CODE-1`):** Authored source files (`.kt`, `.py`) MUST stay `<= 150 lines`; every function MUST stay `<= 30 lines` with a single responsibility.
2.  **Flat Readable Logic (`CODE-2`, `CODE-3`):** One statement per line; maximum control-flow nesting depth of `3` (use early returns).
3.  **Feature Isolation (`PLAN-2`):** Keep each screen section, bridge, shim, storage component, and service in its own focused file. Never modify vendored upstream files under `app/src/main/python/vendor/waraqa/`.
4.  **Dependency Discipline (`DEP-1`):** Do not add Gradle or Python packages without updating `docs/designs/waraqa-android.md` with justification and pinned versions.
5.  **Security (`SEC-1`–`SEC-4`):**
    *   Never commit release keystores (`*.keystore`, `*.jks`), passwords, or API tokens.
    *   Keep all model/update downloads HTTPS-only with full-file SHA-256 verification.
    *   Sanitize all user-supplied paths and titles via `PathSanitizer`.
    *   Never log extracted book text or personal file paths.
6.  **Accessibility First:** Every interactive Compose control MUST be `>= 48.dp`, carry explicit Arabic `contentDescription`, respect RTL layout, and avoid speech-queue flooding in TalkBack and Jieshuo.
7.  **Verification Gate (`TEST-5`):** Before opening a PR, all of the following must exit `0`:
    ```bash
    python3 scripts/check_rules.py app/src/main/java app/src/main/python/bridge tests/python app/src/test/java
    pytest -q tests/python
    gradle testDebugUnitTest lintDebug
    ```
