// Renders a .docx or .pptx into printable pages: one page box per document page or slide, sized
// with CSS @page so Android's WebView print adapter turns each into one PDF page.
// The Android host serves the file at ./input/document and reads the result through window.FolioOffice.
import { fontFaceCss } from './fonts.js';

const pages = document.getElementById('pages');
const PX_PER_PT = 96 / 72;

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

async function renderDocx(bytes) {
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
  return { widthPt: width, heightPt: height, sections: sections.length };
}

async function renderPptx(bytes) {
  const { openPresentation, exportSlideSvg } = await import('@pptx-editor.dev/core/editor');
  const opened = await openPresentation(bytes);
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
      pages.appendChild(page);
    }
    await settle();
    return { widthPt: widthPx / PX_PER_PT, heightPt: heightPx / PX_PER_PT, sections: slides.length };
  } finally {
    session.dispose();
  }
}

async function run() {
  addStyle(fontFaceCss() + BASE_CSS);
  const kind = new URLSearchParams(location.search).get('kind');
  try {
    const response = await fetch('./input/document');
    if (!response.ok) throw new Error(`input:${response.status}`);
    const bytes = new Uint8Array(await response.arrayBuffer());
    const result = kind === 'pptx' ? await renderPptx(bytes) : await renderDocx(bytes);
    const fonts = [...document.fonts].filter((face) => face.status !== 'unloaded').map((face) => `${face.family} ${face.weight} ${face.style}: ${face.status}`);
    report({ ok: true, kind, ...result, fonts });
  } catch (error) {
    console.error(error);
    report({ ok: false, kind, error: String(error && error.message || error) });
  }
}

run();
