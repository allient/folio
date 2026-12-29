// The browser's end of the connection: the same handshake and encryption as Handshake.kt and SecureChannel.kt in
// apps/mobile/link, over a WebSocket. Written with noble instead of the browser's own crypto because that one does not
// exist on http:// pages, and the page from the tablet is one.
import { gcm } from '@noble/ciphers/aes.js';
import { p256 } from '@noble/curves/nist.js';
import { hmac } from '@noble/hashes/hmac.js';
import { sha256 } from '@noble/hashes/sha2.js';
import { sentName } from './model';

const text = new TextEncoder();
const MAGIC = text.encode('FOLIOVIEW1');
const [HELLO, ACCEPTED, REFUSED, DATA, BLOB, ASK] = [1, 2, 3, 6, 20, 21];
const MAX_MESSAGE = 64 * 1024 + 17;
/** Keeps a wrong size from filling the memory. A note as PDF can be large. */
const MAX_BLOB = 1024 * 1024 * 1024;

export type Bytes = Uint8Array<ArrayBuffer>;
/** The numbers of ViewAsk and ViewReply in ViewServer.kt. */
export const Ask = { page: 1, open: 2, thumb: 3, pdf: 4, search: 5, book: 6, change: 7, cover: 8, file: 9, add: 10 } as const;
export const Reply = { note: 0, page: 1, none: 2, library: 3, thumb: 4, pdf: 5, found: 6, book: 7, file: 8, changed: 9 } as const;
export type Blob = { kind: number; index: number; revision: number; bytes: Bytes };
export class Refused extends Error {}

export const join = (...parts: Uint8Array[]): Bytes => {
	const all = new Uint8Array(parts.reduce((sum, part) => sum + part.length, 0));
	let at = 0;
	for (const part of parts) { all.set(part, at); at += part.length; }
	return all;
};
const same = (a: Uint8Array, b: Uint8Array) => a.length === b.length && a.every((byte, i) => byte === b[i]);
const view = (bytes: Uint8Array) => new DataView(bytes.buffer, bytes.byteOffset, bytes.length);

/** Both directions' keys and the six digits, from the shared point and the four messages of the greeting. */
export function derive(shared: Uint8Array, frames: Uint8Array[]) {
	const transcript = sha256(join(...frames.map((frame) => sha256(frame))));
	const root = hmac(sha256, transcript, shared);
	const key = (label: string) => hmac(sha256, root, text.encode(label));
	const digits = (view(key('code')).getBigUint64(0) >> 1n) % 1_000_000n;
	return { toTablet: key('to tablet'), toBrowser: key('to computer'), code: digits.toString().padStart(6, '0') };
}

/** A stream of bytes that can be waited for, whatever pieces they come in. */
export class Inbox {
	private parts: Uint8Array[] = [];
	private size = 0;
	private waiting?: { size: number; done: (bytes: Bytes) => void; failed: (error: Error) => void };
	private error?: Error;

	push(bytes: Uint8Array) { this.parts.push(bytes); this.size += bytes.length; this.serve(); }
	fail(error: Error) { this.error ??= error; this.serve(); }
	take(size: number): Promise<Bytes> { return new Promise((done, failed) => { this.waiting = { size, done, failed }; this.serve(); }); }

	private serve() {
		const next = this.waiting;
		if (!next) return;
		if (this.size >= next.size) {
			const all = this.parts.length === 1 ? this.parts[0] : join(...this.parts);
			this.waiting = undefined; this.size -= next.size;
			this.parts = this.size ? [all.subarray(next.size)] : [];
			next.done(all.slice(0, next.size) as Bytes);
		} else if (this.error) { this.waiting = undefined; next.failed(this.error); }
	}
}

/** Half of what a message may hold: a full one, with its encryption, passes 65535 bytes, and a Folio before 1.0.58 hangs up on such a frame. */
const PIECE = 32768;

export class Link {
	tablet = '';
	private inbox = new Inbox();
	private sent = 0;
	private received = 0;
	private keys!: ReturnType<typeof derive>;

	private constructor(private socket: WebSocket) {
		socket.binaryType = 'arraybuffer';
		socket.onmessage = (event) => (event.data instanceof ArrayBuffer ? this.inbox.push(new Uint8Array(event.data)) : socket.close());
		socket.onclose = () => this.inbox.fail(new Error('closed'));
	}

	/** Calls the tablet and shows [onCode] the digits; resolves once the person agreed there. */
	static async open(address: string, name: string, onCode: (code: string, tablet: string) => void, signal: AbortSignal): Promise<Link> {
		const socket = new WebSocket(`ws://${address}/link`);
		const link = new Link(socket);
		signal.addEventListener('abort', () => socket.close());
		if (signal.aborted) socket.close();
		await new Promise<void>((done, failed) => { socket.onopen = () => done(); socket.onerror = () => failed(new Error('unreachable')); });
		await link.greet(name, onCode);
		const answer = await link.receive();
		if (answer.type === REFUSED) { link.close(); throw new Refused(); }
		if (answer.type !== ACCEPTED) throw link.broken();
		return link;
	}

