import { Refused, Link } from './link';
import { mark } from './art';
import { languageButton, themeButton } from './dialogs';
import { el } from './dom';
import { show } from './show';
import { language, say, type Strings } from './strings';
import { startTheme } from './theme';

const PORT = '8785';
const app = document.getElementById('app')!;
document.documentElement.lang = language;
startTheme();

/** The tablet serves this page itself when there is no internet; then its address is known, and the page is not to be trusted everywhere. */
const fromTablet = location.protocol === 'http:' && /^[0-9.]+$/.test(location.hostname);
const warning = () => (fromTablet ? [el('p', { class: 'aside' }, say.insecure)] : []);
const remembered = () => { try { return localStorage.getItem('address') ?? ''; } catch { return ''; } };

const browserName = () => {
	const agent = navigator.userAgent;
	const browser = /Edg\//.test(agent) ? 'Edge' : /OPR\//.test(agent) ? 'Opera' : /Chrome\//.test(agent) ? 'Chrome' : /Firefox\//.test(agent) ? 'Firefox' : /Safari\//.test(agent) ? 'Safari' : 'Browser';
	const system = /Windows/.test(agent) ? 'Windows' : /CrOS/.test(agent) ? 'Chromebook' : /Android/.test(agent) ? 'Android' : /iPhone|iPad/.test(agent) ? 'iPhone/iPad' : /Mac OS/.test(agent) ? 'Mac' : /Linux/.test(agent) ? 'Linux' : '';
	return system ? `${browser} · ${system}` : browser;
};

/** Whether the person or the browser said no to the local network, where the browser can tell. */
async function denied() {
	for (const name of ['local-network', 'local-network-access'])
		try { if ((await navigator.permissions.query({ name: name as PermissionName })).state === 'denied') return true; } catch { /* not known here */ }
	return false;
}

const brand = () => el('div', { class: 'brand' }, mark(), 'Folio');

function start(problem?: keyof Strings, typed = fromTablet ? location.host : remembered()) {
	document.title = `Folio - ${say.title}`;
	const field = el('input', { id: 'address', inputmode: 'decimal', autocomplete: 'off', spellcheck: 'false', placeholder: '192.168.1.20', value: typed });
	const status = el('p', { role: 'alert', class: 'note', hidden: !problem }, problem ? say[problem] : '');
	const form = el('form', { submit: (event) => {
		event.preventDefault();
		const address = field.value.trim().replace(/^https?:\/\//, '').replace(/\/.*$/, '');
		const parts = address.match(/^(\d{1,3}(?:\.\d{1,3}){3})(?::(\d{1,5}))?$/);
		if (!parts) { status.textContent = say.badAddress; status.hidden = false; field.focus(); return; }
		try { localStorage.setItem('address', address); } catch { /* private window */ }
		void connect(`${parts[1]}:${parts[2] ?? PORT}`);
	} }, ...(fromTablet ? [field] : [el('label', { for: 'address' }, say.address), field]), el('button', { class: 'main', type: 'submit' }, say.connect));
	field.hidden = fromTablet;
	const speech = languageButton('', () => { start(problem, field.value); app.querySelector<HTMLElement>('.language')?.focus(); });
	app.replaceChildren(el('div', { class: 'start' }, brand(), el('section', { class: 'card' }, el('h1', {}, say.title), ...(fromTablet ? [] : [el('p', {}, say.intro)]), status, form, ...warning()), el('div', { class: 'looks' }, speech, themeButton(''))));
	if (!fromTablet) field.focus();
}

async function connect(address: string) {
	const stop = new AbortController();
	const card = el('section', { class: 'card', 'aria-live': 'polite' }, el('h1', {}, say.connecting), ...(fromTablet ? [] : [el('p', {}, say.permission)]));
	const cancel = el('button', { type: 'button', class: 'quiet', click: () => stop.abort() }, say.cancel);
	const actions = el('form', { submit: (event) => event.preventDefault() }, cancel);
	card.append(actions);
	app.replaceChildren(el('div', { class: 'start' }, brand(), card));
	let link: Link | undefined;
	try {
		link = await Link.open(address, browserName(), (code, tablet) => card.replaceChildren(el('h1', {}, say.compare),
			el('div', { class: 'code', id: 'code', 'aria-label': [...code].join(' ') }, `${code.slice(0, 3)} ${code.slice(3)}`), el('p', {}, say.compareBody.replace('{name}', () => tablet)), actions), stop.signal);
		if ((await show(link, app)) === 'again') void connect(address); else start();
	} catch (error) {
		if (stop.signal.aborted) start();
		else if (link) start('ended');
		else if (error instanceof Refused) start('refused');
		else start((await denied()) ? 'denied' : 'unreachable');
	}
}

start();
// Keeps the page for a computer without internet. Only on the website: a page from the tablet can't, and must not, stay.
if (location.protocol === 'https:' && 'serviceWorker' in navigator) navigator.serviceWorker.register('sw.js').catch(() => undefined);
