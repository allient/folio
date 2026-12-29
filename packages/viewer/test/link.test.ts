import { expect, test } from 'bun:test';
import { derive, Inbox } from '../src/link';
import { all, languageFor, languageNames } from '../src/strings';

// The same numbers are in ViewServerTest.kt, so that the two sides can't drift apart.
test('makes the keys the tablet makes', () => {
	const frames = [1, 2, 3, 4].map((n) => new Uint8Array(n * 10).fill(n));
	const { code, toTablet } = derive(Uint8Array.from({ length: 32 }, (_, i) => i), frames);
	expect(`${code} ${Buffer.from(toTablet).toString('hex')}`).toBe('460247 6d30bd737d9f82391c893f031ff7700d28ec4a0a3fc65b4c9c36e7db420e2b06');
});

test('gives bytes in the pieces that are asked for', async () => {
	const inbox = new Inbox();
	inbox.push(new Uint8Array([1, 2, 3]));
	expect([...(await inbox.take(2))]).toEqual([1, 2]);
	const later = inbox.take(3);
	inbox.push(new Uint8Array([4])); inbox.push(new Uint8Array([5, 6]));
	expect([...(await later)]).toEqual([3, 4, 5]);
	inbox.fail(new Error('closed'));
	expect([...(await inbox.take(1))]).toEqual([6]);
	expect(inbox.take(1)).rejects.toThrow('closed');
});

test('speaks the language that was picked, else one of the browser', () => {
	expect(Object.keys(languageNames).sort()).toEqual(Object.keys(all).sort());
	expect(languageFor(null, ['it-IT', 'fr-CA', 'es'])).toBe('fr');
	expect(languageFor('de', ['fr'])).toBe('de');
	expect([languageFor('xx', ['zh-TW']), languageFor(null, ['it']), languageFor('constructor', [])]).toEqual(['zh', 'en', 'en']);
});
test('says everything in every language', () => {
	for (const [language, strings] of Object.entries(all)) {
		expect([language, Object.keys(strings).sort()]).toEqual([language, Object.keys(all.en).sort()]);
		for (const [key, value] of Object.entries(strings)) expect([language, key, value.match(/\{\w+\}/g)?.sort()]).toEqual([language, key, all.en[key as keyof typeof all.en].match(/\{\w+\}/g)?.sort()]);
	}
});
