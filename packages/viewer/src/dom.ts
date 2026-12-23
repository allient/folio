type Props = Record<string, string | boolean | ((event: any) => void)>;

/** An element with attributes (or listeners, for functions) and children. Text is always text, never markup. */
export function el<K extends keyof HTMLElementTagNameMap>(tag: K, props: Props = {}, ...children: (Node | string)[]): HTMLElementTagNameMap[K] {
	const node = document.createElement(tag);
	for (const [name, value] of Object.entries(props)) {
		if (typeof value === 'function') node.addEventListener(name, value as (event: Event) => void);
		else if (typeof value === 'boolean') node.toggleAttribute(name, value);
		else node.setAttribute(name, value);
	}
	node.append(...children);
	return node;
}

export const picture = (bytes: Uint8Array<ArrayBuffer>, type = '') => URL.createObjectURL(new Blob([bytes], { type }));
