import { icon } from './art';
import { el, picture } from './dom';
import { fileSender, downloads, type Asker, type Downloads, type Tell } from './files';
import { library, type Kept } from './library';
import { Ask, Reply, type Blob, type Link } from './link';
import type { Library } from './model';
import { statusLabel, type Tie } from './status';
import { say } from './strings';

export type Note = { id: string; title: string; current: number; pages: [revision: number, shape: number][]; /** The pages are the sheets of one page that goes on downward. */ endless?: boolean };

const decoder = new TextDecoder();
const json = <T>(blob: Blob) => JSON.parse(decoder.decode(blob.bytes)) as T;

/**
 * Shows the notes until the person closes them. When the tablet ends it, what is here stays to be read until the person leaves it
 * or asks to connect again. Throws when it ended before there was anything to show.
 */
export async function show(link: Link, app: HTMLElement): Promise<'closed' | 'again'> {
	const tie: Tie = { on: true, at: undefined };
	let left = false;
	const leave = () => { left = true; link.close(); };
	/** Answers come in the order of the questions, so each goes to the oldest one of its kind. */
	const waiting: ((answer: Blob) => void)[] = [];
	const nothing: Blob = { kind: Reply.none, index: 0, revision: 0, bytes: new Uint8Array() };
	const ask = (kind: number, body: Uint8Array | string = '') => { if (!tie.on) return Promise.resolve(nothing); link.ask(kind, body); return new Promise<Blob>((done) => waiting.push(done)); };

	const status = el('div', { class: 'toast', role: 'status', hidden: true });
	let hiding = 0;
	const tell: Tell = (text, action) => {
		status.replaceChildren(el('span', {}, text), ...(action ? [el('button', { type: 'button', click: () => { status.hidden = true; action.run(); } }, action.text)] : []));
		status.hidden = false; clearTimeout(hiding); hiding = window.setTimeout(() => (status.hidden = true), action ? 10_000 : 6000);
	};

	const uploads = fileSender(link, (id) => shelf?.folder(id));
	const files = downloads(ask, tell);
	let list: Library | undefined;
	let shelf: ReturnType<typeof library>, reader: ReturnType<typeof noteView>;
	const build = (was?: Kept) => {
		shelf = library(ask, tell, (id) => void open(id), leave, uploads.show, files, link.tablet, tie, () => translate(), was);
		reader = noteView(ask, files, tie, () => close(), leave);
		reader.view.hidden = true; shelf.view.hidden = true;
		app.replaceChildren(shelf.view, reader.view, uploads.panel, status, uploads.zone);
	};
	/** The page anew in another language. The connection stays: a new one would need a yes on the tablet. */
	const translate = () => { status.hidden = true; const was = shelf.leave(); reader.end(); uploads.speak(); build(was); if (list) arrange(list); shelf.resume(was); };

	let opened = '';
	const open = async (id: string) => {
		opened = id; reader.empty();
		shelf.view.hidden = true; reader.view.hidden = false;
		link.ask(Ask.open, id);
	};
	const close = () => { opened = ''; reader.empty(); link.ask(Ask.open, ''); reader.view.hidden = true; shelf.view.hidden = false; document.title = `${say.library} - Folio`; };

	const arrange = (next: Library) => {
		list = next;
		uploads.allow(list.all, !!list.add); reader.alone(!list.all, !!list.edit, !!list.pick); shelf.update(list); reader.live(list.live);
		if (!list.all) { if (list.notes[0] && opened !== list.notes[0].id) void open(list.notes[0].id); }
		else if (!opened) { shelf.view.hidden = false; document.title = `${say.library} - Folio`; }
		else if (!list.notes.some((note) => note.id === opened)) close();
	};
	build();

	try {
		while (!left) {
			const news = await link.next(files.part);
			tie.at = new Date(); shelf!.tied(); reader!.tied();
			if (news.kind === Reply.library) arrange(json<Library>(news));
			else if (news.kind === Reply.note) {
				const note = json<Note>(news);
				if (note.id === opened) reader!.update(note);
			} else if (!uploads.answered(news)) waiting.shift()?.(news);
		}
		return 'closed';
	} catch (error) {
		if (left) return 'closed';
		if (!list) throw error;
		tie.on = false; link.close(); uploads.end();
		waiting.splice(0).forEach((answer) => answer(nothing));
		app.querySelectorAll('dialog').forEach((it) => it.close()); document.querySelector('.shade')?.remove();
		status.hidden = true;
		return await new Promise<'closed' | 'again'>((done) => {
			const label = statusLabel(tie);
			app.prepend(el('div', { class: 'gone', role: 'alert' }, label.node, el('p', {}, say.ended),
				el('button', { type: 'button', class: 'main', click: () => done('again') }, say.again), el('button', { type: 'button', class: 'quiet', click: () => done('closed') }, say.leave)));
			app.classList.add('cut');
			shelf.view.inert = true; shelf.tied(); reader.tied();
		});
	} finally {
		app.classList.remove('cut');
		link.close(); shelf!.end(); reader!.end(); uploads.end();
	}
}


