// Keeps the page of the last visit, so that it opens without internet too. With internet the newest one always wins.
const KEPT = 'folio-view';
self.addEventListener('install', (event) => { self.skipWaiting(); event.waitUntil(caches.open(KEPT).then((cache) => cache.add('./'))); });
self.addEventListener('activate', (event) => event.waitUntil(self.clients.claim()));
self.addEventListener('fetch', (event) => {
	if (event.request.mode !== 'navigate') return;
	event.respondWith(fetch(event.request).then((answer) => {
		if (answer.ok) { const copy = answer.clone(); event.waitUntil(caches.open(KEPT).then((cache) => cache.put('./', copy))); }
		return answer;
	}).catch(async () => (await caches.match('./')) ?? Response.error()));
});
