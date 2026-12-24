import { el } from './dom';
import { language, say } from './strings';

/** Whether the tablet is there, and when it last told something. */
export type Tie = { on: boolean; at: Date | undefined };

/** The time, and the day too unless it is that of [now]. */
export const syncedText = (at: Date, now = new Date()) => say.synced.replace('{time}', () => new Intl.DateTimeFormat(language, at.toDateString() === now.toDateString() ? { timeStyle: 'short' } : { dateStyle: 'medium', timeStyle: 'short' }).format(at));

/** A green or a red dot with its word, for those who don't tell the two apart, and when the notes were last the same as there. */
export function statusLabel(tie: Tie, ...more: string[]) {
	const word = el('strong', {}), time = el('small', {});
	const node = el('div', { class: 'tie' }, el('i', { 'aria-hidden': 'true' }), el('span', {}, word, ...more.map((text) => el('small', {}, text)), time));
	const update = () => {
		node.classList.toggle('off', !tie.on);
		word.textContent = tie.on ? say.connected : say.disconnected;
		time.textContent = tie.at ? syncedText(tie.at) : ''; node.title = time.textContent;
	};
	update();
	return { node, update };
}
