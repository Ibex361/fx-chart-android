# Zigzag for Android

The `fx-chart-local` chart as a standalone Android app. It runs the web app's own Node engine on the phone and shows the
chart in a WebView. No Termux, no Chrome, and no cloud service of ours.

- **Engine:** `server.js` from `fx-chart-local` runs inside the app on [nodejs-mobile](https://github.com/digidem/nodejs-mobile)
  as a foreground service (its own `:engine` process). The page is served at `http://127.0.0.1:3017`.
- **Alerts:** shown as real Android notifications on the `fx-alerts` channel.
- **Settings:** broker keys and options are entered in the app and stored encrypted (Android Keystore). There is no `.env`.
- **Data:** drawings, alerts and watchlists are in the app's private storage.

## Layout

| Path | What |
| --- | --- |
| `web/` | Git submodule: `fx-chart-local`, pinned to one commit. Never edited here. |
| `engine-overlay/` | The only files that differ from the web app: `notify.js` (Android notifier) and `main.js` (entry point). |
| `app/` | Kotlin app: engine service, WebView host, settings, notifications, and the JNI glue to Node. |
| `libnode.lock` | Pinned Node runtime version and SHA-256. |
| `.github/workflows/android.yml` | Tests, build and APK check. |
| `tools/` | `make-keystore.sh` (one time), `bump-web.sh` (follow the web app). |
| `chart_android_rules_and_context.json` | Standing rules and decisions for this repo. |

## Get the APK

1. Push to `main` (or run the workflow by hand: Actions, android, Run workflow).
2. When the run finishes, open `https://github.com/Ibex361/zigzag/releases/latest/download/zigzag.apk`
   (a plain file; Chrome resumes an interrupted download). Termux: `curl -L -C - -O <that link>`, repeated until it completes.
   A private repo needs you signed in, so use the Releases page in the browser.
3. Allow installing from your browser or file manager when Android asks.

The run's Artifacts (`zigzag-apk`, zipped) are a fallback.

The run's summary shows the signing mode and the pinned web commit. If it says DEBUG key, run `tools/make-keystore.sh`
and rebuild; a debug-signed app cannot be updated by a build signed with your own key.

## Free-trial build (expires a fixed time after it is compiled)

Actions, android, Run workflow, set `trial_days` (for example 4). The run publishes a separate release,
`trial-<run number>`, with `zigzag-trial.apk`; its title and the run summary show the exact expiry. The date is fixed when the APK is
compiled, so every install of that file ends at the same moment, whenever it was installed.

- It is a different app (`io.github.ibex361.zigzag.trial`, named "Zigzag (trial)"), so it installs next to your normal one and has its own data and settings. Both use port 3017 by default, so do not run both at once.
- After the date the engine stops, alerts stop, and the app shows an "ended" screen. A notification says so once.
- The latest time the phone has shown is remembered, so setting the clock back does not extend it.
- This is a deterrent, not protection: clearing the app's data (plus a back-dated clock) or repackaging the APK defeats it, since nothing checks a server.
- Each build is a new file with its own date; give people the newest `trial-*` release.

## First run on the phone

1. Open the app and allow notifications.
2. Deriv works with no keys. For other sources open Settings and fill in only the brokers you use, then Save (the engine restarts).
3. In Settings, open the battery screen and choose Unrestricted for the app. Samsung and Xiaomi phones may need extra
   steps (the "Don't kill my app" lists describe them per brand).

## Browser features in the app

A WebView is not a full browser. The app supplies the rest without changing the web app:

- **Export** (drawings, watchlist) saves to the phone's `Downloads` folder and a message shows the file name. Before Android 10, a "Save as" screen asks where.
- **Import** opens Android's file picker.
- **Back** closes the drop-down, dialog, menu or panel on top; with nothing open it leaves the app.
- **Stuck touch:** if the WebView keeps a finger after it has left (swipes then zoom like a pinch), the app clears it and shows "Cleared a stuck touch".
- `engine-overlay/test/webview.test.mjs` runs in CI and in `tools/bump-web.sh`. If it fails, the new web version uses something the app does not handle yet: do not move the pin until it does.

## Follow the web app

```
tools/bump-web.sh
```

It shows what changed in `notify.js`, `server.js`, `startup.js` and `package.json`, asks, runs the web tests and the
overlay tests at the new commit, and stages the new pin. If `notify.js` changed upstream, update `engine-overlay/notify.js` to match first.

## Checks that exist

- Web app tests (all of `npm test` at the pinned commit) and overlay tests run in CI.
- CI fails the build unless the APK contains the engine, the Android `notify.js`, `ws`, and both native libraries.

## Not verified yet

Written without a device or the Android SDK: the Gradle build, NDK link against `libnode.so`, and running on a phone are
first proven by the first CI run and install. Battery use and startup time are unmeasured. Expect a fix or two from that
first run.
