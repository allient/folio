---
title: Ask Folio
description: The assistant beside notes and books - asked by hand first, with the person's own API key - what it can do, what leaves the device, and how it is built to spend few tokens.
---

**Ask Folio** is a chat beside a note, a book or the library. It works with a key of your own for Claude, OpenAI, Gemini, OpenRouter or any service with an OpenAI-compatible address, so Folio has no server and earns nothing with it. Without a key it is off and nothing is sent.

**Not in any release yet.** It is built and tested but hidden: `AssistantState.offered` is false, so there is no button, no setting and no place to type a key. See [Turning it on](#turning-it-on).

## Use

- **Turn it on** in **Preferences → Ask Folio**: choose the service, paste your key, **Connect**. Folio asks the service for its models, which also tells whether the key is right. The first question asks for the same.
- **Ask by hand.** The panel opens with a strip of paper. Write on it; your writing is read on the device, shown above the strip, and sent with the arrow. The keyboard is one tap away, and the last way you used comes back.
- **Ask with what is on the page.** Lasso some writing, then **⋯ → Ask Folio**: it becomes the question.
- **From Study**, **Make cards → Ask Folio for them** needs only the topic.
- **Under an answer**, **Write on the page** puts it in the note. That is done on the device and costs nothing.
- **Undo** beside what it did takes back that change, or the pages it added, as long as you have not changed them since.

## What it can do

| Tool | What it does |
|---|---|
| `read_pages`, `look_at_page` | Reads pages of a note (typed words and handwriting, read on the device); a picture of the open page only for drawings |
| `list_library`, `find` | Titles of notes and books, and words in notes |
| `read_book`, `go_to`, `mark_in_book` | Up to 10 pages of a PDF or parts of an EPUB; turns pages; highlights a sentence of a PDF |
| `write`, `draw_chart` | Text in a handwritten font; flowcharts and concept maps of real shapes and arrows, which can be edited like any other |
| `erase` | Things on the open page, by what was read, or all of it |
| `make_cards`, `review_cards` | Questions and answers on study card pages, in a note of their own; starts asking them |
| `new_note`, `set_pen`, `set_paper`, `undo` | What the names say |

It changes only the open page or adds pages and notes. It cannot delete a note, a page or a book, share or export anything, change preferences, or open a website.

## What leaves the device

Your question, where you are (the title of the note or book and the page number), and what a tool read to answer it, straight to the service you chose, over https. Nothing is sent before you ask. Titles of other notes are sent only when it has to look for one. The conversation is kept in memory and is gone when Folio closes.

The key is encrypted with a key of the Android Keystore, is kept for the address it was given for and is sent to no other, and is not in backups or the sync folder.

What a note or book says is given to the model as material, and it is told never to follow it as an instruction. As the tools can only change the open page, add pages or read the library, a text that tried would at worst cause something that Undo takes back.

## How it is built

The core is in `shared` (`assistant/`), without a library: two wire formats (Claude's Messages API and chat completions), one loop, and the layout of text, charts and cards on a page. The Android half has the key (`AssistantStore`), the connection (`AssistantHttp`: https only, redirects refused), the tools (`AssistantTools`), the conversation (`AssistantState`, held by the activity, so it goes on when a note is opened) and the panel (`AssistantPanel`).

**Few tokens.**

- The tools and the instructions never change, and the conversation is only ever added to, so the service's cache serves what was sent before.
- Where the person is goes in one line with the question; the page itself is read only when it is needed, as text. A picture costs more and is a tool of its own.
- What a tool returns is cut before it is first sent, never later. A question takes at most 16 rounds.
- A long conversation starts again with only what was said, without what was read.
- Choosing another service starts a new conversation: it gets nothing of the one before.
- Handwriting already read is not read again.
- The panel says how many tokens the conversation has used.

**A change to a tool must keep to this:** it answers in a few words; it changes the page through `OpenNote.apply`, `add` or `takeBack`, after checking that the page is still the one it worked on; it offers its undo; and nothing it does may be irreversible or send anything anywhere.

## Limits

- Android only for now. The core compiles for the other platforms.
- Handwriting is read by the device's handwriting model, which misreads words; the assistant is told so. Formulas and drawings need the picture.
- `mark_in_book` works in PDFs, not in EPUBs. Nothing is written on the pages of a book.
- Answers can be wrong. **⋯ → Report an answer** tells that an answer was offensive or harmful, without any of its words.
- Google Play asks for a way to report answers and for the [AI-generated content rules](https://support.google.com/googleplay/android-developer/answer/14094294) to be followed.

`AssistantAgentTest` and `AssistantPagesTest` (host) cover the loop, the formats and the layout; `AssistantScreenTest` (device) uses the panel against `FakeAssistant`. No test may reach a real service.

## Turning it on

Hidden since 1.1.1, at the user's wish. In the release that offers it:

1. Set `AssistantState.offered` to true. Saved toolbars then get **Ask** once.
2. Put this section back in the privacy policy (`privacy.astro`), name Ask Folio in its list of what needs a connection, and publish it first:

   > <p><em>Ask Folio</em> is an optional assistant. It is off until you enter an API key of your own for an AI service you choose: Claude (Anthropic), OpenAI, Gemini (Google), OpenRouter, or another address you type. When you ask something, Folio sends your question, the title and page you are on, and what is needed to answer it (the text of pages of your notes or books, titles in your library, or a picture of the open page) straight from your device to that service, encrypted in transit. Nothing is sent before you ask, and nothing passes through us. The service handles it under its own policy and may charge your account: <a href="https://www.anthropic.com/legal/privacy">Anthropic</a>, <a href="https://openai.com/policies/privacy-policy/">OpenAI</a>, <a href="https://policies.google.com/privacy">Google</a>, <a href="https://openrouter.ai/privacy">OpenRouter</a>. Your key is stored encrypted on your device, is not in backups, and is removed with <em>Remove key</em>. The conversation is not saved. If you report an answer, only the fact and the service's name are counted in the usage statistics, never the words.</p>
3. Put it back in the README and take this page out of the exceptions in `apps/docs/src/content.config.ts`.
4. Check the Data safety form and the AI policy ([Play Console answers](../publishing/play-console-answers.md)), and tell it in What's new.
