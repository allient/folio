// Renders a .docx or .pptx into printable pages: one page box per document page or slide, sized
// with CSS @page so Android's WebView print adapter turns each into one PDF page.
// The Android host serves the file at ./input/document and reads the result through window.FolioOffice.
import { fontFaceCss } from './fonts.js';
import { liftSlideText, liftWordText, LIFTED_CSS, base64 } from './text-blocks.js';

const pages = document.getElementById('pages');
const PX_PER_PT = 96 / 72;
// ?text=1: lift the text off the pages as editable blocks (text-blocks.js) and print only the design.
const LIFT_TEXT = new URLSearchParams(location.search).get('text') === '1';

// Font files the lifted blocks use, sent to the host one by one (a few hundred KB each) before the result.
function sendFaces(faces) {
  const sent = [];
  for (const face of faces) {
    if (!face.bytes) continue;
    if (window.FolioOffice && window.FolioOffice.face) window.FolioOffice.face(face.id, base64(face.bytes));
    sent.push({ id: face.id, family: face.family ?? '', bold: !!face.bold, italic: !!face.italic });
  }
  return sent;
}

function usedFaceIds(textPages) {
  return new Set(textPages.flat().flatMap((block) => block.faces));
}

function report(result) {
  const json = JSON.stringify(result);
  if (window.FolioOffice && window.FolioOffice.done) window.FolioOffice.done(json);
  document.body.dataset.result = json;
}

function addStyle(css) {
  const style = document.createElement('style');
  style.textContent = css;
  document.head.appendChild(style);
}

const BASE_CSS = `
html, body { margin: 0; padding: 0; background: #fff; }
#pages > .page { position: relative; overflow: hidden; background: #fff; break-after: page; page-break-after: always; }
#pages > .page:last-child { break-after: auto; page-break-after: auto; }
@media screen { #pages > .page { outline: 1px solid #ccc; margin-bottom: 8px; } }
`;

// Fonts load only when layout asks for them, and printing does not wait for them: load every face the text uses.
async function loadUsedFonts() {
  void document.body.offsetHeight;
  const wanted = new Set();
  const walker = document.createTreeWalker(pages, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(), count = 0; node && count < 20000; node = walker.nextNode(), count++) {
    if (!node.nodeValue.trim() || !node.parentElement) continue;
    const style = getComputedStyle(node.parentElement);
    wanted.add(`${style.fontStyle} ${style.fontWeight} 16px ${style.fontFamily}`);
  }
  await Promise.all([...wanted].map((font) => document.fonts.load(font).catch(() => [])));
}

async function settle() {
  await loadUsedFonts();
  await document.fonts.ready;
  const images = [...document.images].filter((img) => !img.complete);
  await Promise.all(images.map((img) => new Promise((resolve) => { img.onload = img.onerror = resolve; })));
  // An off-screen WebView may not schedule animation frames, so a timer bounds the wait.
  const frame = new Promise((resolve) => requestAnimationFrame(() => requestAnimationFrame(resolve)));
  await Promise.race([frame, new Promise((resolve) => setTimeout(resolve, 250))]);
}

// Fonts the Android host adds for the writing systems the document uses and the bundled substitutes lack (Devanagari,
// Bengali, Thai…): the phone's own Noto fonts, a downloaded one, or the bundled backup. Listed in ./fonts/index.json as
// [{ file, family, weight, style }]; a missing list or file just means no extra fonts.
async function loadHostFonts() {
  try {
    const response = await fetch('./fonts/index.json');
    if (!response.ok) return [];
    const list = await response.json();
    const fonts = await Promise.all(list.map(async (font) => {
      const file = await fetch(`./fonts/${encodeURIComponent(font.file)}`);
      return file.ok ? { ...font, bytes: new Uint8Array(await file.arrayBuffer()) } : null;
    }));
    return fonts.filter(Boolean);
  } catch (error) {
    console.warn('host fonts', error);
    return [];
  }
}

// Word text is laid out by the browser, which falls back font by font: the host faces only have to be declared.
function hostFontCss(fonts) {
  return fonts.map((font) => {
    const url = URL.createObjectURL(new Blob([font.bytes], { type: 'font/ttf' }));
    return `@font-face{font-family:"${font.family}";src:url("${url}");font-weight:${font.weight};font-style:${font.style};font-display:block}`;
  }).join('\n');
}

