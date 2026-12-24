// After `astro build`: the web app that shows notes from a tablet (packages/viewer) at /view/, with the worker that keeps it for use without internet.
import { copyFile, mkdir } from 'node:fs/promises';

const here = (path) => new URL(path, import.meta.url).pathname;
await mkdir(here('../dist/view'), { recursive: true });
await copyFile(here('../../../packages/viewer/built/viewer/index.html'), here('../dist/view/index.html'));
await copyFile(here('../../../packages/viewer/src/sw.js'), here('../dist/view/sw.js'));
