import { el, picture } from './dom';
import { Ask, Reply, type Blob, type Link } from './link';
import { language, say } from './strings';

/** What the tablet lists. With [all] off there is one note, the one being shown. */
type Library = { all: boolean; live: string | null; folders: { id: string; title: string; depth: number; notes: string[] }[]; notes: { id: string; title: string; pages: number; canvas: boolean; at: number; shape: number }[] };
export type Note = { id: string; title: string; current: number; pages: [revision: number, shape: number][] };

const decoder = new TextDecoder();
const json = <T>(blob: Blob) => JSON.parse(decoder.decode(blob.bytes)) as T;

/** Shows the notes until the person closes them (resolves) or the tablet ends it (throws). */
export async function show(link: Link, app: HTMLElement) {
	let left = false;
	const leave = () => { left = true; link.close(); };
	/** Answers come in the order of the questions, so each goes to the oldest one of its kind. */
	const waiting: ((answer: Blob) => void)[] = [];
	const ask = (kind: number, body: Uint8Array | string = '') => { link.ask(kind, body); return new Promise<Blob>((done) => waiting.push(done)); };

	const status = el('p', { class: 'toast', role: 'status', hidden: true });
	let hiding = 0;
	const tell = (text: string, stays = false) => { status.textContent = text; status.hidden = false; clearTimeout(hiding); if (!stays) hiding = window.setTimeout(() => (status.hidden = true), 6000); };

	const books = bookSender(link, tell);
	const shelf = library(ask, (id) => void open(id), leave, books.button);
	const reader = noteView(ask, tell, () => close(), leave);
	app.replaceChildren(shelf.view, reader.view, status, books.zone);
	reader.view.hidden = true; shelf.view.hidden = true;

	let opened = '';
	const open = async (id: string) => {
		opened = id; reader.empty();
		shelf.view.hidden = true; reader.view.hidden = false;
		link.ask(Ask.open, id);
	};
	const close = () => { opened = ''; reader.empty(); link.ask(Ask.open, ''); reader.view.hidden = true; shelf.view.hidden = false; document.title = `${say.all} · Folio`; };

	try {
		while (!left) {
			const news = await link.next();
			if (news.kind === Reply.library) {
				const list = json<Library>(news);
				books.allow(list.all); reader.alone(!list.all); shelf.update(list); reader.live(list.live);
				if (!list.all) { if (list.notes[0] && opened !== list.notes[0].id) void open(list.notes[0].id); }
				else if (!opened) { shelf.view.hidden = false; document.title = `${say.all} · Folio`; }
				else if (!list.notes.some((note) => note.id === opened)) close();
			} else if (news.kind === Reply.note) {
				const note = json<Note>(news);
				if (note.id === opened) reader.update(note);
			} else if (!books.answered(news)) waiting.shift()?.(news);
		}
	} catch (error) { if (!left) throw error; } finally { link.close(); shelf.end(); reader.end(); books.end(); }
}

type Asker = (kind: number, body?: Uint8Array | string) => Promise<Blob>;

