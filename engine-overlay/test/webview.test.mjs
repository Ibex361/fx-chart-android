/* The web app runs unchanged inside an Android WebView, which lacks some things a browser has.
   This fails when a new web version starts using one of them, so it is handled before the pin moves. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';

const at = (p) => new URL(p, import.meta.url);
const page = readdirSync(at('../../web/public/')).filter((f) => /\.(js|html)$/.test(f) && f !== 'lw.js')
  .map((f) => [f, readFileSync(at(`../../web/public/${f}`), 'utf8')]);

const UNSUPPORTED = {
  'File System Access pickers': /show(Open|Save|Directory)(File)?Picker\s*\(/,
  'new windows': /window\.open\s*\(|target\s*[=:]\s*["']_blank/,
  'web notifications': /new Notification\s*\(|Notification\.requestPermission|serviceWorker/,
  'Web Share': /navigator\.share\b/,
  'full screen': /requestFullscreen/,
  'screen wake lock': /navigator\.wakeLock/,
  'printing': /window\.print\s*\(/,
  'camera, microphone or location': /getUserMedia|navigator\.geolocation/,
  'reading the clipboard': /clipboard\??\.read/,
};

for (const [what, pattern] of Object.entries(UNSUPPORTED)) {
  test(`the web page does not use ${what}, which the Android app does not handle yet`, () => {
    assert.deepEqual(page.filter(([, text]) => pattern.test(text)).map(([file]) => file), []);
  });
}

test('the panels Back closes are still where the Android app expects them', () => {
  const all = page.map(([, text]) => text).join('\n');
  for (const [id, api] of [['ap', 'Alerts'], ['wl', 'Watch'], ['ot', 'Tree']]) {
    assert.match(all, new RegExp(`\\.id = '${id}'`), `panel #${id}`);
    assert.match(all, new RegExp(`window\\.${api} = `), `window.${api}`);
  }
});

test('the injected script parses', () => {
  new Function(readFileSync(at('../../app/src/main/res/raw/zigzag_shim.js'), 'utf8'));
});

/* The stale-touch guard, run against stand-ins for the page objects it needs. */
function guarded(fingers) {
  class TouchEvent {
    constructor(type, all, changed) { this.type = type; this.all = all.map((identifier) => ({ identifier })); this.changedTouches = changed.map((identifier) => ({ identifier })); }
    get touches() { return this.all; }
  }
  const proto = () => function () {};
  const doc = { addEventListener() {}, querySelectorAll: () => [] };
  const window = { TouchEvent, WeakSet, addEventListener() {}, document: doc, HTMLAnchorElement: proto(), HTMLDialogElement: proto() };
  const ZigzagTouch = { dropped: 0, fingers: () => fingers.n, stale() { this.dropped++; } };
  window.ZigzagTouch = ZigzagTouch;
  new Function('window', 'document', 'ZigzagTouch', readFileSync(at('../../app/src/main/res/raw/zigzag_shim.js'), 'utf8'))(window, doc, ZigzagTouch);
  const ids = (type, all, changed = []) => [...new TouchEvent(type, all, changed).touches].map((t) => t.identifier);
  return { ids, ZigzagTouch };
}

test('a touch point Android no longer has is left out, so one finger stays one finger', () => {
  const fingers = { n: 1 }, { ids, ZigzagTouch } = guarded(fingers);
  assert.deepEqual(ids('touchstart', [1, 2], [2]), [2]);
  assert.deepEqual(ids('touchmove', [1, 2], [2]), [2]);
  assert.deepEqual(ids('touchend', [1], [2]), []);
  assert.equal(ZigzagTouch.dropped, 1);
});

test('real fingers are never dropped', () => {
  const fingers = { n: 2 }, { ids, ZigzagTouch } = guarded(fingers);
  assert.deepEqual(ids('touchstart', [1], [1]), [1]);
  assert.deepEqual(ids('touchstart', [1, 2], [2]), [1, 2]);
  fingers.n = 0; // handled late, after both lifted: a lone finger is still not doubted
  assert.deepEqual(ids('touchstart', [3], [3]), [3]);
  assert.equal(ZigzagTouch.dropped, 0);
});

test('a real pinch beside a stale point keeps both real fingers', () => {
  const fingers = { n: 1 }, { ids } = guarded(fingers);
  assert.deepEqual(ids('touchstart', [1, 2], [2]), [2]);
  fingers.n = 2;
  assert.deepEqual(ids('touchstart', [1, 2, 3], [3]), [2, 3]);
});
