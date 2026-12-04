import type { WebsitePreviewBundle } from "../../services/workflowService";

export const STORAGE_LIMIT = 32_768;
export const STORAGE_MESSAGE = "solaraith.website-preview.storage";

function encoded(value: string) {
  return btoa(Array.from(new TextEncoder().encode(value), byte => String.fromCharCode(byte)).join(""));
}

export function makeWebsitePreviewDocument(bundle: WebsitePreviewBundle, initialStorage: string, parentOrigin: string) {
  const base64 = /^[A-Za-z0-9+/]+={0,2}$/;
  if (bundle.script.length > 1_333_336 || bundle.stylesheet.length > 341_336 ||
      !base64.test(bundle.script) || !base64.test(bundle.stylesheet)) {
    throw new Error("The compiled website preview is invalid.");
  }
  const bootstrap = `
    // Keep native form submission blocked and deliver local React submit handlers.
    function submitLocally(event, form, submitter) {
      event.preventDefault();
      if (form.noValidate || submitter?.formNoValidate || form.reportValidity()) {
        form.dispatchEvent(new SubmitEvent('submit', { bubbles: true, cancelable: true, submitter }));
      }
    }
    document.addEventListener('click', event => {
      if (event.defaultPrevented || !(event.target instanceof Element)) return;
      const control = event.target.closest('button, input');
      if (control?.type === 'submit' && !control.disabled && control.form) {
        submitLocally(event, control.form, control);
      }
    });
    document.addEventListener('keydown', event => {
      if (event.defaultPrevented || event.key !== 'Enter' || event.isComposing ||
          event.ctrlKey || event.altKey || event.metaKey || event.shiftKey) return;
      const control = event.target;
      if (!(control instanceof HTMLInputElement) ||
          !['text', 'search', 'email', 'tel', 'url', 'password', 'number'].includes(control.type) ||
          !control.form) return;
      const submitter = Array.from(control.form.elements)
        .find(element => element.type === 'submit' && !element.disabled);
      if (submitter) submitLocally(event, control.form, submitter);
    });
    let entries = [];
    try {
      entries = JSON.parse(new TextDecoder().decode(Uint8Array.from(
        atob('${encoded(initialStorage)}'), byte => byte.charCodeAt(0))));
    } catch {}
    const values = new Map(Array.isArray(entries) ? entries : []);
    const send = parent.postMessage.bind(parent);
    function update(next) {
      const snapshot = JSON.stringify([...next]);
      if (snapshot.length > ${STORAGE_LIMIT}) throw new DOMException('Preview storage limit reached', 'QuotaExceededError');
      values.clear();
      for (const [key, value] of next) values.set(key, value);
      send({ type: '${STORAGE_MESSAGE}', snapshot }, ${JSON.stringify(parentOrigin)});
    }
    Object.defineProperty(window, 'localStorage', { value: Object.freeze({
      get length() { return values.size; },
      key(index) { return [...values.keys()][Number(index)] ?? null; },
      getItem(key) { return values.get(String(key)) ?? null; },
      setItem(key, value) { update(new Map(values).set(String(key), String(value))); },
      removeItem(key) { const next = new Map(values); next.delete(String(key)); update(next); },
      clear() { update(new Map()); }
    }) });
  `;
  return `<!doctype html><html lang="en"><head><meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src data:; style-src data: 'unsafe-inline'; img-src data:; connect-src 'none'; form-action 'none'; base-uri 'none'">
    <meta name="referrer" content="no-referrer">
    <title>Generated website</title><link rel="stylesheet" href="data:text/css;base64,${bundle.stylesheet}">
    <script src="data:text/javascript;base64,${encoded(bootstrap)}"></script>
    </head><body style="margin:0"><div id="root"></div>
    <script type="module" src="data:text/javascript;base64,${bundle.script}"></script></body></html>`;
}
