/** What the tablet lists (Shared.list in BrowserShare.kt). An older Folio leaves out everything with a question mark; it can't be organised from here. */
export type Library = { all: boolean; live: string | null; edit?: boolean; add?: boolean; pick?: boolean; folders: Folder[]; notes: NoteItem[]; books?: Book[] };
export type FolderLook = { color: string; style: string };
export type Folder = { id: string; title: string; depth: number; notes: string[]; parent?: string | null; color?: string; style?: string };
type Filed = { id: string; title: string; opened?: number; made?: number; favorite?: boolean; folder?: string | null };
export type NoteItem = Filed & { pages: number; canvas: boolean; at: number; shape: number; /** Something else for each cover; without it the note shows its page. */ cover?: string; /** A canvas as wide as a page that only grows downward. */ endless?: boolean };
export type Book = Filed & { author: string; format: string; pages: number; progress: number; cover: boolean; size: number };

export type Kind = 'notebook' | 'canvas' | 'book';
export const kinds: Kind[] = ['notebook', 'canvas', 'book'];
/** A note or a book, as the shelves show it. */
export type Item = { id: string; kind: Kind; title: string; at: number; opened: number; made: number; favorite: boolean; folder: string | null; note?: NoteItem; book?: Book };
export type Sort = 'edited' | 'created' | 'name';
/** Where the person is: the library, one of its folders, or everything of one sort. */
export type Place = { in: 'library' | 'recent' | 'favorites' | Kind } | { in: 'folder'; id: string };

export const RECENT = 24;

// Bookcloth: BookCloth in DeskObjects.kt. A folder's things share its cloth, the others take one from their id, the same on every device.
const cloths: Record<string, string> = { sage: '#2f7a68', blue: '#2c4a7c', lavender: '#6b3f69', rose: '#b5443a', peach: '#b0602e', sand: '#c0831b' };
const own = [cloths.blue, cloths.rose, cloths.sage, cloths.sand, cloths.lavender];
export function clothOf(list: Library, item: Pick<Item, 'id' | 'folder'>): string {
	const folder = item.folder ? list.folders.find((it) => it.id === item.folder) : undefined;
	if (folder?.color !== undefined) return /^#[0-9a-f]{6}$/i.test(folder.color) ? folder.color : cloths[folder.color] ?? cloths.sage;
	let hash = 7;
	for (let at = 0; at < item.id.length; at++) hash = (hash * 31 + item.id.charCodeAt(at)) & 0x7fffffff;
	return own[hash % own.length];
}
/** What can be read on [cloth]: cream, or ink on a light one. */
export function inkOn(cloth: string): string {
	const [red, green, blue] = [1, 3, 5].map((at) => parseInt(cloth.slice(at, at + 2), 16) / 255).map((it) => (it <= 0.04045 ? it / 12.92 : ((it + 0.055) / 1.055) ** 2.4));
	return 0.2126 * red + 0.7152 * green + 0.0722 * blue > 0.4 ? '#1e2b28' : '#fff6e6';
}

export const itemsOf = (list: Library): Item[] => [
	...list.notes.map((note): Item => ({ id: note.id, kind: note.canvas ? 'canvas' : 'notebook', title: note.title, at: note.at, opened: note.opened ?? 0, made: note.made ?? note.at, favorite: !!note.favorite, folder: note.folder ?? null, note })),
	...(list.books ?? []).map((book): Item => ({ id: book.id, kind: 'book', title: book.title, at: Math.max(book.opened ?? 0, book.made ?? 0), opened: book.opened ?? 0, made: book.made ?? 0, favorite: !!book.favorite, folder: book.folder ?? null, book })),
];

/** What is in [place]. As on the tablet, a folder and the library show what lies directly in them; [found], what a search gave, looks everywhere. */
export function itemsIn(list: Library, place: Place, found?: Set<string>): Item[] {
	const items = itemsOf(list);
	if (found) return items.filter((item) => found.has(item.id));
	if (place.in === 'library') return list.edit ? items.filter((item) => !item.folder) : items;
	if (place.in === 'folder') {
		if (list.edit) return items.filter((item) => item.folder === place.id);
		const inside = new Set(list.folders.find((folder) => folder.id === place.id)?.notes);
		return items.filter((item) => inside.has(item.id));
	}
	if (place.in === 'recent') return items.filter((item) => item.opened > 0).sort((a, b) => b.opened - a.opened).slice(0, RECENT);
	if (place.in === 'favorites') return items.filter((item) => item.favorite);
	return items.filter((item) => item.kind === place.in);
}

export function sorted(items: Item[], sort: Sort, language: string): Item[] {
	const names = new Intl.Collator(language, { numeric: true, sensitivity: 'base' });
	return [...items].sort((a, b) => (sort === 'name' ? names.compare(a.title, b.title) : sort === 'created' ? b.made - a.made : b.at - a.at) || names.compare(a.title, b.title));
}

/** The folders directly in [id], or at the top for null. An older Folio tells no parents, only how deep each lies. */
export const foldersIn = (list: Library, id: string | null) => (list.edit ? list.folders.filter((folder) => (folder.parent ?? null) === id) : id === null ? list.folders.filter((folder) => !folder.depth) : []);

