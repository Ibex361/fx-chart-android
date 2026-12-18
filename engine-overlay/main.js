/* Entry point of the engine on Android. The service has already put the settings in process.env (the app's settings
   screen replaces .env) and set TMPDIR, HOME and DATA_DIR. This only checks them, then loads the web app's own server. */
import { mkdirSync } from 'node:fs';

const need = (k) => { if (!process.env[k]) throw new Error(`${k} is not set: the engine must be started by the app`); };
need('DATA_DIR');
need('PORT');
mkdirSync(process.env.DATA_DIR, { recursive: true });

console.log(`engine: node ${process.version}, mobile ${process.versions.mobile || '?'}, port ${process.env.PORT}`);
await import('./server.js');
