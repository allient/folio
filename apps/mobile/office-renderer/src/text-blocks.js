// Lifts the laid-out text off each printed page: every text box or paragraph becomes a block the Android host
// recreates as an editable Folio text (same position, size, colour and font file), and the text is removed from the
// page so the printed background keeps only the design. Positions are fractions of the printed page.
//
// A block: { text (lines joined by \n, as laid out), x (anchor), baseline (first line), pitch (line to line, 0 for one
// line), size (font size), all as fractions of the page width (x, size) or height (baseline, pitch); align
// ('Start' | 'Center' | 'End', the anchor is the left edge, centre or right edge); color '#rrggbb'; bold; italic;
// faces: face ids, the first draws the text, the others cover characters it lacks; font: built-in fallback name }.

const SEGMENTER = typeof Intl !== 'undefined' && Intl.Segmenter ? new Intl.Segmenter(undefined, { granularity: 'grapheme' }) : null;
const MAX_PIECES = 200000;

/** '#rrggbb' for an opaque colour (hex, rgb(), rgba(…, 1)); null for anything else (gradients, transparency). */
export function opaqueHex(value) {
  if (!value) return null;
  const v = value.trim().toLowerCase();
  let m = /^#([0-9a-f]{3})$/.exec(v);
  if (m) return `#${[...m[1]].map((c) => c + c).join('')}`;
  m = /^#([0-9a-f]{6})$/.exec(v);
  if (m) return v;
  m = /^rgba?\(\s*(\d+)[,\s]+(\d+)[,\s]+(\d+)(?:[,\s/]+([\d.]+%?))?\s*\)$/.exec(v);
  if (!m) return null;
  if (m[4] !== undefined && parseFloat(m[4]) < (m[4].endsWith('%') ? 100 : 1)) return null;
  return `#${[m[1], m[2], m[3]].map((n) => Math.min(255, Number(n)).toString(16).padStart(2, '0')).join('')}`;
}

