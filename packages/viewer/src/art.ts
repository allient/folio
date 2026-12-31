import type { FolderLook } from './model';

// Lucide icons (ISC licence, lucide.dev), each as one path; the page may load nothing, so they are part of it.
const paths = {
	'menu': 'M4 5h16M4 12h16M4 19h16',
	'sun': 'M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0M12 2v2M12 20v2m-7.07-17.07 1.41 1.41m11.32 11.32 1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41',
	'moon': 'M20.985 12.486a9 9 0 1 1-9.473-9.472c.405-.022.617.46.402.803a6 6 0 0 0 8.268 8.268c.344-.215.825-.004.803.401',
	'monitor': 'M4 3h16a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-16a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2zM8 21h8M12 17v4',
	'sun-moon': 'M12 2v2M14.837 16.385a6 6 0 1 1-7.223-7.222c.624-.147.97.66.715 1.248a4 4 0 0 0 5.26 5.259c.589-.255 1.396.09 1.248.715M16 12a4 4 0 0 0-4-4m7-3-1.256 1.256M20 12h2',
	'globe': 'M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0M12 2a14.5 14.5 0 0 0 0 20 14.5 14.5 0 0 0 0-20M2 12h20',
	'search': 'm21 21-4.34-4.34M3 11a8 8 0 1 0 16 0a8 8 0 1 0 -16 0',
	'upload': 'M12 3v12M17 8l-5-5-5 5M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4',
	'book-up': 'M12 13V7M4 19.5v-15A2.5 2.5 0 0 1 6.5 2H19a1 1 0 0 1 1 1v18a1 1 0 0 1-1 1H6.5a1 1 0 0 1 0-5H20M0 0m9 10 3-3 3 3',
	'star': 'M11.525 2.295a.53.53 0 0 1 .95 0l2.31 4.679a2.12 2.12 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 3.638a2.12 2.12 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.12 2.12 0 0 0-1.973 0L6.396 21.01a.53.53 0 0 1-.77-.56l.881-5.139a2.12 2.12 0 0 0-.611-1.879L2.16 9.795a.53.53 0 0 1 .294-.906l5.165-.755a2.12 2.12 0 0 0 1.597-1.16z',
	'folder-plus': 'M12 10v6M9 13h6M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z',
	'ellipsis-vertical': 'M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0M11 5a1 1 0 1 0 2 0a1 1 0 1 0 -2 0M11 19a1 1 0 1 0 2 0a1 1 0 1 0 -2 0',
	'layout-grid': 'M4 3h5a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1zM15 3h5a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1zM15 14h5a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1zM4 14h5a1 1 0 0 1 1 1v5a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1v-5a1 1 0 0 1 1 -1z',
	'list': 'M3 5h.01M3 12h.01M3 19h.01M8 5h13M8 12h13M8 19h13',
	'download': 'M12 15V3M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M0 0m7 10 5 5 5-5',
	'pencil': 'M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497zM0 0m15 5 4 4',
	'folder-input': 'M2 13h8M2 9V5a2 2 0 0 1 2-2h3.9a2 2 0 0 1 1.69.9l.81 1.2a2 2 0 0 0 1.67.9H20a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-1M0 0m7 16 3-3-3-3',
	'copy': 'M10 8h10a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-10a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2zM4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2',
	'x': 'M18 6 6 18M0 0m6 6 12 12',
	'arrow-left': 'm12 19-7-7 7-7M19 12H5',
	'notebook-text': 'M2 6h4M2 10h4M2 14h4M2 18h4M6 2h12a2 2 0 0 1 2 2v16a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-16a2 2 0 0 1 2 -2zM9.5 8h5M9.5 12H16M9.5 16H14',
	'infinity': 'M6 16c5 0 7-8 12-8a4 4 0 0 1 0 8c-5 0-7-8-12-8a4 4 0 1 0 0 8',
	'book-open': 'M12 5v16M20.001 19A2 2 0 0 0 22 17V5a2 2 0 0 0-1.999-2L16 3.002A5 5 0 0 0 12 5a5 5 0 0 0-4-2H4a2 2 0 0 0-2 2v12a2 2 0 0 0 1.999 2H8a5 5 0 0 1 4 2 5 5 0 0 1 4-2z',
	'clock': 'M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0M12 6v6l4 2',
	'library': 'm16 6 4 14M12 6v14M8 8v12M4 4v16',
	'unplug': 'm19 5 3-3M0 0m2 22 3-3M6.3 20.3a2.4 2.4 0 0 0 3.4 0L12 18l-6-6-2.3 2.3a2.4 2.4 0 0 0 0 3.4ZM7.5 13.5 10 11M10.5 16.5 13 14M0 0m12 6 6 6 2.3-2.3a2.4 2.4 0 0 0 0-3.4l-2.6-2.6a2.4 2.4 0 0 0-3.4 0Z',
	'check': 'M20 6 9 17l-5-5',
	'chevron-down': 'm6 9 6 6 6-6',
	'chevron-right': 'm9 18 6-6-6-6',
	'folder': 'M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.69-.9L9.6 3.9A2 2 0 0 0 7.93 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z',
	'file-text': 'M6 22a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h8a2.4 2.4 0 0 1 1.704.706l3.588 3.588A2.4 2.4 0 0 1 20 8v12a2 2 0 0 1-2 2zM14 2v5a1 1 0 0 0 1 1h5M10 9H8M16 13H8M16 17H8',
	'zoom-in': 'M3 11a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M21 21L16.65 16.65M11 8L11 14M8 11L14 11',
	'zoom-out': 'M3 11a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M21 21L16.65 16.65M8 11L14 11',
	'maximize': 'M8 3H5a2 2 0 0 0-2 2v3M21 8V5a2 2 0 0 0-2-2h-3M3 16v3a2 2 0 0 0 2 2h3M16 21h3a2 2 0 0 0 2-2v-3',
	'square-check': 'M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2zM0 0m16 9-5.5 5.5L8 12',
	'rotate-cw': 'M21 12a9 9 0 1 1-9-9c2.52 0 4.93 1 6.74 2.74L21 8M21 3v5h-5',
	'circle-alert': 'M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0M12 8v4M12 16h.01',
	'arrow-up-down': 'm21 16-4 4-4-4M17 20V4M0 0m3 8 4-4 4 4M7 4v16',
};
export type Icon = keyof typeof paths;

