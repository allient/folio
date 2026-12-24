import { icon, type Icon } from './art';
import { dialog } from './dialogs';
import { el, picture } from './dom';
import { Ask, Reply, type Blob, type Link } from './link';
import { fileName, type Item } from './model';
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
		/** [edit]: the tablet's Folio knows more than PDF. */
		offer(item: Pick<Item, 'id' | 'title' | 'book'>, edit: boolean) {
			const row = (name: Icon, title: string, what: string, kind: string, question: [number, string]) => el('button', { type: 'button', class: 'offer', click: () => void fetch(item, kind, question, view) }, icon(name), el('span', {}, el('strong', {}, title), el('small', {}, what)), icon('download'));
			const book = item.book;
			const view = dialog(say.downloadAs.replace('{name}', () => item.title), el('div', { class: 'offers' }, ...(book
				? [row('book-open', `${say.bookFile} (${book.format.toUpperCase()}, ${weight(book.size)})`, say.bookWhat, book.format.toLowerCase(), [Ask.file, `book\n${item.id}`])]
				: [row('file-text', 'PDF', capital(say.pdfWhat.replace(/^PDF[,，]\s*/, '')), 'pdf', edit ? [Ask.file, `pdf\n${item.id}`] : [Ask.pdf, item.id]), ...(edit ? [row('notebook-text', say.folioFile, say.folioWhat, 'folio', [Ask.file, `folio\n${item.id}`])] : [])])));
		},
	};
}
const capital = (text: string) => text.charAt(0).toUpperCase() + text.slice(1);
export const weight = (bytes: number) => (bytes < 1_000_000 ? `${Math.max(1, Math.round(bytes / 1000))} KB` : `${(bytes / 1_000_000).toFixed(bytes < 10_000_000 ? 1 : 0)} MB`);

/** Books on their way to the tablet: chosen, or dropped anywhere on the page. */
export function bookSender(link: Link, tell: Tell) {
	let allowed = false;
	let busy = false;
	let arrived: ((answer: Blob) => void) | undefined;
	type Sent = { file: File; row: HTMLElement; bar: HTMLProgressElement; words: HTMLElement };
	const queue: Sent[] = [];
	/** Stays while the window is closed, so opening it again shows how far the books are. */
	const rows = el('ul', { class: 'sending' });
	let view: ReturnType<typeof dialog> | undefined;
	const add = async (files: Iterable<File>) => {
		for (const file of files) {
			const bar = el('progress', { max: '1', value: '0', 'aria-label': file.name });
			const words = el('small', { role: 'status' }, weight(file.size));
			const row = el('li', {}, el('strong', {}, file.name), words, bar);
			rows.prepend(row); queue.push({ file, row, bar, words });
		}
		if (queue.length) show();
		if (busy) return;
		busy = true;
		try {
			for (let next = queue.shift(); next; next = queue.shift()) {
				const { file, row, bar, words } = next, name = file.name;
				const end = (text: string, good: boolean) => { const said = text.replace('{name}', () => name); words.textContent = said; bar.hidden = true; row.className = good ? 'good' : 'bad'; if (!view) tell(said); };
				if (!/\.(pdf|epub)$/i.test(name) || !file.size) { end(say.notSent, false); continue; }
				const say100 = (part: number) => { bar.value = part; words.textContent = `${Math.round(part * 100)}%`; };
				say100(0);
				// Other questions may be answered while the book is on its way: its answer is the one of its kind.
				const answered = new Promise<Blob>((done) => (arrived = done));
				await link.sendBook(file, say100);
				const good = (await answered).index === 1;
				end(good ? say.sent : say.notSent, good);
			}
		} catch { /* the connection ended, which the page shows by itself */ } finally { busy = false; }
	};
	const input = el('input', { type: 'file', accept: '.pdf,.epub,application/pdf,application/epub+zip', multiple: true, hidden: true, change: () => { void add([...(input.files ?? [])]); input.value = ''; } });
	const show = () => {
		if (view) return;
		view = dialog(say.sendTitle, el('div', { class: 'dropzone' }, icon('book-up'), el('p', {}, say.sendBody), el('button', { type: 'button', class: 'main', click: () => input.click() }, say.choose), input), rows);
		view.box.addEventListener('close', () => { view = undefined; if (!busy) rows.replaceChildren(); });
	};
	const invitation = el('span', {});
	const zone = el('div', { class: 'drop', hidden: true }, icon('book-up'), invitation);
	const files = (event: DragEvent) => [...(event.dataTransfer?.types ?? [])].includes('Files');
	const over = (event: DragEvent) => { if (!files(event)) return; event.preventDefault(); if (allowed && !view) { invitation.textContent = say.drop; zone.hidden = false; } };
	const out = (event: DragEvent) => { if (!event.relatedTarget) zone.hidden = true; };
	const drop = (event: DragEvent) => { if (!files(event)) return; event.preventDefault(); zone.hidden = true; if (allowed) void add([...event.dataTransfer!.files]); };
	document.addEventListener('dragover', over); document.addEventListener('dragleave', out); document.addEventListener('drop', drop);
	return {
		zone, show,
		allow(on: boolean) { allowed = on; },
		/** Whether [answer] was about a book. */
		answered(answer: Blob) { if (answer.kind !== Reply.book) return false; arrived?.(answer); return true; },
		end() { document.removeEventListener('dragover', over); document.removeEventListener('dragleave', out); document.removeEventListener('drop', drop); },
	};
}