	private async greet(name: string, onCode: (code: string, tablet: string) => void) {
		const label = text.encode(name).slice(0, 60);
		const one = join(MAGIC, new Uint8Array([label.length]), label);
		this.frame(one);
		const two = await this.nextFrame();
		if (two.length < 33 || two[0] !== 255) throw this.broken();
		const secret = p256.utils.randomSecretKey();
		const three = join(p256.getPublicKey(secret, false).slice(1), crypto.getRandomValues(new Uint8Array(16)));
		this.frame(three);
		const four = await this.nextFrame();
		// The tablet promised this key before it saw ours; that is what makes six digits enough.
		if (four.length !== 80 || !same(sha256(four), two.slice(1, 33))) throw this.broken();
		// Refuses points that are not on the curve. Only the x coordinate is the secret, as in Java.
		const shared = p256.getSharedSecret(secret, join(new Uint8Array([4]), four.slice(0, 64)), true).slice(1);
		this.keys = derive(shared, [one, two, three, four]);
		this.tablet = new TextDecoder().decode(two.slice(33));
		this.send(HELLO);
		onCode(this.keys.code, this.tablet);
	}

	private broken() { this.close(); return new Error('broken'); }
	private frame(bytes: Uint8Array) { this.socket.send(join(new Uint8Array([bytes.length >> 8, bytes.length & 255]), bytes)); }
	private async nextFrame() {
		const size = view(await this.inbox.take(2)).getUint16(0);
		if (size > 1024) throw this.broken();
		return this.inbox.take(size);
	}

	private nonce(count: number) { const nonce = new Uint8Array(12); view(nonce).setBigUint64(4, BigInt(count)); return nonce; }
	private send(type: number, body: Uint8Array = new Uint8Array(0)) {
		const sealed = gcm(this.keys.toTablet, this.nonce(this.sent++)).encrypt(join(new Uint8Array([type]), body));
		const size = new Uint8Array(4); view(size).setUint32(0, sealed.length);
		if (this.socket.readyState === WebSocket.OPEN) this.socket.send(join(size, sealed));
	}
	private async receive() {
		const size = view(await this.inbox.take(4)).getUint32(0);
		if (size < 17 || size > MAX_MESSAGE) throw this.broken();
		const sealed = await this.inbox.take(size);
		let plain: Uint8Array;
		try { plain = gcm(this.keys.toBrowser, this.nonce(this.received++)).decrypt(sealed); } catch { throw this.broken(); }
		return { type: plain[0], body: plain.slice(1) as Bytes };
	}

	ask(kind: number, body: Uint8Array | string = '') { this.send(ASK, join(new Uint8Array([kind]), typeof body === 'string' ? text.encode(body) : body)); }

	/** Sends a book in pieces, no faster than the network takes them. */
	/** Without [about], as a book, which every Folio takes. */
	async sendFile(file: File, about: { as: string; folder?: string } | undefined, onProgress: (fraction: number) => void) {
		const size = new Uint8Array(8); view(size).setBigUint64(0, BigInt(file.size));
		const name = sentName(file.name);
		this.ask(about ? Ask.add : Ask.book, join(size, text.encode(about ? JSON.stringify({ ...about, name }) : name)));
		for (let at = 0; at < file.size; at += PIECE) {
			this.send(DATA, new Uint8Array(await file.slice(at, at + PIECE).arrayBuffer()));
			while (this.socket.bufferedAmount > 1_000_000) await new Promise((done) => setTimeout(done, 20));
			if (this.socket.readyState !== WebSocket.OPEN) throw new Error('closed');
			onProgress(Math.min(1, (at + PIECE) / file.size));
		}
	}

	/** The next thing the tablet has to say. [onPart] hears how much of it is here. */
	async next(onPart?: (kind: number, fraction: number) => void): Promise<Blob> {
		const head = await this.receive();
		if (head.type !== BLOB || head.body.length !== 15) throw this.broken();
		const fields = view(head.body);
		const size = Number(fields.getBigUint64(7));
		if (size > MAX_BLOB) throw this.broken();
		const parts: Uint8Array[] = [];
		for (let left = size; left > 0;) {
			const part = await this.receive();
			if (part.type !== DATA || !part.body.length || part.body.length > left) throw this.broken();
			parts.push(part.body); left -= part.body.length;
			onPart?.(head.body[0], 1 - left / size);
		}
		return { kind: head.body[0], index: fields.getUint16(1), revision: fields.getInt32(3), bytes: join(...parts) };
	}

	close() { this.socket.close(); }
}