/** What a sidebar lists while the folders of [folded] are closed, and which of these hold others. Goes by depth: an older Folio tells no parents. */
export function branches(folders: Folder[], folded: Set<string>) {
	let closed = Infinity;
	return folders.flatMap((folder, at) => {
		if (folder.depth > closed) return [];
		const holds = (folders[at + 1]?.depth ?? 0) > folder.depth, shut = holds && folded.has(folder.id);
		closed = shut ? folder.depth : Infinity;
		return [{ folder, holds, shut }];
	});
}

/** The folders that [id] lies in, the nearest first. */
export function above(folders: Folder[], id: string): string[] {
	let at = folders.findIndex((folder) => folder.id === id);
	const all: string[] = [];
	for (let depth = folders[at]?.depth ?? 0; at >= 0 && depth > 0; at--) if (folders[at].depth < depth) { depth = folders[at].depth; all.push(folders[at].id); }
	return all;
}

/** [ids] and every folder inside them: none of these can take them in. */
export function within(list: Library, ids: Set<string>): Set<string> {
	const all = new Set(ids);
	// Listed with each folder after the one it is in.
	for (const folder of list.folders) if (folder.parent && all.has(folder.parent)) all.add(folder.id);
	return all;
}

export const counted = (list: Library, folder: string) => (list.edit ? itemsOf(list).filter((item) => item.folder === folder).length + foldersIn(list, folder).length : list.folders.find((it) => it.id === folder)?.notes.length ?? 0);
export const fileName = (title: string, kind: string) => `${title.replace(/[\\/:*?"<>|\u0000-\u001f]/g, ' ').replace(/\s+/g, ' ').trim().slice(0, 120) || 'Folio'}.${kind}`;

/** What a file becomes on the tablet. */
export type AddAs = 'book' | 'notebook' | 'folio';
export const takes: Record<AddAs, string[]> = { book: ['pdf', 'epub'], notebook: ['pdf', 'epub', 'docx', 'doc', 'pptx', 'ppt'], folio: ['folio', 'knotes'] };
/** [chosen], when the file can be that; else the one thing it can be, or nothing. */
export const addAs = (name: string, chosen: AddAs): AddAs | undefined => {
	const kind = name.includes('.') ? name.slice(name.lastIndexOf('.') + 1).toLowerCase() : '';
	return takes[chosen].includes(kind) ? chosen : (['book', 'notebook', 'folio'] as const).find((it) => takes[it].includes(kind));
};

/** The pages ticked after a press on [at]: turned over, or, from [last] with Shift held, all in between made like it. */
export function tick(ticked: ReadonlySet<number>, at: number, last?: number): Set<number> {
	const next = new Set(ticked), on = !ticked.has(at);
	for (let page = Math.min(at, last ?? at); page <= Math.max(at, last ?? at); page++) if (on) next.add(page); else next.delete(page);
	return next;
}

const pieces = (name: string) => { const dot = name.lastIndexOf('.'); return dot > 0 && name.length - dot <= 12 ? [name.slice(0, dot), name.slice(dot)] : [name, '']; };
/** The name a file is sent with: at most [limit] letters, cut before its kind. The tablet makes the title of it, so the start has to stay. */
export function sentName(name: string, limit = 120): string {
	const [stem, kind] = pieces(name);
	if (name.length <= limit) return name;
	const cut = stem.slice(0, limit - kind.length);
	return cut.replace(/[\ud800-\udbff]$/, '').trimEnd() + kind;
}
/** A name to show in one line: the first part may be cut, the second, its end and its kind, always shows. */
export function nameParts(name: string): [string, string] {
	const [stem, kind] = pieces(name), letters = [...stem], end = letters.length > 16 ? 6 : 0;
	return [letters.slice(0, letters.length - end).join(''), (end ? letters.slice(-end).join('') : '') + kind];
}

/** How far a file is: [part] of it was sent; it is done only once the tablet says that it has it. */
export type Step = { size: number; part: number; state: 'waiting' | 'sending' | 'adding' | 'done' | 'failed' };
/** All files as one: 100 only when each one that could be added is on the tablet. */
export function overall(files: Step[]) {
	const good = files.filter((file) => file.state !== 'failed'), done = good.filter((file) => file.state === 'done').length;
	const weigh = (size: number) => Math.max(1, size), whole = good.reduce((sum, file) => sum + weigh(file.size), 0);
	const sent = good.reduce((sum, file) => sum + weigh(file.size) * (file.state === 'done' ? 1 : Math.min(1, file.part)), 0);
	const failed = files.length - good.length, busy = done < good.length;
	return { done, failed, busy, at: Math.min(files.length, done + failed + 1), percent: !busy ? (done ? 100 : 0) : Math.min(99, Math.floor((sent / whole) * 100)) };
}

/** From [last] to [at] in the order shown, both included; only [at] when [last] is not there. */
export function between(order: string[], at: string, last?: string): string[] {
	const to = order.indexOf(at), from = last === undefined ? -1 : order.indexOf(last);
	return from < 0 ? [at] : order.slice(Math.min(from, to), Math.max(from, to) + 1);
}
