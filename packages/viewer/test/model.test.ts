import { expect, test } from 'bun:test';
import { addAs, above, branches, counted, fileName, foldersIn, itemsIn, sorted, tick, within, type Library } from "../src/model";

const list: Library = {
	all: true, live: null, edit: true,
	folders: [{ id: 'a', title: 'Work', depth: 0, notes: ['n2', 'n3'], parent: null }, { id: 'b', title: 'Clients', depth: 1, notes: ['n3'], parent: 'a' }, { id: 'c', title: 'Study', depth: 0, notes: [], parent: null }],
	notes: [
		{ id: 'n1', title: 'Note 10', pages: 1, canvas: false, at: 3, shape: 1.6, opened: 1, made: 9, favorite: true, folder: null },
		{ id: 'n2', title: 'note 9', pages: 1, canvas: true, at: 5, shape: 1.6, opened: 8, made: 2, folder: 'a' },
		{ id: 'n3', title: 'Älg', pages: 1, canvas: false, at: 4, shape: 0.6, opened: 0, made: 3, folder: 'b' }],
	books: [{ id: 'b1', title: 'Dune', author: 'Herbert', format: 'epub', pages: 0, progress: 0.4, cover: true, size: 1, opened: 7, made: 1, favorite: true, folder: 'a' }],
};
const old: Library = { all: true, live: null, folders: list.folders.map(({ id, title, depth, notes }) => ({ id, title, depth, notes })), notes: list.notes.map(({ id, title, pages, canvas, at, shape }) => ({ id, title, pages, canvas, at, shape })) };
const ids = (items: { id: string }[]) => items.map((item) => item.id).join(' ');

test('shows what lies in a place', () => {
	expect(ids(itemsIn(list, { in: 'library' }))).toBe('n1');
	expect(ids(itemsIn(list, { in: 'folder', id: 'a' }))).toBe('n2 b1');
	expect(ids(itemsIn(list, { in: 'recent' }))).toBe('n2 b1 n1');
	expect(ids(itemsIn(list, { in: 'favorites' }))).toBe('n1 b1');
	expect(['notebook', 'canvas', 'book'].map((kind) => ids(itemsIn(list, { in: kind as 'book' })))).toEqual(['n1 n3', 'n2', 'b1']);
	expect(ids(itemsIn(list, { in: 'folder', id: 'c' }, new Set(['n3', 'b1'])))).toBe('n3 b1');
});
test('shows the notes of an older Folio as it lists them', () => {
	expect(ids(itemsIn(old, { in: 'library' }))).toBe('n1 n2 n3');
	expect(ids(itemsIn(old, { in: 'folder', id: 'a' }))).toBe('n2 n3');
	expect([ids(foldersIn(old, null)), counted(old, 'a'), counted(list, 'a')]).toEqual(['a c', 2, 3]);
});
test('sorts as a person would', () => {
	expect(ids(sorted(itemsIn(old, { in: 'library' }), 'name', 'en'))).toBe('n3 n2 n1');
	expect(ids(sorted(list.notes.map((n) => itemsIn(list, { in: 'library' }, new Set([n.id]))[0]), 'created', 'en'))).toBe('n1 n3 n2');
	expect(ids(sorted(itemsIn(old, { in: 'library' }), 'edited', 'en'))).toBe('n2 n3 n1');
});
test('knows the folders inside a folder', () => { expect([...within(list, new Set(['a']))]).toEqual(['a', 'b']); expect(ids(foldersIn(list, 'a'))).toBe('b'); });
test('makes names a disk accepts', () => { expect(fileName('a/b: "c"\n', 'pdf')).toBe('a b c.pdf'); expect(fileName('  ', 'folio')).toBe('Folio.folio'); });
test('closes a branch of the folders with all that is in it', () => {
	const folders = [['a', 0], ['b', 1], ['c', 2], ['d', 1], ['e', 0]].map(([id, depth]) => ({ id: String(id), title: String(id), depth: Number(depth), notes: [] }));
	const shown = (...folded: string[]) => branches(folders, new Set(folded)).map(({ folder, holds, shut }) => folder.id + (shut ? '+' : holds ? '-' : '')).join(' ');
	expect([shown(), shown('b'), shown('a'), shown('a', 'b'), shown('e')]).toEqual(['a- b- c d e', 'a- b+ d e', 'a+ e', 'a+ e', 'a- b- c d e']);
	expect([above(folders, 'c'), above(folders, 'd'), above(folders, 'e'), above(folders, 'gone')]).toEqual([['b', 'a'], ['a'], [], []]);
});

test('a file becomes what was chosen, or the one thing it can be', () => {
	expect(addAs('a.pdf', 'book')).toBe('book');
	expect(addAs('a.PDF', 'notebook')).toBe('notebook');
	expect(addAs('slides.v2.pptx', 'book')).toBe('notebook');
	expect(addAs('note.folio', 'book')).toBe('folio');
	expect(addAs('a.epub', 'folio')).toBe('book');
	for (const name of ['a.png', 'pdf', 'a.pdf.exe', '']) expect(addAs(name, 'notebook')).toBeUndefined();
});

test('pages are ticked one by one, or in a row with Shift', () => {
	const pages = (ticked: Set<number>) => [...ticked].sort((a, b) => a - b).join(' ');
	expect(pages(tick(new Set(), 3))).toBe('3');
	expect(pages(tick(new Set([3]), 3))).toBe('');
	expect(pages(tick(new Set([1]), 4, 1))).toBe('1 2 3 4');
	expect(pages(tick(new Set([1, 2, 3, 4]), 2, 4))).toBe('1');
});