function families(list) {
  return (list || '').split(',').map((name) => name.trim().replace(/^["']|["']$/g, '')).filter(Boolean);
}

const isBlank = (text) => !text.trim();
const styleKey = (p) => `${Math.round(p.size * 2)}|${p.color}|${p.face ?? p.font}|${p.bold}|${p.italic}`;

/**
 * Pieces (runs of text on one line, in reading order) → lines → blocks of lines that share one style and a regular
 * line pitch. Pieces keep their reading order within a line, so right-to-left text isn't reversed.
 */
function blocksOf(pieces, pageWidth, pageHeight) {
  const sorted = pieces.map((piece, order) => ({ piece, order }))
    .sort((a, b) => a.piece.baseline - b.piece.baseline || a.order - b.order).map(({ piece }) => piece);
  const lines = [];
  for (const piece of sorted) {
    const line = lines[lines.length - 1];
    if (line && Math.abs(piece.baseline - line.baseline) <= 0.35 * Math.max(piece.size, line.size)) line.pieces.push(piece);
    else lines.push({ baseline: piece.baseline, size: piece.size, pieces: [piece] });
  }
  for (const line of lines) {
    const inked = line.pieces.filter((p) => !isBlank(p.text));
    line.text = line.pieces.map((p) => p.text).join('').replace(/\s+$/, '');
    line.left = Math.min(...inked.map((p) => p.left));
    line.right = Math.max(...inked.map((p) => p.right));
    // A line of only spaces (an empty paragraph holding one) has no style to take; its empty text drops it below.
    if (!inked.length) continue;
    // The line's style is the style of most of its characters.
    const weight = new Map();
    for (const p of inked) weight.set(styleKey(p), (weight.get(styleKey(p)) ?? 0) + p.text.length);
    const key = [...weight.entries()].sort((a, b) => b[1] - a[1])[0][0];
    line.style = inked.find((p) => styleKey(p) === key);
    line.faces = [...new Set(inked.map((p) => p.face).filter(Boolean))];
  }
  const blocks = [];
  let current = null;
  for (const line of lines.filter((l) => l.text)) {
    const pitch = current ? line.baseline - current.lines[current.lines.length - 1].baseline : 0;
    const sameStyle = current && styleKey(current.lines[0].style) === styleKey(line.style);
    const regular = current && (current.pitch === 0 ? pitch < 2.5 * line.size : Math.abs(pitch - current.pitch) < 0.15 * line.size);
    if (sameStyle && regular) {
      if (current.pitch === 0) current.pitch = pitch;
      current.lines.push(line);
    } else {
      current = { lines: [line], pitch: 0 };
      blocks.push(current);
    }
  }
  return blocks.map(({ lines: group, pitch }) => {
    const style = group[0].style;
    const tolerance = Math.max(1, 0.08 * style.size);
    const same = (values) => Math.max(...values) - Math.min(...values) <= tolerance;
    let align = 'Start';
    let anchor = Math.min(...group.map((l) => l.left));
    if (group.length > 1 && !same(group.map((l) => l.left))) {
      if (same(group.map((l) => l.right))) { align = 'End'; anchor = Math.max(...group.map((l) => l.right)); }
      else if (same(group.map((l) => (l.left + l.right) / 2))) { align = 'Center'; anchor = group[0].left / 2 + group[0].right / 2; }
    }
    const faces = style.face ? [style.face, ...new Set(group.flatMap((l) => l.faces))].filter((f, i, all) => all.indexOf(f) === i) : [];
    return {
      text: group.map((l) => l.text).join('\n'),
      x: anchor / pageWidth,
      baseline: group[0].baseline / pageHeight,
      pitch: pitch / pageHeight,
      size: style.size / pageWidth,
      align,
      color: style.color,
      bold: style.bold,
      italic: style.italic,
      faces,
      font: style.font,
    };
  });
}

/**
 * Slides: each text frame of `exportSlideSvg` (`g[data-pptx-text]`, one `<text>` per run piece, the engine's face id
 * first in `font-family`) becomes blocks. Rotated frames and text with gradients stay in the picture.
 */
export function liftSlideText(svg, faceOf) {
  const box = svg.getBoundingClientRect();
  const blocks = [];
  for (const frame of svg.querySelectorAll('g[data-pptx-text]')) {
    const pieces = [];
    let liftable = true;
    for (const text of frame.querySelectorAll('text')) {
      const m = text.getScreenCTM();
      const face = faceOf(families(text.getAttribute('font-family'))[0]);
      const color = opaqueHex(text.getAttribute('fill'));
      if (!m || !face || !color || m.a <= 0 || m.d <= 0 || Math.abs(m.b) > 1e-3 * m.a || Math.abs(m.c) > 1e-3 * m.d) { liftable = false; break; }
      const x = parseFloat(text.getAttribute('x').trim().split(/[\s,]+/)[0]);
      const y = parseFloat(text.getAttribute('y'));
      const rect = text.getBoundingClientRect();
      const left = m.a * x + m.e - box.left;
      pieces.push({
        node: text, text: text.textContent, left, right: Math.max(left, rect.right - box.left), baseline: m.d * y + m.f - box.top,
        size: parseFloat(text.getAttribute('font-size') || getComputedStyle(text).fontSize) * m.a,
        color, face: face.id, bold: face.bold, italic: face.italic, font: 'Sans',
      });
    }
    if (!liftable || !pieces.some((p) => !isBlank(p.text))) continue;
    blocks.push(...blocksOf(pieces, box.width, box.height));
    for (const p of pieces) p.node.remove();
  }
  return blocks;
}

/** The `@font-face` rules of the page: family|bold|italic → source URL (substitutes, host fonts, embedded fonts). */
function fontFaceSources() {
  const sources = new Map();
  for (const sheet of document.styleSheets) {
    let rules;
    try { rules = sheet.cssRules; } catch { continue; }
    for (const rule of rules) {
      if (!(rule instanceof CSSFontFaceRule)) continue;
      const family = families(rule.style.getPropertyValue('font-family'))[0];
      const url = /url\(["']?([^"')]+)["']?\)/.exec(rule.style.getPropertyValue('src'));
      if (!family || !url) continue;
      const weight = rule.style.getPropertyValue('font-weight') || 'normal';
      const bold = weight === 'bold' || parseInt(weight, 10) >= 600;
      const italic = (rule.style.getPropertyValue('font-style') || 'normal') !== 'normal';
      const key = `${family.toLowerCase()}|${bold}|${italic}`;
      if (!sources.has(key)) sources.set(key, url[1]);
    }
  }
  return sources;
}

const SHAPED_OR_NON_LATIN = /[԰-￿]/;

/**
 * Word pages: text nodes are measured grapheme by grapheme and grouped into lines per paragraph. Each section is
 * `pageHeight` tall per printed page (longer content continues on the next printed page). Paragraphs whose text is
 * lifted are made transparent (list numbers and bullets drawn by ::before stay in the picture).
 * Returns { pages: blocks per printed page, faces: [{ id, url, bold, italic }] }.
 */
export function liftWordText(sections, pageHeight, hostFaces) {
  const sources = fontFaceSources();
  const faces = new Map();
  // A face is the font file that draws a run, with that file's own style: a bold run in a family without a bold file
  // uses the regular file (the block stays bold and Folio emboldens it), and later regular runs aren't made bold.
  const faceFor = (style) => {
    const bold = style.fontWeight === 'bold' || parseInt(style.fontWeight, 10) >= 600;
    const italic = style.fontStyle !== 'normal';
    for (const family of families(style.fontFamily)) {
      const name = family.toLowerCase();
      const match = [[bold, italic], [bold, false], [false, italic], [false, false]]
        .map(([b, i]) => ({ b, i, url: sources.get(`${name}|${b}|${i}`) })).find((m) => m.url);
      if (!match) continue;
      if (!faces.has(match.url)) faces.set(match.url, { id: `w${faces.size}`, url: match.url, bold: match.b, italic: match.i });
      return faces.get(match.url);
    }
    return null;
  };
  const ascents = new Map();
  const canvas = document.createElement('canvas').getContext('2d');
  const ascentOf = (style) => {
    const font = `${style.fontStyle} ${style.fontWeight} ${style.fontSize} ${style.fontFamily}`;
    if (!ascents.has(font)) { canvas.font = font; ascents.set(font, canvas.measureText('Hg').fontBoundingBoxAscent ?? parseFloat(style.fontSize) * 0.8); }
    return ascents.get(font);
  };
  const pages = [];

  let count = 0;
  for (const section of sections) {
    const box = section.getBoundingClientRect();
    const sheets = Math.max(1, Math.ceil((box.height - 0.5) / pageHeight));
    const byParagraph = new Map();
    const walker = document.createTreeWalker(section, NodeFilter.SHOW_TEXT);
    for (let node = walker.nextNode(); node && count < MAX_PIECES; node = walker.nextNode()) {
      const parent = node.parentElement;
      if (!parent || isBlank(node.nodeValue) && !node.nodeValue.includes(' ')) continue;
      if (parent.closest('svg, style, script')) continue;
      const style = getComputedStyle(parent);
      if (style.visibility === 'hidden' || style.display === 'none') continue;
      const paragraph = parent.closest('p, li, h1, h2, h3, h4, h5, h6, td, th') ?? parent;
      const color = opaqueHex(style.color);
      const face = faceFor(style);
      const ascent = ascentOf(style);
      const size = parseFloat(style.fontSize);
      const generic = /serif/i.test(style.fontFamily) && !/sans/i.test(style.fontFamily) ? 'Serif' : /mono|courier|consolas/i.test(style.fontFamily) ? 'Mono' : 'Sans';
      const range = document.createRange();
      const segments = SEGMENTER ? [...SEGMENTER.segment(node.nodeValue)] : [...node.nodeValue].map((segment, i) => ({ segment, index: i }));
      let piece = null;
      const entry = byParagraph.get(paragraph) ?? { pieces: [], ok: true };
      byParagraph.set(paragraph, entry);
      if (!color) entry.ok = false;
      for (const { segment, index } of segments) {
        range.setStart(node, index);
        range.setEnd(node, index + segment.length);
        const rect = range.getBoundingClientRect();
        if (rect.width === 0 && rect.height === 0) continue;
        const top = rect.top - box.top;
        if (piece && Math.abs(top - piece.top) < 0.5 * size) {
          piece.text += segment;
          piece.left = Math.min(piece.left, rect.left - box.left);
          piece.right = Math.max(piece.right, rect.right - box.left);
        } else {
          piece = { text: segment, top, left: rect.left - box.left, right: rect.right - box.left, ascent, size, color, bold: parseInt(style.fontWeight, 10) >= 600 || style.fontWeight === 'bold', italic: style.fontStyle !== 'normal', face: face?.id ?? null, font: generic };
          entry.pieces.push(piece);
          count += 1;
        }
      }
    }
    const sectionPages = Array.from({ length: sheets }, () => []);
    for (const [paragraph, { pieces, ok }] of byParagraph) {
      if (!ok || !pieces.some((p) => !isBlank(p.text))) continue;
      const bySheet = new Map();
      for (const p of pieces) {
        const sheet = Math.min(sheets - 1, Math.max(0, Math.floor((p.top + p.size * 0.5) / pageHeight)));
        p.baseline = p.top + p.ascent - sheet * pageHeight;
        if (!bySheet.has(sheet)) bySheet.set(sheet, []);
        bySheet.get(sheet).push(p);
      }
      for (const [sheet, sheetPieces] of bySheet) {
        const blocks = blocksOf(sheetPieces, box.width, pageHeight);
        // Characters the document's font lacks (Devanagari, Thai…) draw with the host's font for that script.
        for (const block of blocks) if (SHAPED_OR_NON_LATIN.test(block.text)) block.faces.push(...hostFaces.map((f) => f.id));
        sectionPages[sheet].push(...blocks);
      }
      paragraph.classList.add('folio-lifted');
    }
    pages.push(...sectionPages);

  }
  return { pages, faces: [...faces.values()] };
}

export const LIFTED_CSS = `
.folio-lifted, .folio-lifted * { -webkit-text-fill-color: transparent !important; text-decoration-color: transparent !important; text-shadow: none !important; }
.folio-lifted::before, .folio-lifted::after, .folio-lifted *::before, .folio-lifted *::after { -webkit-text-fill-color: currentColor !important; }
`;

/** Base64 of bytes, in chunks so large fonts don't overflow the argument list. */
export function base64(bytes) {
  let binary = '';
  for (let i = 0; i < bytes.length; i += 0x8000) binary += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
  return btoa(binary);
}
