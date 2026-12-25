import { icon, type Icon } from './art';
import { dialog } from './dialogs';
import { el, picture } from './dom';
import { Ask, Reply, type Blob, type Link } from './link';
import { addAs, fileName, takes, tick, type AddAs, type Folder, type Item } from './model';
import { say } from './strings';

export type Asker = (kind: number, body?: Uint8Array | string) => Promise<Blob>;
export type Tell = (text: string, stays?: boolean) => void;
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

/** Files on their way to the tablet: chosen, or dropped anywhere on the page. They go to the folder that is open ([here]). */
export function fileSender(link: Link, tell: Tell, here: () => Folder | undefined) {
	let allowed = false;
	/** The tablet's Folio makes notebooks of files too; an older one takes only books. */
	let more = false;
	let chosen: AddAs = 'book';
	let editable = false;
	let busy = false;
	let arrived: ((answer: Blob) => void) | undefined;
	type Sent = { file: File; as?: AddAs; editable: boolean; folder?: string; row: HTMLElement; bar: HTMLProgressElement; words: HTMLElement };
	const queue: Sent[] = [];
	/** Stays while the window is closed, so opening it again shows how far the files are. */
	const rows = el('ul', { class: 'sending' });
	let view: ReturnType<typeof dialog> | undefined;
	const add = async (files: Iterable<File>) => {
		const folder = here()?.id;
		for (const file of files) {
			const as = addAs(file.name, chosen);
			const bar = el('progress', { max: '1', value: '0', 'aria-label': file.name });
			const words = el('small', { role: 'status' }, weight(file.size));
			const row = el('li', {}, el('strong', {}, file.name), words, bar);
			rows.prepend(row); queue.push({ file, as: more || as === 'book' ? as : undefined, editable, folder, row, bar, words });
		}
		if (queue.length) show();
		if (busy) return;
		busy = true;
		try {
			for (let next = queue.shift(); next; next = queue.shift()) {
				const { file, as, row, bar, words } = next, name = file.name;
				const end = (text: string, good: boolean) => { const said = text.replace('{name}', () => name); words.textContent = said; bar.hidden = true; row.className = good ? 'good' : 'bad'; if (!view) tell(said); };
				if (!as) { end(more ? say.notTaken : say.notSent, false); continue; }
				if (!file.size) { end(say.notAdded, false); continue; }
				// Making a notebook of a long document takes the tablet a while after the last part.
				const say100 = (part: number) => { if (part < 1) bar.value = part; else bar.removeAttribute('value'); words.textContent = part < 1 ? `${Math.round(part * 100)}%` : say.adding; };
				say100(0);
				// Other questions may be answered while the file is on its way: its answer is the one of its kind.
				const answered = new Promise<Blob>((done) => (arrived = done));
				await link.sendFile(file, more ? { as: as === 'notebook' && next.editable ? 'editable' : as, ...(next.folder ? { folder: next.folder } : {}) } : undefined, say100);
				const { index } = await answered;
				end(index === 1 ? say.sent : index === 2 ? say.wholeBackup : say.notAdded, index === 1);
			}
		} catch { /* the connection ended, which the page shows by itself */ } finally { busy = false; }
	};
	const input = el('input', { type: 'file', multiple: true, hidden: true, change: () => { void add([...(input.files ?? [])]); input.value = ''; } });
	/** One of a few, as radio buttons that look like [content]. */
	const radio = (group: string, on: boolean, pick: () => void, ...content: Node[]) => el('label', { class: group }, el('input', { type: 'radio', name: group, checked: on, change: pick }), ...content);
	const show = () => {
		if (view) return;
		const office = el('fieldset', { class: 'office' }, el('legend', {}, say.officeAs), radio('look', !editable, () => { editable = false; }, el('span', {}, say.officeLook)), radio('look', editable, () => { editable = true; }, el('span', {}, say.officeText)));
		const choose = (as: AddAs) => { chosen = as; office.hidden = as !== 'notebook'; input.accept = takes[as].map((kind) => `.${kind}`).join(','); };
		const way = (as: AddAs, name: Icon, title: string, what: string, kinds: string) => radio('way', chosen === as, () => choose(as), icon(name), el('strong', {}, title), el('span', {}, what), el('small', {}, kinds));
		const folder = here();
		choose(chosen);
		view = dialog(say.sendTitle, ...(more ? [el('fieldset', { class: 'ways' }, el('legend', {}, say.addAs),
			way('book', 'book-open', say.asBook, say.asBookWhat, 'PDF, EPUB'), way('notebook', 'notebook-text', say.asNotebook, say.asNotebookWhat, 'PDF, EPUB, Word, PowerPoint'), way('folio', 'file-text', say.folioFile, say.asFolioWhat, '.folio')), office] : []),
			el('div', { class: 'dropzone' }, icon('upload'), el('p', {}, more ? (folder ? say.dropInto.replace('{name}', () => folder.title) : say.dropFiles) : say.sendBody), el('button', { type: 'button', class: 'main', click: () => input.click() }, say.choose), input), rows);
		view.box.classList.toggle('wide', more);
		view.box.addEventListener('close', () => { view = undefined; chosen = 'book'; if (!busy) rows.replaceChildren(); });
	};
	const invitation = el('span', {});
	const zone = el('div', { class: 'drop', hidden: true }, icon('upload'), invitation);
	const files = (event: DragEvent) => [...(event.dataTransfer?.types ?? [])].includes('Files');
	const over = (event: DragEvent) => { if (!files(event)) return; event.preventDefault(); if (allowed && !view) { invitation.textContent = more ? say.dropAny : say.drop; zone.hidden = false; } };
	const out = (event: DragEvent) => { if (!event.relatedTarget) zone.hidden = true; };
	const drop = (event: DragEvent) => { if (!files(event)) return; event.preventDefault(); zone.hidden = true; if (allowed) void add([...event.dataTransfer!.files]); };
	document.addEventListener('dragover', over); document.addEventListener('dragleave', out); document.addEventListener('drop', drop);
	return {
		zone, show,
		allow(on: boolean, any: boolean) { allowed = on; more = any; },
		/** Whether [answer] was about a file sent. */
		answered(answer: Blob) { if (answer.kind !== Reply.book) return false; arrived?.(answer); return true; },
		end() { document.removeEventListener('dragover', over); document.removeEventListener('dragleave', out); document.removeEventListener('drop', drop); },
	};
}
