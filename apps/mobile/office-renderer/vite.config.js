import { defineConfig } from 'vite';
import { fileURLToPath } from 'node:url';

// Static, offline bundle loaded by the Android app from assets/office/ (WebViewAssetLoader).
export default defineConfig({
  base: './',
  build: {
    outDir: fileURLToPath(new URL('../androidApp/src/main/assets/office', import.meta.url)),
    emptyOutDir: true,
    assetsInlineLimit: 0,
    modulePreload: { polyfill: false },
    target: 'chrome100',
    reportCompressedSize: false,
    chunkSizeWarningLimit: 4096,
  },
});
