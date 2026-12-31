import { icon, type Icon } from './art';
import { el } from './dom';
import { language, languageNames, say, speak } from './strings';
import { pickTheme, theme, themes } from './theme';

/** Inside the app's own element, so that nothing stays open when the connection ends. */
const host = () => document.getElementById('app')!;

/** A window over the page. Escape, the cross and a press beside it close it. */
export function dialog(title: string, ...content: (Node | string)[]) {
	const box = el('dialog', { class: 'box', 'aria-label': title });
	const close = () => box.close();
	const inner = el('div', { class: 'inside' }, el('header', {}, el('h2', {}, title), el('button', { type: 'button', class: 'round', 'aria-label': say.close, title: say.close, click: close }, icon('x'))), ...content);
	box.append(inner);
	let pressed = false;
	box.addEventListener('pointerdown', (event) => (pressed = event.target === box));
	box.addEventListener('click', (event) => { if (event.target === box && pressed) close(); });
	box.addEventListener('close', () => box.remove());
	host().append(box); box.showModal();
	return { box, close, inner };
}

/** Asks for a name. [check] says what is wrong with one, or nothing. */
export function askName(title: string, label: string, value: string, action: string, check: (name: string) => string | undefined, done: (name: string) => void, extra: Node[] = []) {
	const field = el('input', { id: 'name', value, maxlength: '200', autocomplete: 'off', spellcheck: 'false' });
	const problem = el('p', { class: 'problem', role: 'alert', hidden: true });
	const form = el('form', { submit: (event) => {
		event.preventDefault();
		const name = field.value.trim();
		const wrong = name ? check(name) : '';
		if (wrong !== undefined) { problem.textContent = wrong; problem.hidden = !wrong; field.focus(); return; }
		window.close(); if (name !== value) done(name);
	} }, el('label', { for: 'name' }, label), field, problem, ...extra, el('footer', {}, el('button', { type: 'button', click: () => window.close() }, say.cancel), el('button', { type: 'submit', class: 'main' }, action)));
	const window = dialog(title, form);
	field.focus(); field.select();
}

export type Choice = { icon?: Icon; lang?: string; text: string; run: () => void; on?: boolean };
let closeMenu: (() => void) | undefined;
/** The choices for one thing, beside [at], or rising from the bottom of a phone. */
export function menu(title: string, at: HTMLElement | { x: number; y: number }, choices: Choice[]) {
	closeMenu?.();
	const before = document.activeElement as HTMLElement | null;
	const close = () => { closeMenu = undefined; shade.remove(); if (before?.isConnected) before.focus(); };
	const buttons = choices.map((choice) => el('button', { type: 'button', role: choice.on === undefined ? 'menuitem' : 'menuitemradio', ...(choice.on === undefined ? {} : { 'aria-checked': String(choice.on) }), click: () => { close(); choice.run(); } }, ...(choice.icon ? [icon(choice.icon)] : []), el('span', choice.lang ? { lang: choice.lang } : {}, choice.text), ...(choice.on ? [icon('check')] : [])));
	const list = el('div', { class: 'menu', role: 'menu', 'aria-label': title }, el('p', { class: 'of' }, title), ...buttons);
	const shade = el('div', { class: 'shade', click: (event) => { if (event.target === shade) close(); }, contextmenu: (event) => {
		event.preventDefault(); if (event.target !== shade) return;
		// The menu of what lies there, as everywhere else: not a click to close this one and another to open it.
		close(); document.elementFromPoint(event.clientX, event.clientY)?.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true, clientX: event.clientX, clientY: event.clientY }));
	}, keydown: (event) => {
		const step = { ArrowDown: 1, ArrowUp: -1 }[event.key as string];
		if (event.key === 'Escape' || event.key === 'Tab') { event.preventDefault(); event.stopPropagation(); close(); }
		else if (step) { event.preventDefault(); buttons[(buttons.indexOf(document.activeElement as HTMLButtonElement) + step + buttons.length) % buttons.length].focus(); }
	} }, list);
	host().append(shade); closeMenu = close;
	const from = at instanceof HTMLElement ? at.getBoundingClientRect() : undefined;
	const x = from ? from.right - list.offsetWidth : (at as { x: number }).x, y = from ? from.bottom + 4 : (at as { y: number }).y;
	list.style.setProperty('--x', `${Math.max(8, Math.min(x, innerWidth - list.offsetWidth - 8))}px`);
	list.style.setProperty('--y', `${Math.max(8, y + list.offsetHeight > innerHeight - 8 ? (from ? from.top - list.offsetHeight - 4 : innerHeight - list.offsetHeight - 8) : y)}px`);
	buttons[0]?.focus({ preventScroll: true });
}

/** Light, dark, or as the computer is. */
export function themeButton(className: string) {
	const button: HTMLElement = el('button', { type: 'button', class: `quiet theme ${className}`, 'aria-haspopup': 'menu', 'aria-label': say.theme, title: say.theme,
		click: () => menu(say.theme, button, themes.map((it) => ({ text: { system: say.themeSystem, light: say.themeLight, dark: say.themeDark }[it], icon: ({ system: 'monitor', light: 'sun', dark: 'moon' } as const)[it], on: it === theme, run: () => pickTheme(it) }))) },
		icon('sun-moon'));
	return button;
}

/** The language of this page, by its own name. [changed] draws the page anew. */
export function languageButton(className: string, changed: () => void) {
	const button: HTMLElement = el('button', { type: 'button', class: `quiet language ${className}`, 'aria-haspopup': 'menu', 'aria-label': `${say.language}: ${languageNames[language]}`, title: say.language,
		click: () => menu(say.language, button, Object.entries(languageNames).map(([tag, text]) => ({ text, lang: tag, on: tag === language, run: () => { if (tag !== language) { speak(tag); changed(); } } }))) },
		icon('globe'), el('span', {}, languageNames[language]), icon('chevron-down'));
	return button;
}
