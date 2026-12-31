import { folderArt, folderColors, icon, mark, type Icon } from './art';
import { askName, dialog, languageButton, menu, themeButton, type Choice } from './dialogs';
import { el, picture } from './dom';
import { weight, type Asker, type Downloads, type Tell } from './files';
import { Ask, Reply } from './link';
import { above, between, branches, counted, foldersIn, itemsIn, itemsOf, kinds, sorted, within, type Folder, type Item, type Kind, type Library, type Place, type Sort, clothOf, inkOn } from './model';
import { statusLabel, type Tie } from './status';
import { language, say } from './strings';

/** What stays when the page is drawn anew in another language. */
export type Kept = { place: Place; kind?: Kind; found?: Set<string>; words: string; picked?: Set<string>; top: number; pictures: Map<string, { at: string; url: string }> };
type Things = { notes: string[]; books: string[]; folders: string[] };
const kindIcon: Record<Kind, Icon> = { notebook: 'notebook-text', canvas: 'infinity', book: 'book-open' };
const decoder = new TextDecoder();
const remember = (key: string, value: string) => { try { localStorage.setItem(key, value); } catch { /* private window */ } };
const remembered = (key: string) => { try { return localStorage.getItem(key); } catch { return null; } };

/** The library: a sidebar (a drawer on a phone), and the folders, notebooks, canvases and books of the place that is open. */
export function library(ask: Asker, tell: Tell, open: (id: string) => void, leave: () => void, send: () => void, files: Downloads, tablet: string, tie: Tie, translate: () => void, was?: Kept) {
	const kindName: Record<Kind, string> = { notebook: say.notebooks, canvas: say.canvases, book: say.books };
	let list: Library = { all: true, live: null, folders: [], notes: [] };
	let place: Place = was?.place ?? { in: 'library' };
	let kind: Kind | undefined = was?.kind;
	let found: Set<string> | undefined = was?.found;
	let sort = (['edited', 'created', 'name'].find((it) => it === remembered('sort')) ?? 'edited') as Sort;
	let rows = remembered('view') === 'list';
	/** Closed folders of the sidebar, and '' while it lists none at all. */
	const folded = new Set<string>((() => { try { const kept: unknown = JSON.parse(remembered('folded') ?? '[]'); return Array.isArray(kept) ? kept.map(String) : []; } catch { return []; } })());
	const fold = (id: string, shut: boolean) => { if (shut === folded.has(id)) return; if (shut) folded.add(id); else folded.delete(id); remember('folded', JSON.stringify([...folded])); };
	/** Chosen things while selecting; undefined otherwise. */
	let picked: Set<string> | undefined = was?.picked;

	// ---- What the tablet is asked to change -------------------------------------------------------------------------
	const change = async (what: Record<string, unknown>, done?: string) => {
		const answer = await ask(Ask.change, JSON.stringify(what));
		if (answer.kind === Reply.changed && answer.index === 1) { if (done) tell(done); return true; }
		tell(say.notChanged); return false;
	};
	/** A question has room for some hundred things. */
	const changeAll = async (what: Record<string, unknown>, things: Things, done: string) => {
		const { notes, books, folders } = things;
		for (let at = 0; at < Math.max(notes.length, books.length, folders.length); at += 400)
			if (!(await change({ ...what, notes: notes.slice(at, at + 400), books: books.slice(at, at + 400), folders: folders.slice(at, at + 400) }))) return false;
		if (done) tell(done);
		pick(undefined);
		return true;
	};
	const thingsOf = (item: Item): Things => ({ notes: item.book ? [] : [item.id], books: item.book ? [item.id] : [], folders: [] });
	const pickedThings = (): Things => { const items = itemsOf(list).filter((item) => picked?.has(item.id)); return { notes: items.filter((it) => !it.book).map((it) => it.id), books: items.filter((it) => it.book).map((it) => it.id), folders: list.folders.filter((folder) => picked?.has(folder.id)).map((folder) => folder.id) }; };
	const openFolder = () => (place.in === 'folder' ? list.folders.find((it) => it.id === (place as { id: string }).id) : undefined);
	const folderName = (id: string | null) => list.folders.find((folder) => folder.id === id)?.title ?? say.library;
	const canMove = (things: Things, to: string | null) => {
		if (things.folders.length && to && within(list, new Set(things.folders)).has(to)) return false;
		const items = new Map(itemsOf(list).map((item) => [item.id, item.folder]));
		return [...things.notes, ...things.books].some((id) => items.get(id) !== to) || things.folders.some((id) => (list.folders.find((it) => it.id === id)?.parent ?? null) !== to);
	};
	const sizeOf = (things: Things) => things.notes.length + things.books.length + things.folders.length;
	/** Puts back what was moved last. */
	let undo: (() => void) | undefined;
	const move = async (things: Things, to: string | null) => {
		// Things that lay in different folders, as in Books, each go back to their own.
		const from = new Map<string | null, Things>();
		const was = (id: string | null) => from.get(id) ?? from.set(id, { notes: [], books: [], folders: [] }).get(id)!;
		for (const item of itemsOf(list)) if (things.notes.includes(item.id)) was(item.folder).notes.push(item.id); else if (things.books.includes(item.id)) was(item.folder).books.push(item.id);
		for (const folder of list.folders) if (things.folders.includes(folder.id)) was(folder.parent ?? null).folders.push(folder.id);
		if (!(await changeAll({ do: 'move', to }, things, ''))) return;
		const back = () => { if (undo !== back) return; undo = undefined; void (async () => { for (const [old, those] of from) if (!(await changeAll({ do: 'move', to: old }, those, ''))) return; })(); };
		undo = back;
		tell(say.moved.replace('{name}', () => folderName(to)), { text: say.undo, run: back });
	};

	// ---- Windows ----------------------------------------------------------------------------------------------------
	const askMove = (title: string, things: Things) => {
		const row = (id: string | null, name: string, depth: number, art: Node) => {
			const button = el('button', { type: 'button', disabled: !canMove(things, id), click: () => { window.close(); void move(things, id); } }, art, el('span', {}, name));
			button.style.setProperty('--depth', String(depth));
			return button;
		};
		const window = dialog(title, el('div', { class: 'places' }, row(null, say.noFolder, 0, icon('library')), ...list.folders.map((folder) => row(folder.id, folder.title, folder.depth, art(folder)))));
	};
	const taken = (except?: string) => (name: string) => (list.folders.some((folder) => folder.id !== except && folder.title.toLowerCase() === name.toLowerCase()) ? say.nameTaken : undefined);
	/** What goes into a new folder once the tablet lists it: its answer does not say the id. */
	let filling: { title: string; things: Things; made: boolean } | undefined;
	const fill = () => {
		const folder = filling?.made ? list.folders.find((it) => it.title.toLowerCase() === filling!.title.toLowerCase()) : undefined;
		if (folder) { const { things } = filling!; filling = undefined; void move(things, folder.id); }
	};
	const newFolder = (inside: string | null, things?: Things) => {
		let color: string = 'sage';
		const preview = el('div', { class: 'preview' }, folderArt({ color, style: 'classic' }));
		const colors = el('fieldset', {}, el('legend', {}, say.folderColor), ...folderColors.map((id) => el('label', { class: `swatch tint-${id}`, title: say[id] },
			el('input', { type: 'radio', name: 'color', value: id, checked: id === color, 'aria-label': say[id], change: () => { color = id; preview.replaceChildren(folderArt({ color, style: 'classic' })); } }))));
		askName(say.newFolder, say.folderName, '', say.create, taken(), (title) => { if (inside) [inside, ...above(list.folders, inside)].forEach((id) => fold(id, false)); else fold('', false); filling = things && { title, things, made: false }; void change({ do: 'folder', title, color, to: inside }).then((made) => { if (made && filling) { filling.made = true; fill(); } else filling = undefined; }); }, [colors, preview]);
	};
	const rename = (item: Item) => askName(say.rename, say.name, item.title, say.save, () => undefined, (title) => void change({ do: 'rename', ...thingsOf(item), title }));
	const renameFolder = (folder: Folder) => askName(say.rename, say.folderName, folder.title, say.save, taken(folder.id), (title) => void change({ do: 'rename', folders: [folder.id], title }));
	const showBook = (item: Item) => {
		const book = item.book!;
		const window = dialog(item.title, el('div', { class: 'about' }, cover(item, false), el('div', {},
			...(book.author ? [el('p', { class: 'author' }, say.author.replace('{name}', () => book.author))] : []),
			el('p', {}, [book.format.toUpperCase(), ...(book.pages ? [pages(book.pages)] : []), ...(book.size ? [weight(book.size)] : [])].join(', ')),
			el('p', {}, progress(book.progress)), el('progress', { max: '1', value: String(book.progress), 'aria-hidden': 'true' }),
			el('button', { type: 'button', class: 'main', click: () => { window.close(); files.offer(item, true); } }, icon('download'), say.downloadIt),
			el('button', { type: 'button', click: () => { window.close(); favorite([item], !item.favorite); } }, icon('star'), item.favorite ? say.unfavorite : say.favorite))));
	};

	// ---- Menus ------------------------------------------------------------------------------------------------------
	const favorite = (items: Item[], on: boolean) => void changeAll({ do: 'favorite', on }, { notes: items.filter((it) => !it.book).map((it) => it.id), books: items.filter((it) => it.book).map((it) => it.id), folders: [] }, '');
	const openItem = (item: Item) => (item.book ? showBook(item) : open(item.id));
	const itemMenu = (item: Item, at: HTMLElement | { x: number; y: number }) => {
		const choices: Choice[] = [{ icon: kindIcon[item.kind], text: say.open, run: () => openItem(item) }, { icon: 'download', text: say.downloadIt, run: () => files.offer(item, !!list.edit, list.pick && item.kind === 'notebook' ? item.note!.pages : 0) }];
		if (list.edit) choices.push({ icon: 'star', text: item.favorite ? say.unfavorite : say.favorite, run: () => favorite([item], !item.favorite) }, { icon: 'pencil', text: say.rename, run: () => rename(item) },
			{ icon: 'folder-input', text: say.move, run: () => askMove(say.moveTo.replace('{name}', () => item.title), thingsOf(item)) }, { icon: 'folder-plus', text: say.intoNew, run: () => newFolder(openFolder()?.id ?? null, thingsOf(item)) },
			...(item.book ? [] : [{ icon: 'copy' as Icon, text: say.copy, run: () => void change({ do: 'copy', notes: [item.id] }, say.copied.replace('{name}', () => item.title)) }]),
			{ icon: 'square-check', text: say.select, run: () => pick(new Set([item.id])) });
		menu(item.title, at, choices);
	};
	const folderMenu = (folder: Folder, at: HTMLElement | { x: number; y: number }) => menu(folder.title, at, [
		{ icon: 'folder', text: say.open, run: () => go({ in: 'folder', id: folder.id }) },
		{ icon: 'pencil', text: say.rename, run: () => renameFolder(folder) },
		{ icon: 'folder-input', text: say.move, run: () => askMove(say.moveTo.replace('{name}', () => folder.title), { notes: [], books: [], folders: [folder.id] }) },
		{ icon: 'folder-plus', text: say.newFolder, run: () => newFolder(folder.id) },
		{ icon: 'square-check', text: say.select, run: () => pick(new Set([folder.id])) }]);
	const askMovePicked = () => {
		const things = pickedThings(), count = sizeOf(things), id = [...things.notes, ...things.books, ...things.folders][0];
		askMove(count === 1 ? say.moveTo.replace('{name}', () => items.get(id)?.title ?? folderName(id)) : say.moveMany.replace('{n}', String(count)), things);
	};
	const intoNew = () => newFolder(openFolder()?.id ?? null, pickedThings());
	const pickedMenu = (at: { x: number; y: number }) => menu(say.selected.replace('{n}', String(picked!.size)), at, [
		{ icon: 'folder-input', text: say.move, run: askMovePicked }, { icon: 'folder-plus', text: say.intoNew, run: intoNew }, { icon: 'x', text: say.selectNone, run: () => pick(undefined) }]);
	/** A right click where nothing lies: what can be done with the place itself. */
	const placeMenu = (at: { x: number; y: number }) => menu(openFolder()?.title ?? say.library, at, [
		...(list.edit ? [{ icon: 'folder-plus' as Icon, text: say.newFolder, run: () => newFolder(openFolder()?.id ?? null) }] : []),
		{ icon: 'upload', text: say.uploadHere, run: send },
		...(list.edit && shown.length ? [{ icon: 'square-check' as Icon, text: say.selectAll, run: () => pick(new Set(shown)) }] : []),
		...(place.in === 'recent' && !found ? [] : [{ icon: 'arrow-up-down' as Icon, text: `${say.sortBy}: ${sortNames()[sort]}`, run: () => sortMenu(at) }]),
		{ icon: rows ? 'layout-grid' : 'list', text: rows ? say.asGrid : say.asList, run: turnView }]);
	const sortNames = (): Record<Sort, string> => ({ edited: say.sortEdited, created: say.sortCreated, name: say.sortName });
	const sortMenu = (at: HTMLElement | { x: number; y: number }) => menu(say.sortBy, at, (Object.keys(sortNames()) as Sort[]).filter((it) => it !== 'created' || list.edit).map((it) => ({ icon: 'arrow-up-down' as Icon, text: sortNames()[it], on: it === sort, run: () => { sort = it; remember('sort', it); draw(); } })));
	const turnView = () => { rows = !rows; remember('view', rows ? 'list' : 'grid'); draw(); };
	const more = (name: string, show: (at: HTMLElement) => void, key: string): HTMLElement => {
		const button: HTMLElement = el('button', { type: 'button', class: 'round more', 'data-key': `more ${key}`, 'aria-haspopup': 'menu', 'aria-label': say.options.replace('{name}', () => name), click: () => show(button) }, icon('ellipsis-vertical'));
		return button;
	};
	const byRight = (node: HTMLElement, show: (at: { x: number; y: number }) => void) => node.addEventListener('contextmenu', (event) => { event.preventDefault(); event.stopPropagation(); show({ x: event.clientX, y: event.clientY }); });

	// ---- Dragging onto folders --------------------------------------------------------------------------------------
	let dragged: Things | undefined;
	/** The page is not drawn anew under a drag: that would end it. */
	let late = false;
	let source: HTMLElement | undefined;
	const slip = el('div', { class: 'slip', 'aria-hidden': 'true' });
	const drag = (node: HTMLElement, things: () => Things) => {
		if (!list.edit) return;
		node.draggable = true;
		node.addEventListener('dragstart', (event) => {
			dragged = things(); source = node;
			const { notes, books, folders } = dragged, count = sizeOf(dragged), folder = list.folders.find((it) => it.id === folders[0]), item = items.get(notes[0] ?? books[0]);
			// A small slip instead of the whole cover, which would hide the folders it is held over.
			slip.replaceChildren(folder && !item ? art(folder) : icon(item ? kindIcon[item.kind] : 'folder'), el('span', {}, count === 1 ? item?.title ?? folder?.title ?? '' : say.items.replace('{n}', String(count))));
			event.dataTransfer!.setDragImage(slip, -12, -8); event.dataTransfer!.setData('text/plain', ''); event.dataTransfer!.effectAllowed = 'move'; view.classList.add('dragging');
		});
		node.addEventListener('dragend', () => { dragged = undefined; source = undefined; clearTimeout(waiting); view.classList.remove('dragging'); if (late) { late = false; draw(); } });
	};
	const takes = (node: HTMLElement, to: string | null) => {
		// Files from the computer go there too: fileSender looks for this.
		node.dataset.folder = to ?? '';
		const ok = () => !!dragged && canMove(dragged, to);
		node.addEventListener('dragover', (event) => { if (ok()) { event.preventDefault(); event.dataTransfer!.dropEffect = 'move'; node.classList.add('into'); } });
		node.addEventListener('dragleave', (event) => { if (!node.contains(event.relatedTarget as Node | null)) node.classList.remove('into'); });
		node.addEventListener('drop', (event) => { event.preventDefault(); node.classList.remove('into'); if (ok()) void move(dragged!, to); });
	};
	/** A closed branch opens while something is held over it. */
	let waiting = 0;
	const opens = (node: HTMLElement, id: string) => {
		node.addEventListener('dragenter', () => { clearTimeout(waiting); waiting = window.setTimeout(() => { if (source && side.contains(source)) return; fold(id, false); drawSide(); }, 700); });
		node.addEventListener('dragleave', (event) => { if (!node.contains(event.relatedTarget as Node | null)) clearTimeout(waiting); });
		node.addEventListener('drop', () => clearTimeout(waiting));
	};

	// ---- Pictures ---------------------------------------------------------------------------------------------------
	const pictures = was?.pictures ?? new Map<string, { at: string; url: string }>();
	const faces = new Map<string, HTMLElement>();
	const wanted: string[] = [];
	const itemOf = new Map<Element, string>();
	const watch = new IntersectionObserver((entries) => { for (const entry of entries) if (entry.isIntersecting) { watch.unobserve(entry.target); const id = itemOf.get(entry.target); if (id) wanted.push(id); } void load(); }, { rootMargin: '200px' });
	/** Another one when the picture is: a cover does not change with the pages. */
	const stamp = (item: Item) => (item.note ? item.note.cover ?? String(item.note.at) : 'book');
	let loading = false;
	const load = async () => {
		if (loading) return;
		loading = true;
		while (wanted.length) {
			const id = wanted.shift()!;
			const item = items.get(id);
			if (!item) continue;
			if (pictures.get(id)?.at === stamp(item)) { const face = faces.get(id); if (face) paint(face, id); continue; }
			const at = stamp(item), answer = await ask(item.book || item.note?.cover ? Ask.cover : Ask.thumb, id);
			if (answer.kind !== Reply.thumb) continue;
			const old = pictures.get(id)?.url;
			pictures.set(id, { at, url: picture(answer.bytes) });
			const face = faces.get(id);
			if (face) paint(face, id);
			document.querySelectorAll<HTMLElement>('dialog .cover').forEach((other) => { if (other.dataset.id === id) paint(other, id); });
			if (old) URL.revokeObjectURL(old);
		}
		loading = false;
	};
	const paint = (face: HTMLElement, id: string) => { const url = pictures.get(id)?.url; if (url) { face.querySelector('img')?.remove(); face.classList.add('painted'); const img = el('img', { src: url, alt: '', draggable: 'false' }); if (face.classList.contains('book')) img.onload = () => face.classList.toggle('lying', img.naturalWidth > img.naturalHeight); face.prepend(img); } };
	/** The same frame for all of one sort, whatever the shape of the page. [kept] ones move from drawing to drawing, so that nothing blinks. */
	const cover = (item: Item, kept = true) => {
		const known = kept ? faces.get(item.id) : undefined;
		const shape = (face: HTMLElement) => { face.classList.toggle('wide', !!item.note && !item.note.cover && !item.note.canvas && item.note.shape < 1); face.classList.toggle('bound', !!item.note?.cover); };
		const dress = (face: HTMLElement) => {
			shape(face);
			const cloth = clothOf(list, item), read = item.book?.progress ?? 0;
			face.style.setProperty('--cloth', cloth); face.style.setProperty('--on-cloth', inkOn(cloth));
			// A ribbon hangs in a book that was begun, longer the further it was read.
			face.classList.toggle('begun', read > 0 && read < 1); face.style.setProperty('--read', String(Math.min(1, Math.max(0, read))));
		};
		if (known) { dress(known); return known; }
		const face = el('div', { class: `cover ${item.kind}` });
		dress(face);
		// Bound in cloth with its title until its cover is here, or when it has none.
		if (item.book) { face.classList.add('cloth', item.book.format.toLowerCase() === 'epub' ? 'bookbound' : 'sheaf'); face.append(el('span', {}, item.title)); }
		if (kept) { faces.set(item.id, face); itemOf.set(face, item.id); }
		else face.dataset.id = item.id;
		paint(face, item.id);
		return face;
	};

	// ---- What is on the page ----------------------------------------------------------------------------------------
	const day = new Intl.DateTimeFormat(language, { dateStyle: 'medium' });
	const pages = (count: number) => (count === 1 ? say.onePage : say.pages.replace('{n}', String(count)));
	const progress = (part: number) => (part > 0.001 ? say.read.replace('{p}', String(Math.max(1, Math.round(part * 100)))) : say.unread);
	const art = (folder: Folder) => folderArt({ color: folder.color ?? 'sage', style: folder.style ?? 'classic' });
	const card = (item: Item) => {
		const live = item.id === list.live, on = picked?.has(item.id);
		const book = item.book;
		const face = el('button', { type: 'button', class: 'face', 'data-key': item.id, ...(picked ? { 'aria-pressed': String(!!on) } : {}), click: (event: MouseEvent) => press(event, item.id, () => openItem(item)) },
			cover(item), el('span', { class: 'words' }, el('strong', { title: item.title }, item.title),
				el('small', {}, live ? say.live : book ? book.author || book.format.toUpperCase() : item.note!.endless ? say.endless : item.kind === 'canvas' ? day.format(item.at) : pages(item.note!.pages)),
				...(live ? [] : [el('small', { class: 'when' }, book ? progress(book.progress) : item.kind === 'canvas' && !item.note!.endless ? '' : day.format(item.at))])));
		const node = el('article', { class: `item ${item.kind}`, 'data-id': item.id }, face);
		if (live) node.classList.add('islive');
		if (item.favorite) node.append(el('span', { class: 'starred', role: 'img', 'aria-label': say.favorites }, icon('star')));
		if (picked) { node.classList.add('picking'); node.append(el('span', { class: 'tick', 'aria-hidden': 'true' }, icon('check'))); }
		else node.append(more(item.title, (at) => itemMenu(item, at), item.id));
		byRight(node, (at) => (on ? pickedMenu(at) : itemMenu(item, at)));
		drag(node, () => (picked?.has(item.id) ? pickedThings() : thingsOf(item)));
		return node;
	};
	const folderTile = (folder: Folder) => {
		const count = counted(list, folder.id);
		const on = picked?.has(folder.id);
		const node = el('article', { class: 'folder', 'data-id': folder.id }, el('button', { type: 'button', class: 'face', 'data-key': `folder ${folder.id}`, ...(picked ? { 'aria-pressed': String(!!on) } : {}), click: (event: MouseEvent) => press(event, folder.id, () => go({ in: 'folder', id: folder.id })) }, art(folder), el('span', { class: 'words' }, el('strong', { title: folder.title }, folder.title), el('small', {}, count === 1 ? say.oneItem : say.items.replace('{n}', String(count))))));
		if (list.edit) { node.append(picked ? el('span', { class: 'tick', 'aria-hidden': 'true' }, icon('check')) : more(folder.title, (at) => folderMenu(folder, at), folder.id)); byRight(node, (at) => (on ? pickedMenu(at) : folderMenu(folder, at))); drag(node, () => (picked?.has(folder.id) ? pickedThings() : { notes: [], books: [], folders: [folder.id] })); takes(node, folder.id); }
		return node;
	};
	let items = new Map<string, Item>();
	const main = el('div', { class: 'sections' });
	const heading = el('div', { class: 'heading' });
	const crumbs = el('nav', { class: 'crumbs', 'aria-label': say.folders });
	const chips = el('div', { class: 'chips' });
	const side = el('nav', { 'aria-label': say.library });
	const selection = el('div', { class: 'selection', role: 'toolbar', hidden: true });

	const go = (to: Place) => { place = to; last = undefined; picked = undefined; if (to.in === 'folder') above(list.folders, to.id).forEach((id) => fold(id, false)); kind = undefined; drawer(false); if (search.value) { search.value = ''; found = undefined; } draw(); scroller.scrollTop = 0; };
	const pick = (to: Set<string> | undefined) => { if (picked === to) return; picked = to; draw(); };
	/** What the page shows, in its order: for Shift and for all. */
	let shown: string[] = [], last: string | undefined;
	const toggle = (id: string) => { const next = new Set(picked); if (!next.delete(id)) next.add(id); last = id; pick(next); };
	/** A click opens, or ticks while selecting. With Ctrl or ⌘ it always ticks, with Shift all from the last one, as with files. */
	const press = (event: MouseEvent, id: string, run: () => void) => {
		if (list.edit && event.shiftKey) { const row = between(shown, id, last); last ??= id; pick(new Set([...(picked ?? []), ...row])); }
		else if (picked || (list.edit && (event.ctrlKey || event.metaKey))) toggle(id);
		else run();
	};

	const refocus = (key: string) => side.querySelector<HTMLElement>(`[data-key="${CSS.escape(key)}"]`)?.focus({ preventScroll: true });
	const drawSide = () => {
		const all = itemsOf(list);
		const link = (to: Place, art: Node, name: string, count: number | undefined, depth = 0) => {
			const here = !found && to.in === place.in && (to.in !== 'folder' || place.in !== 'folder' || to.id === place.id);
			const button = el('button', { type: 'button', 'data-key': `side ${to.in}${to.in === 'folder' ? to.id : ''}`, click: () => go(to) }, art, el('span', {}, name), ...(count === undefined ? [] : [el('small', {}, String(count))]));
			button.style.setProperty('--depth', String(Math.min(depth, 5)));
			if (here) button.setAttribute('aria-current', 'page');
			return button;
		};
		const top = link({ in: 'library' }, icon('library'), say.library, undefined);
		if (list.edit) takes(top, null);
		side.replaceChildren(top,
			...(list.edit ? [link({ in: 'recent' }, icon('clock'), say.recent, undefined), link({ in: 'favorites' }, icon('star'), say.favorites, all.filter((item) => item.favorite).length)] : []),
			...kinds.filter((it) => it !== 'book' || list.books).map((it) => link({ in: it }, icon(kindIcon[it]), kindName[it], all.filter((item) => item.kind === it).length)),
			el('div', { class: 'group' }, el('h2', {}, list.folders.length ? el('button', { type: 'button', 'data-key': 'side folders', 'aria-expanded': String(!folded.has('')), click: () => { fold('', !folded.has('')); drawSide(); refocus('side folders'); } }, say.folders, icon('chevron-down')) : say.folders), ...(list.edit ? [el('button', { type: 'button', class: 'round', 'data-key': 'side new', 'aria-label': say.newFolder, title: say.newFolder, click: () => { drawer(false); newFolder(null); } }, icon('folder-plus'))] : [])),
			...(folded.has('') ? [] : branches(list.folders, folded)).map(({ folder, holds, shut }) => { const row = link({ in: 'folder', id: folder.id }, art(folder), folder.title, undefined, folder.depth); if (list.edit) { takes(row, folder.id); if (shut) opens(row, folder.id); byRight(row, (at) => folderMenu(folder, at)); drag(row, () => ({ notes: [], books: [], folders: [folder.id] })); }
				if (!holds) return row;
				// Beside the row, not in it: one opens the folder, the other its branch.
				const key = `fold ${folder.id}`, label = say.foldersInside.replace('{name}', () => folder.title);
				return el('div', { class: 'branch' }, row, el('button', { type: 'button', class: 'fold', 'data-key': key, 'aria-expanded': String(!shut), 'aria-label': label, title: label, click: () => { fold(folder.id, !shut); drawSide(); refocus(key); } }, icon('chevron-down')));
			}));
	};

	const draw = () => {
		if (dragged) { late = true; return; }
		const focused = (document.activeElement as HTMLElement | null)?.dataset?.key;
		const here = itemsIn(list, place, found);
		items = new Map(itemsOf(list).map((item) => [item.id, item]));
		for (const id of [...faces.keys()]) if (!items.has(id)) { const face = faces.get(id)!; watch.unobserve(face); itemOf.delete(face); faces.delete(id); const old = pictures.get(id); if (old) { URL.revokeObjectURL(old.url); pictures.delete(id); } }
		const kept = new Set(list.folders.map((it) => it.id));
		if (picked) picked = new Set([...picked].filter((id) => items.has(id) || kept.has(id)));
		drawSide();

		// Title, with the way back out of a folder.
		const folder = openFolder();
		const name = found ? say.search : folder?.title ?? (place.in === 'recent' ? say.recent : place.in === 'favorites' ? say.favorites : place.in === 'library' || place.in === 'folder' ? say.library : kindName[place.in]);
		const parent = folder?.parent ?? null;
		const back = folder && !found ? el('button', { type: 'button', class: 'round', 'data-key': 'back', 'aria-label': folderName(parent), title: folderName(parent), click: () => go(parent ? { in: 'folder', id: parent } : { in: 'library' }) }, icon('arrow-left')) : undefined;
		if (back && list.edit) takes(back, parent);
		const way = folder && !found ? [null, ...above(list.folders, folder.id).reverse()].map((id) => {
			const step = el('button', { type: 'button', 'data-key': `way ${id ?? ''}`, click: () => go(id ? { in: 'folder', id } : { in: 'library' }) }, folderName(id));
			if (list.edit) takes(step, id);
			return step;
		}) : [];
		crumbs.hidden = !way.length; crumbs.replaceChildren(...way.flatMap((step) => [step, icon('chevron-right')]));

		// Filters, where there is more than one sort of thing.
		const present = kinds.filter((it) => here.some((item) => item.kind === it));
		const single = kinds.includes(place.in as Kind) && !found;
		if (kind && !present.includes(kind)) kind = undefined;
		const folders = found || kind ? [] : place.in === 'library' ? foldersIn(list, null) : folder ? foldersIn(list, folder.id) : [];
		const chip = (it: Kind | undefined, text: string, count: number) => { const button = el('button', { type: 'button', class: 'chip', 'data-key': `chip ${it}`, 'aria-pressed': String(kind === it), click: () => { kind = it; draw(); } }, text, el('small', {}, String(count))); return button; };
		const sortButton: HTMLElement = el('button', { type: 'button', class: 'quiet sort', 'data-key': 'sort', 'aria-haspopup': 'menu', 'aria-label': `${say.sortBy}: ${sortNames()[sort]}`, title: say.sortBy, click: () => sortMenu(sortButton) }, icon('arrow-up-down'), el('span', {}, sortNames()[sort]));
		chips.hidden = single || present.length < 2;
		chips.replaceChildren(chip(undefined, say.filterAll, here.length), ...present.map((it) => chip(it, kindName[it], here.filter((item) => item.kind === it).length)));
		heading.replaceChildren(...(back ? [back] : []), el('h1', {}, name), ...(folder && list.edit && !found ? [more(folder.title, (at) => folderMenu(folder, at), 'here')] : []), el('span', { class: 'gap' }),
			...(place.in === 'recent' && !found ? [] : [sortButton]),
			el('button', { type: 'button', class: 'round', 'data-key': 'view', 'aria-label': rows ? say.asGrid : say.asList, title: rows ? say.asGrid : say.asList, click: turnView }, icon(rows ? 'layout-grid' : 'list')),
			...(list.edit ? [el('button', { type: 'button', class: 'round', 'data-key': 'new folder', 'aria-label': say.newFolder, title: say.newFolder, click: () => newFolder(folder?.id ?? null) }, icon('folder-plus'))] : []),
			...(list.edit && here.length + folders.length ? [el('button', { type: 'button', class: 'round', 'data-key': 'select', 'aria-pressed': String(!!picked), 'aria-label': say.select, title: say.select, click: () => pick(picked ? undefined : new Set()) }, icon('square-check'))] : []));

		// Folders first, then each sort of thing in a section of its own.
		const ordered = place.in === 'recent' && !found ? here : sorted(here, sort, language);
		const section = (title: string, className: string, content: HTMLElement[]) => el('section', { class: className, 'aria-label': title }, ...(single ? [] : [el('h2', {}, title)]), el('div', { class: 'grid' }, ...content));
		const sections = [...(folders.length ? [section(say.folders, 'folders', folders.map(folderTile))] : []),
			...present.filter((it) => !kind || kind === it).map((it) => section(kindName[it], `${it}-shelf`, ordered.filter((item) => item.kind === it).map(card)))];
		shown = [...folders.map((it) => it.id), ...present.filter((it) => !kind || kind === it).flatMap((it) => ordered.filter((item) => item.kind === it).map((item) => item.id))];
		main.className = rows ? 'sections rows' : 'sections';
		if (sections.length) main.replaceChildren(...sections);
		else {
			const [art, text, hint]: [Icon, string, string?] = found ? ['search', say.nothingFound] : place.in === 'favorites' ? ['star', say.noFavorites] : place.in === 'recent' ? ['clock', say.noRecent] : place.in === 'book' ? ['book-open', say.noBooks] : folder ? ['folder', say.emptyFolder, list.edit ? say.emptyHint : undefined] : ['library', say.nothing];
			main.replaceChildren(el('div', { class: 'empty' }, icon(art), el('p', {}, text), ...(hint ? [el('p', {}, hint)] : []), ...(place.in === 'book' && !found ? [el('button', { type: 'button', class: 'main', click: send }, icon('upload'), say.sendTitle)] : [])));
		}
		for (const [face, id] of itemOf) { watch.unobserve(face); const item = items.get(id)!; if (face.isConnected && (item.book ? item.book.cover : true) && pictures.get(id)?.at !== stamp(item)) watch.observe(face); }

		selection.hidden = !picked;
		if (picked) {
			const count = picked.size, chosen = itemsOf(list).filter((item) => picked!.has(item.id));
			selection.replaceChildren(el('span', { role: 'status' }, say.selected.replace('{n}', String(count))),
				el('button', { type: 'button', disabled: !count, click: askMovePicked }, icon('folder-input'), el('span', {}, say.move)),
				el('button', { type: 'button', disabled: !count, title: say.intoNew, click: intoNew }, icon('folder-plus'), el('span', {}, say.newFolder)),
				el('button', { type: 'button', disabled: !chosen.length || chosen.length < count, click: () => favorite(chosen, !chosen.every((item) => item.favorite)) }, icon('star'), el('span', {}, chosen.length && chosen.every((item) => item.favorite) ? say.unfavorite : say.favorite)),
				el('button', { type: 'button', class: 'main', click: () => pick(undefined) }, say.done));
		}
		if (focused && !document.activeElement?.closest('dialog')) view.querySelector<HTMLElement>(`[data-key="${CSS.escape(focused)}"]`)?.focus({ preventScroll: true });
	};

	// ---- The frame --------------------------------------------------------------------------------------------------
	let typing = 0;
	const search = el('input', { type: 'search', placeholder: say.search, 'aria-label': say.search, autocomplete: 'off', value: was?.words ?? '', input: () => { clearTimeout(typing); typing = window.setTimeout(look, 250); } });
	/** The tablet searches: the text of the notes stays there. */
	const look = async () => {
		const words = search.value.trim();
		const answer = words ? new Set(JSON.parse(decoder.decode((await ask(Ask.search, words)).bytes) || '[]') as string[]) : undefined;
		if (words === search.value.trim()) { if (!found !== !answer) kind = undefined; found = answer; draw(); }
	};
	const burger = el('button', { type: 'button', class: 'round burger', 'aria-label': say.menu, title: say.menu, 'aria-expanded': 'false', click: () => drawer(true) }, icon('menu'));
	const narrow = matchMedia('(max-width: 860px)');
	const drawer = (on: boolean) => {
		const was = view.classList.contains('drawn');
		view.classList.toggle('drawn', on); burger.setAttribute('aria-expanded', String(on)); body.inert = on; sidebar.inert = narrow.matches && !on;
		if (on) sidebar.querySelector<HTMLElement>('nav button')?.focus(); else if (was) burger.focus();
	};
	const label = statusLabel(tie, tablet || 'Folio'), strip = statusLabel(tie);
	strip.node.classList.add('strip');
	const sidebar = el('aside', { keydown: (event) => { if (event.key === 'Escape') drawer(false); } }, el('div', { class: 'brand' }, mark(), 'Folio'), side,
		el('div', { class: 'foot' }, el('div', { class: 'looks' }, languageButton('narrow', translate), themeButton('narrow')), label.node, el('button', { type: 'button', click: leave }, icon('unplug'), say.disconnect)));
	const sendButton = el('button', { type: 'button', class: 'main send', 'aria-label': say.sendTitle, title: say.sendTitle, click: send }, icon('upload'), el('span', {}, say.send));
	const scroller = el('div', { class: 'scroll' }, el('div', { class: 'page' }, crumbs, heading, chips, main));
	const body = el('div', { class: 'body' }, el('header', { class: 'top' }, burger, el('label', { class: 'search' }, icon('search'), search), languageButton('wide', translate), themeButton('wide'), sendButton), strip.node, scroller, selection);
	const veil = el('div', { class: 'veil', click: () => drawer(false) });
	const view = el('div', { class: 'library' }, sidebar, body, veil, slip);

	// ---- The empty part of the page ---------------------------------------------------------------------------------
	const onSomething = (event: Event) => !!(event.target as Element).closest('.item, .folder, button, input, .toast');
	scroller.addEventListener('contextmenu', (event) => { if (onSomething(event)) return; event.preventDefault(); placeMenu({ x: event.clientX, y: event.clientY }); });
	sidebar.addEventListener('contextmenu', (event) => {
		if (!list.edit || onSomething(event)) return;
		event.preventDefault(); menu(say.folders, { x: event.clientX, y: event.clientY }, [{ icon: 'folder-plus', text: say.newFolder, run: () => { drawer(false); newFolder(null); } }]);
	});
	/** A frame drawn with the mouse takes all it touches. */
	scroller.addEventListener('pointerdown', (event) => {
		if (!list.edit || event.pointerType !== 'mouse' || event.button || onSomething(event) || event.offsetX > scroller.clientWidth) return;
		const adding = event.shiftKey || event.ctrlKey || event.metaKey, before = adding ? picked : undefined;
		const top = scroller.getBoundingClientRect().top, from = { x: event.clientX, y: event.clientY - top + scroller.scrollTop };
		const frame = el('div', { class: 'frame' });
		let caught = new Set<string>(), at = { x: event.clientX, y: event.clientY }, drawing = 0;
		const update = () => {
			drawing = 0;
			const box = scroller.getBoundingClientRect(), edge = at.y > box.bottom - 40 ? at.y - box.bottom + 40 : at.y < box.top + 40 ? at.y - box.top - 40 : 0;
			const was = scroller.scrollTop; if (edge) scroller.scrollTop += Math.max(-24, Math.min(24, edge / 2));
			const y = Math.max(box.top, Math.min(box.bottom, at.y)) - box.top + scroller.scrollTop, x = Math.max(box.left, Math.min(box.left + scroller.clientWidth, at.x));
			const [left, right, high, low] = [Math.min(x, from.x), Math.max(x, from.x), Math.min(y, from.y) - scroller.scrollTop + box.top, Math.max(y, from.y) - scroller.scrollTop + box.top];
			frame.style.left = `${left - box.left}px`; frame.style.width = `${right - left}px`; frame.style.top = `${high - box.top + scroller.scrollTop}px`; frame.style.height = `${low - high}px`;
			caught = new Set();
			main.querySelectorAll<HTMLElement>('[data-id]').forEach((node) => {
				const it = node.getBoundingClientRect(), on = it.left < right && it.right > left && it.top < low && it.bottom > high;
				if (on) caught.add(node.dataset.id!);
				node.classList.toggle('caught', on);
			});
			if (scroller.scrollTop !== was) drawing = requestAnimationFrame(update);
		};
		const moved = (next: PointerEvent) => {
			at = { x: next.clientX, y: next.clientY };
			if (!frame.isConnected) { if (Math.hypot(at.x - event.clientX, at.y - event.clientY) < 5) return; scroller.append(frame); scroller.setPointerCapture(event.pointerId); }
			if (!drawing) drawing = requestAnimationFrame(update);
		};
		const done = (end: PointerEvent) => {
			scroller.removeEventListener('pointermove', moved); scroller.removeEventListener('pointerup', done); scroller.removeEventListener('pointercancel', done);
			if (drawing) { cancelAnimationFrame(drawing); update(); cancelAnimationFrame(drawing); }
			main.querySelectorAll('.caught').forEach((node) => node.classList.remove('caught'));
			const drew = frame.isConnected; frame.remove();
			if (end.type === 'pointercancel') return;
			// A click beside everything lets go of what was selected.
			if (drew && caught.size) pick(new Set([...(before ?? []), ...caught])); else if (!adding) pick(undefined);
		};
		scroller.addEventListener('pointermove', moved); scroller.addEventListener('pointerup', done); scroller.addEventListener('pointercancel', done);
		event.preventDefault(); (document.activeElement as HTMLElement | null)?.blur();
	});
	const resized = () => drawer(false);
	narrow.addEventListener('change', resized); drawer(false);
	const key = (event: KeyboardEvent) => {
		if (view.hidden || document.querySelector('dialog, .shade')) return;
		if (event.key === '/' && !(event.target as HTMLElement).closest('input')) { event.preventDefault(); search.focus(); }
		else if (event.key === 'Escape' && picked) pick(undefined);
		if (!list.edit || (event.target as HTMLElement).closest('input')) return;
		const command = (event.ctrlKey || event.metaKey) && !event.altKey && !event.shiftKey, letter = event.key.toLowerCase();
		if (command && letter === 'a' && shown.length) { event.preventDefault(); pick(new Set(shown)); }
		else if (command && letter === 'z' && undo) { event.preventDefault(); undo(); }
		else if (event.key === 'F2') {
			const id = (event.target as HTMLElement).closest<HTMLElement>('[data-id]')?.dataset.id, item = id ? items.get(id) : undefined, folder = list.folders.find((it) => it.id === id);
			if (item) rename(item); else if (folder) renameFolder(folder);
		}
	};
	document.addEventListener('keydown', key);
	const end = () => { watch.disconnect(); wanted.length = 0; clearTimeout(typing); document.removeEventListener('keydown', key); narrow.removeEventListener('change', resized); };
	return {
		view,
		tied() { label.update(); strip.update(); },
		/** The folder [id], or the one that is open: what is uploaded goes there. */
		folder: (id?: string) => (id ? list.folders.find((it) => it.id === id) : openFolder()),
		/** Ends this one, but not its pictures: the next one goes on with them. */
		leave(): Kept { end(); return { place, kind, found, words: search.value, picked, top: scroller.scrollTop, pictures }; },
		resume(from: Kept) { scroller.scrollTop = from.top; [...view.querySelectorAll<HTMLElement>('.language')].find((it) => it.offsetParent && !it.closest('[inert]'))?.focus(); if (search.value) void look(); },
		update(next: Library) {
			list = next;
			search.placeholder = next.books ? say.searchAll : say.search; search.setAttribute('aria-label', search.placeholder);
			if (place.in === 'folder' && !list.folders.some((it) => it.id === (place as { id: string }).id)) place = { in: 'library' };
			draw(); fill(); if (found) void look();
		},
		end() { end(); pictures.forEach((it) => URL.revokeObjectURL(it.url)); },
	};
}
