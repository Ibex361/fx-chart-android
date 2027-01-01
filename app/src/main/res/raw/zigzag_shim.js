/* Injected by the Android app after each page load. It gives the unchanged web page what Chrome does by itself and
   an app's WebView does not: saving downloaded files, and Back closing what is open. */
(() => {
  if (window.__zigzagBack) return;
  const MAX_BYTES = 10e6;

  /* ---------- downloads: <a download href="blob:..."> ---------- */
  function send(href, name) {
    const fail = (why) => ZigzagFiles.failed(name || 'file', why);
    // fetch starts now, so the page revoking the address a moment later does not matter
    fetch(href).then((r) => r.blob()).then((blob) => {
      if (blob.size > MAX_BYTES) return fail('the file is too large');
      const reader = new FileReader();
      reader.onload = () => ZigzagFiles.save(name || 'download', blob.type, String(reader.result).split(',')[1] || '');
      reader.onerror = () => fail('the file could not be read');
      reader.readAsDataURL(blob);
    }).catch(() => fail('the file could not be read'));
  }
  const isFile = (a) => a.hasAttribute('download') && /^(blob|data):/.test(a.href);

  /* ---------- stale touch points ----------
     The WebView can keep listing a finger in event.touches after it has left the screen. The chart library then takes
     the next one-finger swipe for a pinch against that motionless point. Android knows how many fingers there really
     are (ZigzagTouch, see TouchTruth.kt), so when the page claims more, the extra old ones are left out. */
  function guardTouches(win) {
    const proto = win.TouchEvent?.prototype;
    const real = proto && Object.getOwnPropertyDescriptor(proto, 'touches');
    if (!real?.get || !window.ZigzagTouch) return;
    const stale = new Set(), checked = new win.WeakSet();
    Object.defineProperty(proto, 'touches', {
      configurable: true,
      enumerable: true,
      get() {
        const all = real.get.call(this);
        if (this.type === 'touchstart' && !checked.has(this)) {
          checked.add(this);
          const added = [...this.changedTouches].map((t) => t.identifier);
          added.forEach((id) => stale.delete(id)); // an id given to a new finger is live again
          const older = [...all].map((t) => t.identifier).filter((id) => !added.includes(id) && !stale.has(id));
          if (older.length && added.length + older.length > 1) { // a lone finger is never doubted
            const extra = added.length + older.length - Math.max(ZigzagTouch.fingers(), added.length);
            if (extra > 0) { older.slice(0, extra).forEach((id) => stale.add(id)); try { ZigzagTouch.stale(); } catch {} }
          }
        }
        return stale.size ? [...all].filter((t) => !stale.has(t.identifier)) : all;
      },
    });
    // Leaving it out is not enough: the chart library is still "dragging" with that finger, and only a touchend frees it.
    // So send the one that never came, before the page sees the new finger. It lists the new finger as still down,
    // so nothing reads it as the end of a tap.
    const ended = new win.WeakSet();
    win.addEventListener('touchstart', (e) => {
      const here = e.touches; // reading it runs the check above
      for (const t of real.get.call(e)) {
        if (!stale.has(t.identifier) || ended.has(t)) continue;
        ended.add(t);
        const target = t.target?.isConnected ? t.target : win.document.documentElement;
        try { target.dispatchEvent(new win.TouchEvent('touchend', { bubbles: true, cancelable: true, touches: [...here], changedTouches: [t] })); } catch {}
      }
    }, { capture: true, passive: true });
  }

  /* ---------- every frame (multi-chart layouts are iframes) ---------- */
  function patch(win) {
    try {
      if (win.__zigzagDialogs) return;
      const dialogs = (win.__zigzagDialogs = []); // modal dialogs in the order they were opened
      guardTouches(win);
      const anchor = win.HTMLAnchorElement.prototype, click = anchor.click;
      anchor.click = function () { if (isFile(this)) return send(this.href, this.download); return click.call(this); };
      win.document.addEventListener('click', (e) => {
        const a = e.target.closest?.('a[download]');
        if (a && isFile(a)) { e.preventDefault(); send(a.href, a.download); }
      }, true);
      const dialog = win.HTMLDialogElement.prototype, showModal = dialog.showModal;
      dialog.showModal = function () {
        const r = showModal.call(this);
        const i = dialogs.indexOf(this); if (i >= 0) dialogs.splice(i, 1);
        dialogs.push(this);
        return r;
      };
    } catch {}
  }
  patch(window);
  document.querySelectorAll('iframe').forEach((f) => patch(f.contentWindow));
  document.addEventListener('load', (e) => { if (e.target?.tagName === 'IFRAME') patch(e.target.contentWindow); }, true);

  /* ---------- Back: close the thing on top; false when there is nothing to close ---------- */
  const windows = () => [window, ...[...document.querySelectorAll('iframe')].map((f) => f.contentWindow)];

  function escape(win) { // true when the page really changed something in answer to Escape
    const doc = win.document, seen = new win.MutationObserver(() => {});
    seen.observe(doc.documentElement, { subtree: true, childList: true, attributes: true, attributeOldValue: true });
    (doc.activeElement || doc.body).dispatchEvent(new win.KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', bubbles: true, cancelable: true }));
    const records = seen.takeRecords();
    seen.disconnect();
    // some handlers rewrite an attribute with the value it already had (hiding what is hidden): that closed nothing
    const before = new Map();
    for (const r of records) {
      if (r.type === 'childList') return true;
      if (!before.has(r.target)) before.set(r.target, new Map());
      if (!before.get(r.target).has(r.attributeName)) before.get(r.target).set(r.attributeName, r.oldValue);
    }
    return [...before].some(([node, attrs]) => [...attrs].some(([name, old]) => node.getAttribute(name) !== old));
  }

  function topDialog(win) {
    const open = (d) => d.isConnected && d.open && d.matches(':modal');
    return [...(win.__zigzagDialogs || [])].reverse().find(open) || [...win.document.querySelectorAll('dialog[open]')].filter(open).pop();
  }

  window.__zigzagBack = () => {
    for (const win of windows()) { // 1. a drop-down list, which may sit inside a dialog
      if (win.document.querySelector(':popover-open') && escape(win)) return true;
    }
    for (const win of windows()) { // 2. the dialog on top, as Back does in Chrome (cancel, then close)
      const d = topDialog(win);
      if (!d) continue;
      if (d.requestClose) d.requestClose();
      else if (d.dispatchEvent(new win.Event('cancel', { cancelable: true }))) d.close();
      return true;
    }
    for (const win of windows()) if (escape(win)) return true; // 3. menus, a half-drawn tool, a selection
    for (const win of windows()) { // 4. side panels
      for (const [id, api] of [['ap', 'Alerts'], ['wl', 'Watch'], ['ot', 'Tree']]) {
        if (win.document.getElementById(id)?.classList.contains('open') && win[api]) { win[api].close(); return true; }
      }
    }
    return false;
  };
})();
