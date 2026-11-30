// Copies the licences of the bundled code and fonts next to the built files (assets/office/licenses).
import { cpSync, mkdirSync, readdirSync } from 'node:fs';

const out = new URL('../androidApp/src/main/assets/office/licenses/', import.meta.url);
mkdirSync(out, { recursive: true });
const copy = (from, name) => cpSync(new URL(`node_modules/${from}`, import.meta.url), new URL(name, out));

const fonts = new URL('node_modules/@docx-editor.dev/fonts/licenses/', import.meta.url);
for (const file of readdirSync(fonts)) copy(`@docx-editor.dev/fonts/licenses/${file}`, `fonts-${file}`);
copy('@docx-editor.dev/fonts/LICENSE', 'docx-editor-fonts-LICENSE.txt');
copy('@pptx-editor.dev/core/LICENSE', 'pptx-editor-core-LICENSE.txt');
copy('@pptx-editor.dev/core/THIRD_PARTY_NOTICES.md', 'pptx-editor-core-THIRD_PARTY_NOTICES.md');
copy('docx-preview/LICENSE', 'docx-preview-LICENSE.txt');
copy('jszip/LICENSE.markdown', 'jszip-LICENSE.md');
