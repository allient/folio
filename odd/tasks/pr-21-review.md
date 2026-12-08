# Review of pull request 21
Merged into `development` (merge commit f9381b0), then repaired to fit Folio's design.

## Findings and what was done
- Focus view (`keepPenKeys`) took the focus from text fields and ran for every pen: now only after a pen key was seen or a pen-named keyboard device is connected, and never over an edited text field.
- A held key could stay held forever if its release never came: it now expires after 20 s (`PEN_KEY_HOLD_MAX_MS`).
- Acting on release within 400 ms applied to any device sending Page Up/Down: now only to stylus-source or pen-named devices; remotes keep acting on press.
- Hold to perfect shapes was on by default: now off.
- Handwriting search cache: file names come from a sanitised notebook id, and the page signature also sees ink changed in place.
- Not changed: `KEYCODE_BUTTON_7` as the primary button (not verified on a Focus Pen Pro; gamepads excluded), background cost of handwriting search (opt-in, off by default).

## Log
- L1 (2026-12-08): "mejor mexcla en development y tu repara lo que no esta acofdee a nuestro dise;o" and "y que no da;e lapices normales".