function library(ask: Asker, open: (id: string) => void, leave: () => void, sendButton: HTMLElement) {
	let list: Library = { all: true, live: null, folders: [], notes: [] };
	let folder = '';
	let found: Set<string> | undefined;
	const thumbs = new Map<string, { at: number; url: string }>();
	const shown = new Map<Element, string>();
	const grid = el('div', { class: 'grid' });
	const empty = el('p', { class: 'empty', hidden: true });
	const folders = el('nav', { class: 'folders', 'aria-label': say.folders });
	let typing = 0;
	const search = el('input', { type: 'search', placeholder: say.search, 'aria-label': say.search, autocomplete: 'off', input: () => { clearTimeout(typing); typing = window.setTimeout(look, 250); } });
	/** The tablet searches: the text of the notes stays there. */
	const look = async () => {
		const words = search.value.trim();
		const answer = words ? new Set(JSON.parse(decoder.decode((await ask(Ask.search, words)).bytes) || '[]') as string[]) : undefined;
		if (words === search.value.trim()) { found = answer; draw(); }
	};
	const watch = new IntersectionObserver((entries) => { for (const entry of entries) if (entry.isIntersecting) { watch.unobserve(entry.target); const id = shown.get(entry.target); if (id) wanted.push(id); } void load(); }, { rootMargin: '200px' });
	const wanted: string[] = [];
	let loading = false;
	const load = async () => {
		if (loading) return;
		loading = true;
		while (wanted.length) {
			const id = wanted.shift()!;
			const at = list.notes.find((note) => note.id === id)?.at;
			if (at === undefined || thumbs.get(id)?.at === at) continue;
			const answer = await ask(Ask.thumb, id);
			if (answer.kind !== Reply.thumb) continue;
			const old = thumbs.get(id);
			thumbs.set(id, { at, url: picture(answer.bytes) });
			for (const [card, note] of shown) if (note === id) card.querySelector('.cover')!.replaceChildren(el('img', { src: thumbs.get(id)!.url, alt: '' }));
			if (old) URL.revokeObjectURL(old.url);
		}
		loading = false;
	};
	const day = new Intl.DateTimeFormat(language, { dateStyle: 'medium' });
	const draw = () => {
		const inside = folder ? new Set(list.folders.find((it) => it.id === folder)?.notes) : undefined;
		const notes = list.notes.filter((note) => (!inside || inside.has(note.id)) && (!found || found.has(note.id)));
		folders.hidden = !list.folders.length;
		folders.replaceChildren(...[{ id: '', title: say.all, depth: 0 }, ...list.folders].map((it) => {
			const button = el('button', { type: 'button', class: `depth${Math.min(3, it.depth)}`, click: () => { folder = it.id; draw(); } }, it.title);
			if (it.id === folder) button.setAttribute('aria-current', 'true');
			return button;
		}));
		watch.disconnect(); shown.clear();
		grid.replaceChildren(...notes.map((note) => {
			const cover = el('div', { class: note.shape < 1 ? 'cover wide' : 'cover' });
			const thumb = thumbs.get(note.id);
			if (thumb) cover.append(el('img', { src: thumb.url, alt: '' }));
			const card = el('button', { type: 'button', class: 'item', click: () => open(note.id) }, cover, el('strong', {}, note.title),
				el('small', {}, note.id === list.live ? say.live : `${note.canvas ? say.canvas : note.pages === 1 ? say.onePage : say.pages.replace('{n}', String(note.pages))} · ${day.format(note.at)}`));
			if (note.id === list.live) card.classList.add('islive');
			shown.set(card, note.id);
			if (thumb?.at !== note.at) watch.observe(card);
			return card;
		}));
		empty.hidden = notes.length > 0; empty.textContent = found ? say.nothingFound : say.nothing;
	};
	const view = el('div', { class: 'view' }, el('header', { class: 'bar' }, el('h1', {}, 'Folio'), search, sendButton, el('button', { type: 'button', click: leave }, say.leave)), el('div', { class: 'shelf' }, folders, el('div', { class: 'notes' }, grid, empty)));
	return {
		view,
		update(next: Library) { list = next; if (folder && !list.folders.some((it) => it.id === folder)) folder = ''; draw(); if (found) void look(); },
		end() { watch.disconnect(); clearTimeout(typing); thumbs.forEach((it) => URL.revokeObjectURL(it.url)); },
	};
}

