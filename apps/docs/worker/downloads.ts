// "/download/mac-apple-silicon", "/download/mac-intel" and "/download/windows": the newest release that has that installer.
// Many releases are of the Android app alone, so GitHub's own "latest" link would often lead to nothing.
// It reads the public feed and asks for the file itself: GitHub's API allows too few questions from Cloudflare's shared addresses.
export const RELEASES = 'https://github.com/allient/folio/releases';
/** The same names as `Update.installerEnd` in the desktop app and `release.yml`. */
const ENDS: Record<string, string> = { 'mac-apple-silicon': 'mac-apple-silicon.dmg', 'mac-intel': 'mac-intel.dmg', windows: 'windows.exe' };

/** The versions in GitHub's release feed, the newest first. */
export const versions = (feed: string) => [...new Set([...feed.matchAll(/\/releases\/tag\/v(\d+\.\d+\.\d+)"/g)].map((m) => m[1]))];

/** Where to send someone who asks for [pathname]; null when it is no download of ours. */
export async function download(pathname: string, get: (url: string, init?: RequestInit) => Promise<Response>): Promise<string | null> {
	const kind = pathname.match(/^\/download\/([a-z-]+)\/?$/)?.[1];
	if (!kind || !Object.hasOwn(ENDS, kind)) return null;
	try {
		// Ten releases at a time, then those after the last one. Four pages stay under the 50 requests a Worker may make for one visit.
		for (let page = 1, after = ''; page <= 4; page++) {
			const feed = await get(`${RELEASES}.atom${after}`);
			if (!feed.ok) return RELEASES;
			const found = versions(await feed.text());
			const files = found.map((version) => `${RELEASES}/download/v${version}/Folio-Desktop-${version}-${ENDS[kind]}`);
			if (!files.length) return RELEASES;
			// GitHub answers a file that is there with a redirect to its storage, and 404 otherwise.
			const there = await Promise.all(files.map(async (file) => {
				const { status } = await get(file, { method: 'HEAD', redirect: 'manual' });
				return status === 200 || (status >= 300 && status < 400);
			}));
			const newest = files[there.indexOf(true)];
			if (newest) return newest;
			after = `?after=v${found[found.length - 1]}`;
		}
	} catch {
		// GitHub can't be reached: its page of releases is still the right place to look.
	}
	return RELEASES;
}