async function renderDocx(bytes, hostFonts) {
  const { renderAsync } = await import('docx-preview');
  const host = document.createElement('div');
  pages.appendChild(host);
  // docx-preview empties the style container it is given, so it gets its own.
  const styles = document.createElement('div');
  document.body.insertBefore(styles, pages);
  await renderAsync(new Blob([bytes]), host, styles, {
    inWrapper: true,
    breakPages: true,
    // Word saves where it broke pages; following those marks gives Word's own pagination.
    ignoreLastRenderedPageBreak: false,
    ignoreFonts: false,
    renderHeaders: true,
    renderFooters: true,
    renderFootnotes: true,
    renderEndnotes: true,
    renderComments: false,
    renderChanges: false,
    useBase64URL: true,
    experimental: true,
  });
  const sections = [...host.querySelectorAll('section.docx')];
  if (sections.length === 0) throw new Error('empty');
  sections.forEach((section) => section.classList.add('page'));
  const first = sections[0];
  const width = parseFloat(first.style.width) || first.getBoundingClientRect().width / PX_PER_PT;
  const height = parseFloat(first.style.minHeight) || first.getBoundingClientRect().height / PX_PER_PT;
  // Each section becomes its own printed page box; content taller than a page continues on the next printed page.
  addStyle(`
    @page { size: ${width}pt ${height}pt; margin: 0; }
    .docx-wrapper { background: #fff !important; padding: 0 !important; display: block !important; }
    .docx-wrapper > section.docx { margin: 0 !important; box-shadow: none !important; break-after: page; page-break-after: always; }
    .docx-wrapper > section.docx:last-child { break-after: auto; page-break-after: auto; }
  `);
  await settle();
  if (!LIFT_TEXT) return { widthPt: width, heightPt: height, sections: sections.length };
  const hostFaces = hostFonts.map((font, index) => ({ ...font, id: `h${index}`, bold: font.weight >= 600, italic: font.style === 'italic' }));
  const lifted = liftWordText(sections, height * PX_PER_PT, hostFaces);
  addStyle(LIFTED_CSS);
  const used = usedFaceIds(lifted.pages);
  const wordFaces = await Promise.all(lifted.faces.filter((face) => used.has(face.id)).map(async (face) => {
    try { return { ...face, bytes: new Uint8Array(await (await fetch(face.url)).arrayBuffer()) }; } catch { return face; }
  }));
  const faces = sendFaces([...wordFaces, ...hostFaces.filter((face) => used.has(face.id))]);
  // A face that could not be read is dropped from the blocks; they fall back to their built-in font.
  const known = new Set(faces.map((face) => face.id));
  for (const block of lifted.pages.flat()) block.faces = block.faces.filter((id) => known.has(id));
  return { widthPt: width, heightPt: height, sections: sections.length, textPages: lifted.pages, faces };
}

// Scripts whose letters change shape or join with their neighbours (Hebrew, Arabic, the Indic scripts, Thai, Lao, Tibetan,
// Myanmar, Khmer) and combining marks.
const SHAPED = /[\u0590-\u08FF\u0900-\u0DFF\u0E00-\u0FFF\u1000-\u109F\u1780-\u17FF\uA8E0-\uA8FF\p{M}]/u;

// exportSlideSvg gives every character its own x. A browser draws each separately positioned character on its own,
// so vowel signs come apart from their letters (dotted circles) and conjuncts don't form. For shaped scripts keep
// only the run's start: the browser then shapes the run with the same font the engine measured it with.
function shapeRuns(svgRoot) {
  for (const text of svgRoot.querySelectorAll('text[x]')) {
    const xs = text.getAttribute('x').trim().split(/[\s,]+/);
    if (xs.length > 1 && SHAPED.test(text.textContent)) text.setAttribute('x', xs[0]);
  }
}

// The slide engine shapes text with HarfBuzz over its own faces only; for a character the run's font lacks it tries
// every face it holds, so one host face per writing system covers runs in any font.
async function renderPptx(bytes, hostFonts) {
  const { openPresentation, exportSlideSvg } = await import('@pptx-editor.dev/core/editor');
  // `openPresentation` takes faces in the same shape as the deck's embedded fonts.
  const fonts = hostFonts.map((font) => ({ family: font.family, bold: font.weight >= 600, italic: font.style === 'italic', bytes: font.bytes, origin: 'remote' }));
  const opened = await openPresentation(bytes, { fonts });
  if (!opened.ok) throw new Error(`open:${opened.error && (opened.error.reason || opened.error.code || 'failed')}`);
  const session = opened.session;
  try {
    const { width, height, slides } = session.info;
    if (!slides.length) throw new Error('empty');
    const widthPx = Math.round(width / 9525);
    const heightPx = Math.round(height / 9525);
    addStyle(`@page { size: ${widthPx}px ${heightPx}px; margin: 0; }
      #pages > .page { width: ${widthPx}px; height: ${heightPx}px; }
      #pages > .page > svg { display: block; width: 100%; height: 100%; }`);
    for (let index = 0; index < slides.length; index++) {
      try { await session.picturesReady(index, { timeoutMs: 10000 }); } catch { /* draws the placeholder */ }
      const page = document.createElement('div');
      page.className = 'page';
      page.innerHTML = exportSlideSvg(session, index, { width: widthPx, frameLabel: () => '' });
      shapeRuns(page);
      pages.appendChild(page);
    }
    await settle();
    const size = { widthPt: widthPx / PX_PER_PT, heightPt: heightPx / PX_PER_PT, sections: slides.length };
    if (!LIFT_TEXT) return size;
    const faceById = new Map(session.measurer.faces.map((face) => [face.id, face]));
    const textPages = [...pages.querySelectorAll(':scope > .page > svg')].map((svg) => liftSlideText(svg, (id) => faceById.get(id)));
    const used = usedFaceIds(textPages);
    const faces = sendFaces([...used].map((id) => faceById.get(id)).filter(Boolean));
    return { ...size, textPages, faces };
  } finally {
    session.dispose();
  }
}

async function run() {
  const hostFonts = await loadHostFonts();
  addStyle(fontFaceCss() + hostFontCss(hostFonts) + BASE_CSS);
  // A hyphen the browser adds at a line break isn't in the text, so lifted lines would split the word wrongly.
  if (LIFT_TEXT) addStyle('#pages, #pages * { hyphens: manual !important; -webkit-hyphens: manual !important; }');
  const kind = new URLSearchParams(location.search).get('kind');
  try {
    const response = await fetch('./input/document');
    if (!response.ok) throw new Error(`input:${response.status}`);
    const bytes = new Uint8Array(await response.arrayBuffer());
    const result = kind === 'pptx' ? await renderPptx(bytes, hostFonts) : await renderDocx(bytes, hostFonts);
    const fonts = [...document.fonts].filter((face) => face.status !== 'unloaded').map((face) => `${face.family} ${face.weight} ${face.style}: ${face.status}`);
    report({ ok: true, kind, ...result, fonts });
  } catch (error) {
    console.error(error);
    report({ ok: false, kind, error: String(error && error.message || error) });
  }
}

run();
