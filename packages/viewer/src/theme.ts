/** The theme of the page: the computer's, until the person picks one, which this browser keeps. Notes and their paper never follow it. */
export const themes = ['system', 'light', 'dark'] as const;
export type Theme = (typeof themes)[number];
export const themeOf = (kept: string | null): Theme => themes.find((it) => it === kept) ?? 'system';
export const isDark = (theme: Theme, system: boolean) => (theme === 'system' ? system : theme === 'dark');

const kept = () => { try { return localStorage.getItem('theme'); } catch { return null; } };
export let theme: Theme = 'system';
let system: MediaQueryList | undefined;
const show = () => { document.documentElement.dataset.theme = isDark(theme, !!system?.matches) ? 'dark' : 'light'; };
export function pickTheme(to: Theme) {
	theme = to; show();
	try { localStorage.setItem('theme', to); } catch { /* private window */ }
}
/** Before anything is drawn, so that no light page flashes. */
export function startTheme() {
	system = matchMedia('(prefers-color-scheme: dark)');
	theme = themeOf(kept()); show();
	system.addEventListener('change', show);
}
