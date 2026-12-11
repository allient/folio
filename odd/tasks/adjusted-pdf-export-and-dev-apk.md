# Adjusted PDF export and Dev APK on GitHub
Objective: (1) export a PDF with the reader's display adjustments applied; (2) publish a Dev APK to GitHub for testers. Branch: development. Strategy: ask-on-risk. Test runner: Gradle (`:shared:testAndroidHostTest`, device tests on emulator-5554 held in portrait).

## Specs
- S1: "Exportar el PDF con el contraste aplicado" (issue #16, @dikshansh13: "can the applied enhancements also export with file?"): an extra export option, separate from the normal one, that renders each page with the same adjustments as the reader and saves them as images in a new PDF.
- S2: Memory stays bounded: one page at a time, bitmaps recycled, cancellable, an `OutOfMemoryError` becomes a message (`reader_error_export_memory`), `CancellationException` is rethrown.
- S3: The normal export (`ReaderExport.annotatedPdf`) and the originals are unchanged.
- S4: "APK de pruebas en GitHub" (no secrets): a workflow builds the Dev APK and publishes it as a pre-release on GitHub Releases.
- S5: Workflow security: actions pinned to a full commit SHA, least-privilege `permissions`, no secrets, no `pull_request_target`.
- S6: Signatures of the CI Dev APK are stable between runs (a committed dev-only keystore used only in CI), so testers can update in place.

## Tasks
- T1 (S1-S3): adjusted export, delegated writer A
- T2 (S4-S6): GitHub workflow for the Dev APK, delegated writer B

## Log
- L1 (2026-12-10): "ok implemtna 1 y dos puede ssua sub agents y luego me guias como configurar secretos en github actions o tienes permiso de ocnfiguralos tu para folio"
- L2 (2026-12-11): "pro no quiero publicar dev apk mejro solo los release dejalo quita el ci cd de dev" -> T2 (Dev APK workflow, dev keystore, dev docs) removed; S4-S6 dropped. Only the tag release workflow remains.
