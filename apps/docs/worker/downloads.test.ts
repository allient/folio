import { expect, test } from 'bun:test';
import { download } from './downloads';

const page = 'https://github.com/allient/folio/releases';
const feed = ['1.0.62', '1.0.61', '1.0.60'].map((v) => `<link rel="alternate" type="text/html" href="${page}/tag/v${v}"/>`).join('\n');
const github = (files: string[]) => async (url: string) =>
	url.startsWith(`${page}.atom`) ? new Response(url.endsWith('.atom') ? feed : url.endsWith('?after=v1.0.60') ? `<link href="${page}/tag/v1.0.50"/>` : '') : new Response(null, { status: files.some((f) => url.endsWith(`/${f}`)) ? 302 : 404 });

test('the newest release that has the installer', async () => {
	const get = github(['Folio-Desktop-1.0.61-mac-intel.dmg', 'Folio-Desktop-1.0.60-mac-intel.dmg', 'Folio-Desktop-1.0.60-windows.exe']);
	expect(await download('/download/mac-intel', get)).toBe(`${page}/download/v1.0.61/Folio-Desktop-1.0.61-mac-intel.dmg`);
	expect(await download('/download/windows/', get)).toBe(`${page}/download/v1.0.60/Folio-Desktop-1.0.60-windows.exe`);
});

test('an installer older than the first page of the feed', async () => {
	expect(await download('/download/windows', github(['Folio-Desktop-1.0.50-windows.exe']))).toBe(`${page}/download/v1.0.50/Folio-Desktop-1.0.50-windows.exe`);
});

test('the list of releases when there is none or GitHub does not answer', async () => {
	expect(await download('/download/mac-apple-silicon', github([]))).toBe(page);
	expect(await download('/download/windows', async () => new Response('', { status: 500 }))).toBe(page);
	expect(await download('/download/windows', async () => { throw new Error('offline'); })).toBe(page);
});

test('nothing else is a download', async () => {
	for (const path of ['/download/', '/download/linux', '/download/constructor', '/desktop/', '/download/windows/x']) expect(await download(path, github([]))).toBeNull();
});