function noteView(ask: Asker, files: Downloads, tie: Tie, back: () => void, leave: () => void) {
	let note: Note | undefined;
	let follow = true;
	let zoom = 1;
	let edit = false, pick = false;
	/** Grows with every note that is opened, so an answer for the one before is dropped. */
	let turn = 0;
	const title = el('h1', {}, say.loading);
	const dot = el('span', { class: 'live', hidden: true, title: say.live });
	const place = el('output', {});
	const desk = el('div', { class: 'desk', tabindex: '0' });
	const backButton = el('button', { type: 'button', 'aria-label': say.back, title: say.back, class: 'round', click: back }, icon('arrow-left'));
	const followButton = el('button', { type: 'button', 'aria-pressed': 'true', title: say.followHint, click: () => { setFollow(!follow); if (follow) goToCurrent(); } }, say.follow);
	const setFollow = (on: boolean) => { follow = on; followButton.setAttribute('aria-pressed', String(on)); };
	const setZoom = (next: number) => {
		const middle = (desk.scrollTop + desk.clientHeight / 2) / Math.max(1, desk.scrollHeight);
		zoom = Math.min(4, Math.max(0.5, next)); layout();
		desk.scrollTop = middle * desk.scrollHeight - desk.clientHeight / 2;
	};
	const save = el('button', { type: 'button', 'aria-label': say.downloadIt, title: say.downloadIt, class: 'round', click: () => { if (note) files.offer(note, edit, pick && !note.endless ? note.pages.length : 0); } }, icon('download'));
	const full = el('button', { type: 'button', class: 'round roomy', 'aria-label': say.full, title: say.full, click: () => (document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen()) }, icon('maximize'));
	full.hidden = !document.fullscreenEnabled;
	const end = el('button', { type: 'button', class: 'quiet', click: leave }, say.disconnect);
	const label = statusLabel(tie);
	const view = el('div', { class: 'view' }, el('header', { class: 'bar' }, backButton, dot, title, place, followButton,
		el('button', { type: 'button', 'aria-label': say.smaller, title: say.smaller, class: 'round roomy', click: () => setZoom(zoom / 1.25) }, icon('zoom-out')),
		el('button', { type: 'button', 'aria-label': say.larger, title: say.larger, class: 'round roomy', click: () => setZoom(zoom * 1.25) }, icon('zoom-in')),
		full, save, label.node, end), desk);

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
			// The whole page where there is room for it; its full width on a phone, upright or on its side. An endless page has no whole to show.
			const fits = room.height < 520 ? room.width : note!.endless ? Math.min(room.width, 900) : Math.min(room.width, room.height / shape);
			// Whole pixels, so that no line shows between the sheets of an endless page.
			const width = Math.round((Math.max(120, fits) * zoom) / 5) * 5;
			sheet.box.style.width = `${width}px`; sheet.box.style.height = `${width * shape}px`;
		});
	};
	const goToCurrent = () => { const box = sheets[note?.current ?? -1]?.box; if (box) desk.scrollTop = box.offsetTop - desk.offsetTop - 12; };
	const onPage = () => {
		const middle = desk.scrollTop + desk.offsetTop + desk.clientHeight / 2;
		const at = sheets.findIndex((sheet) => sheet.box.offsetTop + sheet.box.offsetHeight + 20 >= middle);
		place.textContent = sheets.length && !note?.endless ? `${(at < 0 ? sheets.length - 1 : at) + 1} / ${sheets.length}` : '';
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
		/** Without the tablet, the pages that are here can still be read. */
		tied() { label.update(); if (!tie.on) { save.disabled = true; end.hidden = true; dot.hidden = true; followButton.hidden = true; } },
		empty() { turn++; note = undefined; zoom = 1; setFollow(true); forget(sheets); sheets = []; title.textContent = say.loading; place.textContent = ''; },
		/** Only one note is shown, so there is no list to go back to. */
		alone(on: boolean, more: boolean, some: boolean) { backButton.hidden = on; end.hidden = !on; edit = more; pick = some; },
		live(id: string | null) { dot.hidden = !id || id !== note?.id; dot.dataset.id = id ?? ''; followButton.hidden = dot.hidden; },
		update(next: Note) {
			const before = note;
			note = next;
			title.textContent = note.title; document.title = `${note.title} - Folio`;
			dot.hidden = dot.dataset.id !== note.id; followButton.hidden = dot.hidden;
			desk.classList.toggle('endless', !!note.endless);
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
