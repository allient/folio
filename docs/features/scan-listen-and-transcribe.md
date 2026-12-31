---
title: "Scan paper, read aloud and recordings as text"
description: "Scanning paper into a note, listening to PDF and EPUB books with offline voices, playback speed, and turning a recording into text on the device."
---

## Scan paper

**Scan paper** (the library's **New** menu, and **Insert** in a notebook) opens the document scanner of Google Play services (`DocumentScan.kt`). It is offered only on devices with a back camera (`canScanPaper`). It finds the edges, straightens the page and cleans the paper, on the device and in its own screen, so Folio needs no camera permission. Play services downloads the scanner the first time. A device without it gets a message that suggests adding a photo.

## Read aloud

In the reader, **More → Read aloud** reads from the page on screen, marking each sentence. The bar has previous and next sentence, play or pause, the speed and close.

- `ReadAloud.kt`: `SpokenPdf` hands over a PDF page by page and recognizes a scanned page on the device first; `SpokenEpub` hands over an EPUB chapter by chapter. Shared `SpokenText.kt` cuts text into sentences.
- **Language:** an EPUB is read in the language it names, a PDF in the one its text is written in (ML Kit, on the device; the device's language when it is unclear). The button with the letters of the language lists those with an offline voice; the one picked is kept for that book (`readAloudLanguage.<book id>` in `reader-preferences`). One voice reads the whole book.
- **Only offline voices are used**, so the words of a book never leave the device. A voice that needs the network is never picked, even when it is the only one for the language. Folio then says so and offers **Add a voice**.
- Voice recordings in notebooks have the same speed button.

## Recordings as text

A recording's player has a text button. **Write it out** turns the speech into text, which can be copied, put on new pages and found by the library search.

- `LectureText.kt` uses ML Kit's on-device speech recognition (`genai-speech-recognition`, a beta) in basic mode. The recording is never sent anywhere; the model for a language is downloaded once.
- It needs Android 12 or later, and Folio has to stay open while it works. Closing the panel does not stop it. What was heard before a failure is kept.
- English is the best supported. Google marks the other languages as beta.
- ML Kit does not support devices with an unlocked bootloader. When the device, its speech service or the language cannot do it, the panel says speech to text is not available. The Android emulator is refused by the speech service (`PERMISSION_DENIED: Api access revoked`), so **recognition itself has to be checked on a real device**; `LectureTextTest` uses a stand-in for the recognizer.
- The text is stored in the attachment's optional `transcript` field, in backups and sync too.

Tests: `SpokenTextTest` (shared), `ReadAloudTest`, `LectureTextTest` (device).