/** Drawn with elements, not markup: nothing in this page ever becomes HTML by accident. */
function svg(box: string, className: string, shapes: Record<string, string>[]) {
	const make = (tag: string, props: Record<string, string>) => { const node = document.createElementNS('http://www.w3.org/2000/svg', tag); for (const [name, value] of Object.entries(props)) node.setAttribute(name, value); return node; };
	const root = make('svg', { viewBox: box, class: className, 'aria-hidden': 'true' });
	root.append(...shapes.map(({ tag = 'path', ...props }) => make(tag, props)));
	return root as SVGElement;
}
export const icon = (name: Icon) => svg('0 0 24 24', 'icon', [{ d: paths[name] }]);

/** Folio's own mark, as in packages/brand/svg/folio-symbol-sage.svg. */
export const mark = () => svg('112 72 312 370', 'mark', [
	{ d: 'M122 182C145 125 211 116 272 120C327 124 373 126 408 90C427 130 400 162 364 170C315 182 263 160 210 156C167 151 141 161 122 182Z' },
	{ d: 'M167 185C173 174 195 173 212 178C208 202 203 226 200 257C230 246 257 240 288 247C306 251 315 260 310 264C290 277 239 287 195 305C187 360 179 399 163 425C158 434 152 429 151 418C148 335 156 234 167 185Z' },
	{ tag: 'circle', cx: '347', cy: '266', r: '19' }]);

export const folderColors = ['sage', 'blue', 'lavender', 'rose', 'peach', 'sand'] as const;
/** The folder of the tablet: FolderArtwork in FolderEditorDialog.kt, on a sheet of 100 x 74. */
export function folderArt({ color, style }: FolderLook) {
	const open = style === 'open', top = open ? 0.48 : 0.4;
	const at = (x: number, y: number) => `${(x * 100).toFixed(1)} ${(y * 74).toFixed(1)}`;
	const back = `M${at(0.06, 0.25)}Q${at(0.06, 0.1)} ${at(0.17, 0.1)}L${at(0.38, 0.1)}L${at(0.48, 0.24)}L${at(0.84, 0.24)}Q${at(0.94, 0.24)} ${at(0.94, 0.38)}L${at(0.94, 0.82)}Q${at(0.94, 0.94)} ${at(0.84, 0.94)}L${at(0.16, 0.94)}Q${at(0.06, 0.94)} ${at(0.06, 0.82)}Z`;
	const front = `M${at(0.13, top)}L${at(0.87, top)}Q${at(0.98, top)} ${at(0.96, top + 0.13)}L${at(0.91, 0.84)}Q${at(0.9, 0.94)} ${at(0.81, 0.94)}L${at(0.16, 0.94)}Q${at(0.07, 0.94)} ${at(0.06, 0.84)}L${at(open ? 0.015 : 0.06, top + 0.12)}Q${at(0.04, top)} ${at(0.13, top)}Z`;
	const papers = open || style === 'papers' ? [{ tag: 'rect', x: '16', y: '21.5', width: '68', height: '40', rx: '3', class: 'paper under' }, { tag: 'rect', x: '20', y: '25', width: '66', height: '37', rx: '3', class: 'paper' }] : [];
	const label = style === 'tabbed' ? [{ tag: 'rect', x: '23', y: '41', width: '42', height: '12', rx: '2', class: 'label' }] : [];
	const known = (folderColors as readonly string[]).includes(color) ? color : 'sage';
	const art = svg('0 0 100 74', `folder-art tint-${known}`, [{ d: back, class: 'back' }, ...papers, { d: front, class: 'front' }, ...label]);
	if (/^#[0-9a-f]{6}$/i.test(color)) art.style.setProperty('--cloth', color);
	return art;
}
