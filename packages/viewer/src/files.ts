import { icon, type Icon } from './art';
import { dialog } from './dialogs';
import { el, picture } from './dom';
import { Ask, Reply, type Blob, type Link } from './link';
import { addAs, fileName, nameParts, overall, takes, tick, type AddAs, type Folder, type Item, type Step } from './model';
import { say, type Strings } from './strings';

export type Asker = (kind: number, body?: Uint8Array | string) => Promise<Blob>;
/** Says [text] for a moment, with something to do about it when there is. */
export type Tell = (text: string, action?: { text: string; run: () => void }) => void;
export type Downloads = ReturnType<typeof downloads>;

/** Says what each file is for, how far it is, and where it went. */
export function downloads(ask: Asker, tell: Tell) {
	let heard: ((fraction: number) => void) | undefined;
	const fetch = async (item: Pick<Item, 'id' | 'title'>, kind: string, question: [number, string], view: ReturnType<typeof dialog>) => {
		const name = fileName(item.title, kind);
		const bar = el('progress', { max: '1', 'aria-label': say.preparing });
		const words = el('p', { role: 'status' }, say.preparing);
		view.inner.replaceChildren(view.inner.firstElementChild!, el('div', { class: 'going' }, words, bar));
		// Asked one after the other, so a second download starts to count when its own parts come.
		const answer = await new Promise<Blob>((done) => {
			const mine = (fraction: number) => { bar.value = fraction; words.textContent = say.downloading.replace('{p}', String(Math.floor(fraction * 100))); };
			heard = mine;
			void ask(...question).then((it) => { if (heard === mine) heard = undefined; done(it); });
		});
		if (answer.kind !== Reply.pdf && answer.kind !== Reply.file) { view.close(); return tell(say.failed); }
		const url = picture(answer.bytes, kind === 'pdf' ? 'application/pdf' : kind === 'epub' ? 'application/epub+zip' : 'application/octet-stream');
		el('a', { href: url, download: name }).click();
		setTimeout(() => URL.revokeObjectURL(url), 60_000);
		const text = say.downloaded.replace('{name}', () => name);
		if (!view.box.isConnected) return tell(`${text}. ${say.downloadedWhere}`);
		view.inner.replaceChildren(view.inner.firstElementChild!, el('div', { class: 'going done' }, icon('check'), el('div', {}, el('strong', {}, text), el('p', {}, say.downloadedWhere))), el('footer', {}, el('button', { type: 'button', class: 'main', click: view.close }, say.done)));
	};
	return {
		/** Whether [answer]'s parts were for a download. */
		part(kind: number, fraction: number) { if (kind === Reply.pdf || kind === Reply.file) heard?.(fraction); },
		/** [edit]: the tablet's Folio knows more than PDF. [pages]: how many can be chosen from, when it can send some of them. */
		offer(item: Pick<Item, 'id' | 'title' | 'book'>, edit: boolean, pages = 0) {
			const row = (name: Icon, title: string, what: string, kind: string, question: [number, string]) => el('button', { type: 'button', class: 'offer', click: () => void fetch(item, kind, question, view) }, icon(name), el('span', {}, el('strong', {}, title), el('small', {}, what)), icon('download'));
			const book = item.book;
			const view = dialog(say.downloadAs.replace('{name}', () => item.title), el('div', { class: 'offers' }, ...(book
				? [row('book-open', `${say.bookFile} (${book.format.toUpperCase()}, ${weight(book.size)})`, say.bookWhat, book.format.toLowerCase(), [Ask.file, `book\n${item.id}`])]
				: [row('file-text', 'PDF', capital(say.pdfWhat.replace(/^PDF[,，]\s*/, '')), 'pdf', edit ? [Ask.file, `pdf\n${item.id}`] : [Ask.pdf, item.id]),
					...(pages > 1 ? [el('button', { type: 'button', class: 'offer', click: () => choosePages(ask, view, pages, item, (list) => void fetch(list.length === pages ? item : { id: item.id, title: `${item.title} (${ranges(list)})` }, 'pdf', [Ask.file, `pdf\n${item.id}\n${list.join(',')}`], view)) }, icon('square-check'), el('span', {}, el('strong', {}, say.somePages), el('small', {}, say.somePagesWhat)), icon('chevron-right'))] : []), ...(edit ? [row('notebook-text', say.folioFile, say.folioWhat, 'folio', [Ask.file, `folio\n${item.id}`])] : [])])));
		},
	};
}
/** Page numbers as people write them: 1-3, 5. */
export const ranges = (list: number[]) => list.reduce<number[][]>((runs, page) => { const run = runs.at(-1); if (run && run[1] === page - 1) run[1] = page; else runs.push([page, page]); return runs; }, []).map(([from, to]) => (from === to ? `${from + 1}` : `${from + 1}-${to + 1}`)).join(', ');