function noteView(ask: Asker, tell: (text: string, stays?: boolean) => void, back: () => void, leave: () => void) {
	let note: Note | undefined;
	let follow = true;
	let zoom = 1;
	/** Grows with every note that is opened, so an answer for the one before is dropped. */
	let turn = 0;
	const title = el('h1', {}, say.loading);
	const dot = el('span', { class: 'live', hidden: true, title: say.live });
	const place = el('output', {});
	const desk = el('div', { class: 'desk', tabindex: '0' });
	const backButton = el('button', { type: 'button', 'aria-label': say.back, title: say.back, click: back }, '←');
	const followButton = el('button', { type: 'button', 'aria-pressed': 'true', title: say.followHint, click: () => { setFollow(!follow); if (follow) goToCurrent(); } }, say.follow);
	const setFollow = (on: boolean) => { follow = on; followButton.setAttribute('aria-pressed', String(on)); };
	const setZoom = (next: number) => {
		const middle = (desk.scrollTop + desk.clientHeight / 2) / Math.max(1, desk.scrollHeight);
		zoom = Math.min(4, Math.max(0.5, next)); layout();
		desk.scrollTop = middle * desk.scrollHeight - desk.clientHeight / 2;
	};
	const pdf = el('button', { type: 'button', click: async () => {
		const of = note;
		if (!of) return;
		pdf.disabled = true; tell(say.preparing, true);
		const answer = await ask(Ask.pdf, of.id);
		pdf.disabled = false;
		if (answer.kind !== Reply.pdf) return tell(say.failed);
		tell(say.download);
		const url = picture(answer.bytes, 'application/pdf');
		el('a', { href: url, download: `${of.title.replace(/[\\/:*?"<>|]/g, ' ').trim() || 'Folio'}.pdf` }).click();
		setTimeout(() => URL.revokeObjectURL(url), 60_000);
	} }, 'PDF');
	pdf.title = say.download; pdf.setAttribute('aria-label', say.download);
	const full = el('button', { type: 'button', class: 'roomy', click: () => (document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen()) }, say.full);
	full.hidden = !document.fullscreenEnabled;
	const view = el('div', { class: 'view' }, el('header', { class: 'bar' }, backButton, dot, title, place, followButton,
		el('button', { type: 'button', 'aria-label': say.smaller, title: say.smaller, click: () => setZoom(zoom / 1.25) }, '−'),
		el('button', { type: 'button', 'aria-label': say.larger, title: say.larger, click: () => setZoom(zoom * 1.25) }, '+'),
		pdf, full, el('button', { type: 'button', click: leave }, say.leave)), desk);

	type Sheet = { box: HTMLElement; image: HTMLImageElement; revision: number; seen: boolean };
	let sheets: Sheet[] = [];
	/** One page is asked for at a time, so a slow network never gets a queue of old pictures. */
	let asking = false;
	const watch = new IntersectionObserver((entries) => {
		for (const entry of entries) { const sheet = sheets.find((it) => it.box === entry.target); if (sheet) sheet.seen = entry.isIntersecting; }
		void load();
	}, { root: desk, rootMargin: '60% 0px' });
	const load = async () => {
		if (asking) return;
		asking = true;
		for (;;) {
			const missing = sheets.map((sheet, index) => ({ sheet, index })).filter(({ sheet, index }) => sheet.seen && note?.pages[index] && sheet.revision !== note.pages[index][0]);
			const next = missing.find(({ index }) => index === note!.current) ?? missing[0];
			if (!next) break;
			const mine = turn;
			const answer = await ask(Ask.page, new Uint8Array([next.index >> 8, next.index & 255]));
			if (mine !== turn) continue;
			if (answer.kind !== Reply.page) { next.sheet.revision = note?.pages[next.index]?.[0] ?? -1; continue; }
			const url = picture(answer.bytes);
			// Swapped once it can be drawn, so the page never blinks.
			const ready = new Image(); ready.src = url; await ready.decode().catch(() => undefined);
			const old = next.sheet.image.src;
			next.sheet.image.src = url; next.sheet.image.hidden = false; next.sheet.revision = answer.revision;
			if (old) URL.revokeObjectURL(old);
		}
		asking = false;
	};
	const layout = () => {
		if (!note) return;
		const space = parseFloat(getComputedStyle(desk).paddingLeft) * 2;
		const room = { width: desk.clientWidth - space, height: desk.clientHeight - space };
		sheets.forEach((sheet, index) => {
			const shape = note!.pages[index][1];
			// The whole page where there is room for it; its full width on a phone, upright or on its side.
			const fits = room.height < 520 ? room.width : Math.min(room.width, room.height / shape);
			const width = Math.max(120, fits) * zoom;
			sheet.box.style.width = `${width}px`; sheet.box.style.height = `${width * shape}px`;
		});
	};
	const goToCurrent = () => { const box = sheets[note?.current ?? -1]?.box; if (box) desk.scrollTop = box.offsetTop - desk.offsetTop - 12; };
	const onPage = () => {
		const middle = desk.scrollTop + desk.offsetTop + desk.clientHeight / 2;
		const at = sheets.findIndex((sheet) => sheet.box.offsetTop + sheet.box.offsetHeight + 20 >= middle);
		place.textContent = sheets.length ? `${(at < 0 ? sheets.length - 1 : at) + 1} / ${sheets.length}` : '';
	};
	desk.addEventListener('scroll', onPage, { passive: true });
	// Moving the note by hand means the person wants to look elsewhere.
	const byHand = () => setFollow(false);
	desk.addEventListener('wheel', (event) => { if (!event.ctrlKey) byHand(); }, { passive: true });
	desk.addEventListener('touchmove', byHand, { passive: true });
	desk.addEventListener('keydown', (event) => { if (/^(Arrow|Page|Home|End| )/.test(event.key)) byHand(); });
	const resized = new ResizeObserver(() => { layout(); if (follow) goToCurrent(); onPage(); });
	resized.observe(desk);
	const forget = (gone: Sheet[]) => gone.forEach((sheet) => { watch.unobserve(sheet.box); if (sheet.image.src) URL.revokeObjectURL(sheet.image.src); sheet.box.remove(); });

	return {
		view,
		empty() { turn++; note = undefined; zoom = 1; setFollow(true); forget(sheets); sheets = []; title.textContent = say.loading; place.textContent = ''; },
		/** Only one note is shown, so there is no list to go back to. */
		alone(on: boolean) { backButton.hidden = on; },
		live(id: string | null) { dot.hidden = !id || id !== note?.id; dot.dataset.id = id ?? ''; followButton.hidden = dot.hidden; },
		update(next: Note) {
			const before = note;
			note = next;
			title.textContent = note.title; document.title = `${note.title} · Folio`;
			dot.hidden = dot.dataset.id !== note.id; followButton.hidden = dot.hidden;
			forget(sheets.splice(note.pages.length));
			while (sheets.length < note.pages.length) {
				const image = el('img', { alt: say.page.replace('{n}', String(sheets.length + 1)), hidden: true });
				const box = el('div', { class: 'sheet' }, image);
				sheets.push({ box, image, revision: -1, seen: false }); desk.append(box); watch.observe(box);
			}
			layout();
			if (follow && before?.current !== note.current) goToCurrent();
			onPage(); void load();
		},
		end() { watch.disconnect(); resized.disconnect(); forget(sheets); },
	};
}

