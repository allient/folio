---
title: Web beside a note, and spelling
description: The mini browser of a note (split or small window, search, copying text and pictures, giving a website the page) and Check spelling for handwriting, with their security rules and limits.
---

Both were asked for in [issue 36](https://github.com/allient/folio/issues/36). They are in the Android app.

## The web beside a note

**Tools → Web** opens a small browser next to the note. It is not on the tool bar; **Tools → Customize Toolbar** puts it there.

- **Beside the note or in a window.** Beside, the web is on the right in landscape and above the note in portrait; the bar between them is dragged to share the room. The button with the small window turns it into a window over the note, moved by its top and resized by its corner. The choice, the share and the window's place are remembered. The page never loads again when the look changes.
- **One field** takes an address or a search. The search engine is DuckDuckGo until another is chosen in **⋯** (Google, Bing, Startpage, or Wikipedia and Wiktionary in the language of the app). Changing it searches again for the same words.
- **Search the web** is also in the **More** of a lasso selection (the ink is read with the handwriting language first), in the bar of a selected text box, in the bar over words selected on a website, and in the suggestions of a misspelled word.
- **Add to note** in the bar over selected words puts them on the page as a text box, smaller when they are many. What does not fit on the page, and anything after 20,000 characters, is left out, and Folio says so.
- **Hold a picture** to add it to the note. It is limited to 2560 px and stands upright like a photo.
- **Give a website the page.** When a website asks for a picture (the attach button of an AI assistant, for example), Folio offers **This page**, a picture of the open page of the note, or **Choose a file**.
- **⋯ → Open in your browser** and **⋯ → Clear browsing data**.

### What a website can't do

`NoteWebView.kt` treats every website as untrusted:

- Only `https`. An `http` address is opened as `https`; a site without it is refused with a message. `mailto:`, `tel:`, `sms:` and `geo:` links ask before another app opens, and only after a tap. Everything else (`file:`, `content:`, `intent:`, `javascript:`) is refused.
- No files or content of the app, no mixed content, no access between local files, no JavaScript interface. Nothing on the page can call Folio.
- **The field names only the site whose page is on the screen.** The address comes from `doUpdateVisitedHistory` alone, which the browser calls when a page takes the screen; an address that was only asked for reads "Loading …" in grey, and the field goes back to the site on the screen when nothing comes (an empty answer, a file, **Stop**, an error). Anything but `https` is no site: `about:blank?https://bank.com/` shows the start screen. A name too long for the field loses its beginning, never its end, because `bank.com.account.evil.test` belongs to `evil.test`. Names in other alphabets show in their plain form (`xn--…`).
- A bad certificate has its own message, and there is no way past it. **Back** leaves an error for the page before, or for the start screen.
- An address is kept, shown and saved up to 2000 characters; of a longer one only the site is. A script can make one of megabytes, which crashed the app when Android saved the screen.
- A page's messages (`alert`, `confirm`, `prompt`) are Folio's own dialogs with the site's name. From the third on they offer **Stop messages**; a page that goes on asking is closed. "Leave this page?" is never asked.
- A page whose process dies three times in a minute is not opened again by itself.
- A file or a picture of the page answers only the request it was chosen for, and a request goes away with its site.
- No camera, microphone or location. No downloads. A new window opens in the same view. A bad certificate is never accepted. Safe Browsing is on.
- **Nothing of a note reaches a website by itself.** Only four things do, each after a tap: a search for a selection, a search for a misspelled word, what the person types, and **This page** in answer to a website's request. The picture is called `page.png`, never the note's title, and is deleted when the web closes.
- Addresses and searches are not in analytics, crash reports or the log, and Folio keeps no history. The address of the open page is kept only in the saved state of the screen.

Cookies and site storage live in a WebView profile called `web`, apart from the live boards, whose WebView holds drawings. **Clear browsing data** empties that profile. A WebView too old for profiles shares one store: there, clearing leaves out everything of `excalidraw.com`, and cookies are cleared for all.

### For developers

- `WebPanel.kt` has the state (`WebPanelState`), the layout (`WebSplit`) and the bars; `NoteWebView.kt` the page; `WebPictures.kt` the pictures both ways; `NoteAssist.kt` joins them with the note; `WebSearch.kt` (shared) decides what is an address, what is a search and which links open.
- With the web beside it, the note's area is a part of the screen, as beside a book: `sharesScreen` in `NotebookEditor` keeps that shape from being saved as the full page's, and the page keeps its portrait shape.
- While the room changes, `WebPanelState.settling` keeps the Scroll layout from following the page on screen: for a frame the pages have their old size in the new room, the next page became the open one, and the undo steps were lost.
- The WebView is one view in one place of the composition. Never move it between two branches for the two looks: it would be made again.

### Limits

- Signing in with Google is refused by Google in any app's WebView. Other sign-ins work.
- Passwords are not saved. Files are not downloaded. There is one page at a time.
- A picture that a website only gives to its signed-in visitors can't be added, because Folio fetches it without cookies.

## Check spelling

**Tools → Check spelling** checks the open page; the **More** of a lasso selection checks only that. Folio reads the ink with the handwriting model of the chosen language, gives the words to the spell checker of the device and draws a wavy line under those that look wrong, in handwriting and in plain text boxes. A tap with the finger on one (or with the pen, when the tool in use doesn’t write), or **Next**, shows suggestions, **Ignore** (until the note is closed) and **Search the web**. A suggestion replaces the word's ink by letters of ink in the same place, size, colour and layer, in the font of Convert to text, as one undo step. **Next** goes from word to word.

The lines are drawn by the canvas over the page (`SpellingMarks.kt`): they are never in the note, its thumbnails or its exports, and they go when the page is turned or **Done** is tapped. A pen that writes always writes: a dot on an underlined word is ink. A word with ink on a locked or hidden layer is not replaced.

### What it can catch

Two things stand between the ink and a mistake, and both let some through:

1. **Handwriting recognition corrects words by itself.** It is made to answer with real words, so a misspelling can come out right before it is checked, or come out as another word.
2. **The device's checker decides.** Folio has none of its own. Gboard's judges a word by its sentence: it finds less in single words and lists than in sentences.

Measured on the emulator (Android 16, Gboard, English) with words drawn as ink, each alone on a page (`InkSpellingTest` prints the numbers):

- Of twelve common misspellings the recognizer read five exactly as written and changed the others. Six were underlined in one run and ten in a later one: Gboard does not always answer alike.
- Of six correct words, all were left alone in the first run and four in the later one. The two that were underlined had been misread ("receive" as "yeceive").

A very short text is joined to the sentence with the known mistake described below, because Gboard accepts anything in fewer than four words. That can make a right word look out of place: "the" checked alone is underlined, with "then" suggested.

So a word that is written well can be underlined because it was misread, and a misspelled one can be missed. Real handwriting will differ. It is a help, not a proofreader.

It does not know every language: it depends on what the device's checker has. With Gboard on the emulator only English worked; Spanish, French and German were accepted whatever was written. To tell "no mistakes" from "doesn't know the language", every check ends with a sentence that has a known mistake (`SpellingText.mistaken`, for English, Spanish, Portuguese, French, German, Italian, Turkish and Hindi); when that is not found, Folio says the checker doesn't know the language. In other languages it can't tell, and may say that no words look wrong.

With a second handwriting language, a word is underlined only when it is wrong in both.

### Privacy

The words go to the spell-checking service of the device, usually the keyboard, through Android. Folio sends them nowhere else. What that service does is up to its maker.