/** The pages of a note as small pictures to tick, in the window [view]. */
function choosePages(ask: Asker, view: ReturnType<typeof dialog>, count: number, item: Pick<Item, 'id'>, done: (pages: number[]) => void) {
	let ticked = new Set<number>(), last: number | undefined;
	const urls: string[] = [], wanted: number[] = [];
	let loading = false;
	const tiles = Array.from({ length: count }, (_, page) => {
		const box = el('input', { type: 'checkbox', 'aria-label': say.page.replace('{n}', String(page + 1)), click: (event: MouseEvent) => { ticked = tick(ticked, page, event.shiftKey ? last : undefined); last = page; draw(); } });
		return { box, face: el('label', { class: 'paged' }, box, el('span', { class: 'leaf' }), el('small', {}, String(page + 1))) };
	});
	const go = el('button', { type: 'button', class: 'main', click: () => { if (!ticked.size) return; view.box.classList.remove('wide'); done([...ticked].sort((a, b) => a - b)); } });
	const all = el('button', { type: 'button', class: 'quiet', click: () => { ticked = ticked.size === count ? new Set() : new Set(tiles.keys()); draw(); } });
	const draw = () => {
		tiles.forEach(({ box }, page) => (box.checked = ticked.has(page)));
		all.textContent = ticked.size === count ? say.selectNone : say.selectAll;
		go.textContent = ticked.size ? `${say.downloadIt} (${ticked.size})` : say.downloadIt; go.disabled = !ticked.size;
	};
	// Only what is looked at is asked for, one after the other: a notebook can have hundreds of pages.
	const load = async () => {
		if (loading) return;
		loading = true;
		while (wanted.length && view.box.isConnected) {
			const page = wanted.shift()!, answer = await ask(Ask.thumb, `${item.id}\n${page}`);
			if (answer.kind !== Reply.thumb || !view.box.isConnected) continue;
			urls.push(picture(answer.bytes));
			tiles[page].face.querySelector('.leaf')!.replaceChildren(el('img', { src: urls.at(-1)!, alt: '' }));
		}
		loading = false;
	};
	const watch = new IntersectionObserver((entries) => { for (const entry of entries) if (entry.isIntersecting) { watch.unobserve(entry.target); wanted.push(tiles.findIndex(({ face }) => face === entry.target)); } void load(); }, { rootMargin: '200px' });
	view.box.addEventListener('close', () => { watch.disconnect(); urls.forEach((url) => URL.revokeObjectURL(url)); });
	view.inner.replaceChildren(view.inner.firstElementChild!, el('div', { class: 'ticks' }, ...tiles.map(({ face }) => face)), el('footer', { class: 'pinned' }, all, go));
	view.box.classList.add('wide'); draw(); tiles.forEach(({ face }) => watch.observe(face)); tiles[0].box.focus();
}
const capital = (text: string) => text.charAt(0).toUpperCase() + text.slice(1);
export const weight = (bytes: number) => (bytes < 1_000_000 ? `${Math.max(1, Math.round(bytes / 1000))} KB` : `${(bytes / 1_000_000).toFixed(bytes < 10_000_000 ? 1 : 0)} MB`);

