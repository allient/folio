---
title: Show in a browser
description: See your Folio notes live in a browser on the same network, search them, download them as PDF and send books to the tablet.
---

**Show in a browser** shows notes from the Android device in Chrome or Edge on a computer, phone or tablet on the same network. Nothing passes through a server: the browser talks to the device directly.

## Using it

1. In Folio open **Preferences → Show in a browser** for all notes, or a note's **More → Show in a browser** for that note only. There, a switch widens it to all notes.
2. On the other device open `folio.allient.io/view` and type the address Folio shows. Chrome asks once for access to devices on the local network.
3. Compare the six digits on both screens and tap **Same code**.

The browser can then follow the open note while it is written, zoom, go full screen and download the PDF. With all notes shared it also has folders, search and **Send a book** (PDF and EPUB, up to 1 GB). It never changes a note.

A sign at the bottom of Folio says that notes are being shown, with **Stop**. Sharing also ends when Folio is left, and, for one note, when that note is closed. The code is asked every time.

**No internet?** in the dialog makes the device serve the page itself, at `http://<address>:8785`. It is off by default and warns on both sides: see below.

## How it works

- `packages/viewer` makes one self-contained page, `built/viewer/index.html`, with no requests to anywhere else. It is committed, because the Android build puts it into the app and the website copies it to `/view/`. After a change run `bun run make` there.
- `ViewServer` (`apps/mobile/link`) answers with a WebSocket at `/link`. `BrowserShare.kt` is the Android side: what may be seen, the pictures, and the dialog.
- Pages are drawn by the device with the code of the exports and sent as WebP, so ink looks the same everywhere. Only pages that changed and are on the browser's screen are sent.

## Security

- The handshake of the desktop link (P-256 with a commitment, a six-digit code, AES-256-GCM) runs inside the WebSocket, so the notes are encrypted on the network even though the address is `ws://`. The page brings its own cryptography, because browsers offer none to pages that came over `http://`.
- What protects the person is that the **page** comes from a place nobody on the network can change. `https://folio.allient.io` is such a place; a page from the tablet over `http://` is not: someone able to change traffic on that network could change the page itself. That is why it is off by default.
- `BrowserShare` checks every request against what is shared, never the browser: with one note shared, no other note, folder, search result or book gets through.
- Five codes without a yes stop the answering until the dialog is opened again. Other websites are refused by their origin, and names that point to the device's address (DNS rebinding) by the host.

## Limits

Checked in Chrome 159 on a Mac. Safari and Firefox are not checked. The device must be awake with Folio open. No text editing yet.
