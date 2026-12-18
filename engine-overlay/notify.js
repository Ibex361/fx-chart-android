/* Android replacement for the web app's notify.js (same exports). The web version runs termux-notification, which does
   not exist here, and nodejs-mobile cannot start child processes. Instead each alert is posted to a small listener in
   the app's engine service (NotifyListener.kt) that shows a real Android notification on the "fx-alerts" channel.
   FX_NOTIFY_URL and FX_NOTIFY_TOKEN are set by the service before Node starts; the token keeps other apps out. */
export const CHANNEL = 'fx-alerts';

const defaultPost = async (body, { env = process.env, timeout = 5000 } = {}) => {
  const url = env.FX_NOTIFY_URL;
  if (!url) return; // not running inside the app: nothing to notify
  const r = await fetch(url, {
    method: 'POST',
    headers: { 'content-type': 'application/json', authorization: `Bearer ${env.FX_NOTIFY_TOKEN || ''}` },
    body: JSON.stringify(body),
    signal: AbortSignal.timeout(timeout),
  });
  await r.arrayBuffer(); // finish the exchange so the socket is reused
};

export function createNotifier({ post = defaultPost, timeout = 5000 } = {}) {
  return {
    /* done(ms): how long the phone took to accept the notification; title: the alert's name (default "Price alert") */
    send(text, done = () => {}, { title = 'Price alert' } = {}) {
      const t = Date.now();
      Promise.resolve()
        .then(() => post({ title, text }, { timeout }))
        .catch(() => {}) // a failed notification never breaks alert handling
        .then(() => done(Date.now() - t));
    },
  };
}