function bookSender(link: Link, tell: (text: string, stays?: boolean) => void) {
	let allowed = false;
	let busy = false;
	const queue: File[] = [];
	const add = async (files: Iterable<File>) => {
		queue.push(...files);
		if (busy) return;
		busy = true;
		try {
			for (let file = queue.shift(); file; file = queue.shift()) {
				const name = file.name;
				if (!/\.(pdf|epub)$/i.test(name) || !file.size) { tell(say.notSent.replace('{name}', () => name)); continue; }
				const say100 = (part: number) => tell(say.sending.replace('{name}', () => name).replace('{p}', String(Math.round(part * 100))), true);
				say100(0);
				// Other questions may be answered while the book is on its way: its answer is the one of its kind.
				const answered = new Promise<Blob>((done) => (arrived = done));
				await link.sendBook(file, say100);
				tell(((await answered).index === 1 ? say.sent : say.notSent).replace('{name}', () => name));
			}
		} catch { /* the connection ended, which the page shows by itself */ } finally { busy = false; }
	};
	let arrived: ((answer: Blob) => void) | undefined;
	const input = el('input', { type: 'file', accept: '.pdf,.epub,application/pdf,application/epub+zip', multiple: true, hidden: true, change: () => { void add([...(input.files ?? [])]); input.value = ''; } });
	const button = el('button', { type: 'button', click: () => input.click() }, say.send);
	const zone = el('div', { class: 'drop', hidden: true }, say.drop);
	const files = (event: DragEvent) => allowed && [...(event.dataTransfer?.types ?? [])].includes('Files');
	const over = (event: DragEvent) => { event.preventDefault(); if (files(event)) zone.hidden = false; };
	const out = (event: DragEvent) => { if (!event.relatedTarget) zone.hidden = true; };
	const drop = (event: DragEvent) => { event.preventDefault(); zone.hidden = true; if (files(event)) void add([...event.dataTransfer!.files]); };
	document.addEventListener('dragover', over); document.addEventListener('dragleave', out); document.addEventListener('drop', drop);
	return {
		button, zone,
		allow(on: boolean) { allowed = on; button.hidden = !on; },
		/** Whether [answer] was about a book. */
		answered(answer: Blob) { if (answer.kind !== Reply.book) return false; arrived?.(answer); return true; },
		end() { document.removeEventListener('dragover', over); document.removeEventListener('dragleave', out); document.removeEventListener('drop', drop); },
	};
}
