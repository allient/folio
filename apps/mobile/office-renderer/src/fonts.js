// Metric-compatible substitutes for common Office fonts, from @docx-editor.dev/fonts (OFL/GUST).
// Each Office family name is served by its substitute's faces, so text keeps the original line breaks.
const asset = (file) => new URL(`../node_modules/@docx-editor.dev/fonts/assets/${file}`, import.meta.url).href;

const urls = {
  Carlito: [asset('Carlito-Regular.ttf'), asset('Carlito-Bold.ttf'), asset('Carlito-Italic.ttf'), asset('Carlito-BoldItalic.ttf')],
  Caladea: [asset('Caladea-Regular.ttf'), asset('Caladea-Bold.ttf'), asset('Caladea-Italic.ttf'), asset('Caladea-BoldItalic.ttf')],
  LiberationSerif: [asset('LiberationSerif-Regular.ttf'), asset('LiberationSerif-Bold.ttf'), asset('LiberationSerif-Italic.ttf'), asset('LiberationSerif-BoldItalic.ttf')],
  LiberationSans: [asset('LiberationSans-Regular.ttf'), asset('LiberationSans-Bold.ttf'), asset('LiberationSans-Italic.ttf'), asset('LiberationSans-BoldItalic.ttf')],
  LiberationMono: [asset('LiberationMono-Regular.ttf'), asset('LiberationMono-Bold.ttf'), asset('LiberationMono-Italic.ttf'), asset('LiberationMono-BoldItalic.ttf')],
  Selawik: [asset('Selawik-Regular.ttf'), asset('Selawik-Bold.ttf'), null, null],
  TeXGyreAdventor: [asset('TeXGyreAdventor-Regular.otf'), asset('TeXGyreAdventor-Bold.otf'), asset('TeXGyreAdventor-Italic.otf'), asset('TeXGyreAdventor-BoldItalic.otf')],
};

/** Office family → substitute. Names are matched by the browser, case-insensitively. */
export const SUBSTITUTES = {
  Calibri: 'Carlito', 'Calibri Light': 'Carlito',
  Cambria: 'Caladea',
  'Times New Roman': 'LiberationSerif', Times: 'LiberationSerif', Georgia: 'LiberationSerif',
  Arial: 'LiberationSans', Helvetica: 'LiberationSans', 'Helvetica Neue': 'LiberationSans', Verdana: 'LiberationSans', Tahoma: 'LiberationSans', Aptos: 'LiberationSans',
  'Courier New': 'LiberationMono', Courier: 'LiberationMono', Consolas: 'LiberationMono',
  'Segoe UI': 'Selawik',
  'Century Gothic': 'TeXGyreAdventor',
};

const STYLES = [['normal', 'normal'], ['bold', 'normal'], ['normal', 'italic'], ['bold', 'italic']];

/** `@font-face` rules that serve each Office family (and the substitute's own name) from the bundled files. */
export function fontFaceCss() {
  const rules = [];
  const families = { ...Object.fromEntries(Object.keys(urls).map((name) => [name, name])), ...SUBSTITUTES };
  for (const [family, substitute] of Object.entries(families)) {
    urls[substitute].forEach((url, index) => {
      const [weight, style] = STYLES[index];
      if (url) rules.push(`@font-face{font-family:"${family}";src:url("${url}");font-weight:${weight};font-style:${style};font-display:block}`);
    });
  }
  return rules.join('\n');
}
