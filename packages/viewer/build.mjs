// Makes built/viewer/index.html: the whole web app in one file, which the website (/view/) and the Android app (assets) both use.
// The file is committed, so an Android build needs no Bun. `--check` fails when it is older than its sources.
import { createHash } from 'node:crypto';
import { mkdir, readFile, writeFile } from 'node:fs/promises';

const here = (path) => new URL(path, import.meta.url).pathname;
const result = await Bun.build({ entrypoints: [here('src/main.ts')], target: 'browser', format: 'iife', minify: true });
if (!result.success) { console.error(result.logs); process.exit(1); }
const script = (await result.outputs[0].text()).trim().replaceAll('</script', '<\\/script');
const font = (await readFile(here('src/geist.woff2'))).toString('base64');
const style = (await readFile(here('src/style.css'), 'utf8')).trim().replace('%FONT%', () => font);
const hash = (text) => `'sha256-${createHash('sha256').update(text).digest('base64')}'`;
// Only this script and this style run, and the page can talk to nothing but a WebSocket: no analytics, no other site.
const policy = `default-src 'none'; script-src ${hash(script)}; style-src ${hash(style)}; img-src blob: data:; font-src data:; connect-src 'self' ws:; worker-src 'self'; base-uri 'none'; form-action 'none'`;
const html = (await readFile(here('src/index.html'), 'utf8')).replace('%POLICY%', () => policy).replace('%STYLE%', () => style).replace('%SCRIPT%', () => script);
const target = here('built/viewer/index.html');
if (process.argv.includes('--check')) {
	if ((await readFile(target, 'utf8').catch(() => '')) !== html) { console.error('built/viewer/index.html is out of date: run `bun run make` in packages/viewer'); process.exit(1); }
} else {
	await mkdir(here('built/viewer'), { recursive: true });
	await writeFile(target, html);
	console.log(`built/viewer/index.html ${Math.round(html.length / 1024)} KB`);
}