/**
 * Sends files to the tablet, one after the other. A window asks what they become; how far they are shows in a panel in the corner,
 * so that the library can be used meanwhile. [folder] gives a folder by its id, or the one that is open.
 */
export function fileSender(link: Link, folder: (id?: string) => Folder | undefined) {
	let allowed = false;
	/** The tablet's Folio makes notebooks of files too; an older one takes only books. */
	let more = false;
	let chosen: AddAs = 'book';
	let editable = false;
	let busy = false, ended = false;
	let arrived: ((answer: Blob) => void) | undefined;
	type Sent = Step & { file: File; as?: AddAs; editable: boolean; folder?: string; why?: keyof Strings; row: HTMLElement };
	let sent: Sent[] = [];
	let view: ReturnType<typeof dialog> | undefined;

	// ---- The panel --------------------------------------------------------------------------------------------------
	const rows = el('ul', { class: 'files' });
	const title = el('strong', { role: 'status' }), percent = el('output', { 'aria-live': 'off' }), whole = el('progress', { max: '1' });
	const shut = el('button', { type: 'button', class: 'round', click: () => { sent = []; draw(); } }, icon('x'));
	const fold: HTMLElement = el('button', { type: 'button', class: 'summary', 'aria-expanded': 'true', click: () => unfold(!!rows.hidden) }, title, percent, icon('chevron-down'));
	const unfold = (on: boolean) => { rows.hidden = !on; fold.setAttribute('aria-expanded', String(on)); };
	const panel = el('section', { class: 'uploads', hidden: true }, el('header', {}, fold, shut), whole, rows);
	const words = (text: string, from: Record<string, string | number>) => Object.entries(from).reduce((all, [key, value]) => all.replace(`{${key}}`, () => String(value)), text);

	/** The line of one file. Its parts are filled again while it is on its way, and made anew when it goes a step further. */
	const paint = (one: Sent) => {
		const { row, state, file } = one, { bar, part, small } = parts(row);
		const known = Math.min(99, Math.floor(one.part * 100));
		if (state === 'adding') bar.removeAttribute('value'); else bar.value = state === 'done' ? 1 : one.part;
		part.textContent = state === 'done' ? '100%' : state === 'sending' ? `${known}%` : '';
		small.textContent = state === 'waiting' ? `${say.waiting}, ${weight(file.size)}` : state === 'sending' ? words(say.partOf, { a: weight(file.size * one.part), b: weight(file.size) }) : state === 'adding' ? say.adding : state === 'done' ? say.onTablet : say[one.why!] as string;
	};
	const parts = (row: HTMLElement) => ({ bar: row.querySelector('progress')!, part: row.querySelector('output')!, small: row.querySelector('small')! });
	const line = (one: Sent) => {
		const [start, end] = nameParts(one.file.name), { state } = one;
		const small = (name: Icon, text: string, run: () => void) => el('button', { type: 'button', class: 'round', 'aria-label': `${text}: ${one.file.name}`, title: text, click: run }, icon(name));
		one.row.className = state;
		one.row.replaceChildren(el('span', { class: 'format', 'aria-hidden': 'true' }, end.slice(end.lastIndexOf('.') + 1).slice(0, 5).toUpperCase() || '?'),
			el('span', { class: 'name', title: one.file.name }, el('span', {}, start), el('span', {}, end)), el('small'), el('output', { 'aria-live': 'off' }),
			...(state === 'done' ? [icon('check')] : state === 'waiting' ? [small('x', say.takeOut, () => { sent = sent.filter((it) => it !== one); draw(); })] : state === 'failed' && one.why === 'whyDamaged' && !ended ? [small('rotate-cw', say.retry, () => { one.part = 0; step(one, 'waiting'); void run(); })] : state === 'failed' ? [icon('circle-alert')] : []),
			el('progress', { max: '1', 'aria-label': one.file.name }));
		paint(one);
	};
	const step = (one: Sent, state: Step['state'], why?: keyof Strings) => { one.state = state; one.why = why; line(one); total(); };
	const total = () => {
		const all = overall(sent);
		title.textContent = all.busy ? words(say.uploadingOf, { i: all.at, n: sent.length }) : all.failed ? words(say.uploadedSome, { n: all.done, m: all.failed }) : all.done === 1 ? say.uploadedOne : words(say.uploadedAll, { n: all.done });
		percent.textContent = all.busy || all.done ? `${all.percent}%` : '';
		whole.value = all.percent / 100; panel.classList.toggle('done', !all.busy); shut.hidden = all.busy;
	};
	const draw = () => {
		panel.hidden = !sent.length; panel.setAttribute('aria-label', say.send); whole.setAttribute('aria-label', say.send);
		fold.title = say.showFiles; shut.title = say.close; shut.setAttribute('aria-label', say.close);
		sent.forEach(line); rows.replaceChildren(...sent.map((one) => one.row)); total();
	};

	// ---- Sending ----------------------------------------------------------------------------------------------------
	const add = (files: Iterable<File>, into = folder()?.id) => {
		// What ended before has been read by now.
		if (!busy) sent = [];
		const before = sent.length;
		for (const file of files) { const as = addAs(file.name, chosen); sent.push({ file, as: more || as === 'book' ? as : undefined, editable, folder: into, size: file.size, part: 0, state: 'waiting', row: el('li') }); }
		if (sent.length === before) return;
		if (!before) unfold(!matchMedia('(max-width: 620px)').matches);
		draw(); void run();
	};
	const run = async () => {
		if (busy || ended) return;
		busy = true;
		try {
			for (let next = sent.find((it) => it.state === 'waiting'); next; next = sent.find((it) => it.state === 'waiting')) {
				const one = next, { file, as } = one;
				if (!as) { step(one, 'failed', 'whyKind'); continue; }
				if (!file.size) { step(one, 'failed', 'whyDamaged'); continue; }
				step(one, 'sending');
				if (!rows.matches(':hover')) rows.scrollTop = one.row.offsetTop - rows.offsetTop - one.row.offsetHeight;
				// Other questions may be answered while the file is on its way: its answer is the one of its kind.
				const answered = new Promise<Blob>((done) => (arrived = done));
				await link.sendFile(file, more ? { as: as === 'notebook' && one.editable ? 'editable' : as, ...(one.folder ? { folder: one.folder } : {}) } : undefined, (part) => {
					one.part = part;
					// Making a notebook of a long document takes the tablet a while after the last part.
					if (part < 1) { paint(one); total(); } else step(one, 'adding');
				});
				const { index } = await answered;
				step(one, index === 1 ? 'done' : 'failed', index === 1 ? undefined : index === 2 ? 'whyBackup' : 'whyDamaged');
			}
		} catch { stop(); } finally { busy = false; }
	};
	/** The connection is gone, and with it what was not on the tablet yet. */
	const stop = () => { ended = true; sent.filter((it) => it.state !== 'done').forEach((it) => step(it, 'failed', it.why ?? 'whyEnded')); };

	// ---- The window -------------------------------------------------------------------------------------------------
	const input = el('input', { type: 'file', multiple: true, hidden: true, change: () => { const files = [...(input.files ?? [])]; input.value = ''; if (files.length) { add(files); view?.close(); } } });
	const target = el('div', { class: 'dropzone' });
	/** One of a few, as radio buttons that look like [content]. */
	const radio = (group: string, on: boolean, pick: () => void, ...content: Node[]) => el('label', { class: group }, el('input', { type: 'radio', name: group, checked: on, change: pick }), ...content);
	const show = () => {
		if (view) return;
		const office = el('fieldset', { class: 'office' }, el('legend', {}, say.officeAs), radio('look', !editable, () => { editable = false; }, el('span', {}, say.officeLook)), radio('look', editable, () => { editable = true; }, el('span', {}, say.officeText)));
		const choose = (as: AddAs) => { chosen = as; office.hidden = as !== 'notebook'; input.accept = takes[as].map((kind) => `.${kind}`).join(','); };
		const way = (as: AddAs, name: Icon, title: string, what: string, kinds: string) => radio('way', chosen === as, () => choose(as), icon(name), el('strong', {}, title), el('span', {}, what), el('small', {}, kinds));
		const into = folder();
		choose(chosen);
		target.replaceChildren(icon('upload'), el('p', {}, more ? (into ? say.dropInto.replace('{name}', () => into.title) : say.dropFiles) : say.sendBody), el('button', { type: 'button', class: 'main', click: () => input.click() }, say.choose), input);
		view = dialog(say.sendTitle, ...(more ? [el('fieldset', { class: 'ways' }, el('legend', {}, say.addAs),
			way('book', 'book-open', say.asBook, say.asBookWhat, 'PDF, EPUB'), way('notebook', 'notebook-text', say.asNotebook, say.asNotebookWhat, 'PDF, EPUB, Word, PowerPoint'), way('folio', 'file-text', say.folioFile, say.asFolioWhat, '.folio')), office] : []), target);
		view.box.classList.toggle('wide', more);
		view.box.addEventListener('close', () => { view = undefined; chosen = 'book'; });
	};

	// ---- Files dragged over the page: into the folder under them, or the one that is open ---------------------------
	const invitation = el('span', {});
	const zone = el('div', { class: 'drop', hidden: true }, el('p', {}, icon('upload'), invitation));
	let lit: HTMLElement | undefined;
	const light = (node?: HTMLElement) => { if (node === lit) return; lit?.classList.remove('into'); lit = node; lit?.classList.add('into'); };
	const files = (event: DragEvent) => [...(event.dataTransfer?.types ?? [])].includes('Files');
	const under = (event: DragEvent) => (view || !more ? undefined : (event.target as Element | null)?.closest?.<HTMLElement>('[data-folder]') ?? undefined);
	const dark = () => { zone.hidden = true; light(); target.classList.remove('into'); };
	const over = (event: DragEvent) => {
		if (!files(event)) return;
		event.preventDefault();
		if (!allowed) return;
		event.dataTransfer!.dropEffect = 'copy';
		if (view) { target.classList.add('into'); return; }
		const node = under(event), into = node ? (node.dataset.folder ? folder(node.dataset.folder) : undefined) : folder();
		light(node); zone.hidden = false;
		const text = !more ? say.drop : into || node ? say.dropTo.replace('{name}', () => into?.title ?? say.library) : say.dropAny;
		if (invitation.textContent !== text) invitation.textContent = text;
	};
	const out = (event: DragEvent) => { if (!event.relatedTarget) dark(); };
	const drop = (event: DragEvent) => {
		if (!files(event)) return;
		event.preventDefault();
		const node = under(event); dark();
		if (!allowed) return;
		// '' is the library itself, in no folder.
		if (node) add(event.dataTransfer!.files, node.dataset.folder); else add(event.dataTransfer!.files);
		view?.close();
	};
	document.addEventListener('dragover', over); document.addEventListener('dragleave', out); document.addEventListener('drop', drop);
	return {
		zone, panel, show,
		allow(on: boolean, any: boolean) { allowed = on; more = any; },
		/** Whether [answer] was about a file sent. */
		answered(answer: Blob) { if (answer.kind !== Reply.book) return false; arrived?.(answer); return true; },
		/** The words anew in another language. */
		speak() { draw(); },
		end() { stop(); document.removeEventListener('dragover', over); document.removeEventListener('dragleave', out); document.removeEventListener('drop', drop); },
	};
}
