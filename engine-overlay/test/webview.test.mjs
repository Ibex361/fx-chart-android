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
