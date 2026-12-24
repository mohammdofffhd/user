# USER — WhatsApp username candidate manager

USER is an Android client built from the supplied NewProject3 project and its original moon/raven screen identity. The app label is **USER**.

## Android features in this repository
- Original Arabic interface identity, blue app bar, moon/raven background, and a new USER app icon.
- Candidate lists for the original three-, four-, near-three-, near-four-, and five-character categories.
- Locally saved candidate queue, selected candidate, results, timer, phone, and server URL.
- Pause and resume of the local review timer.
- Single-candidate checking: the user chooses one exact username and presses **فحص الاسم المحدد**. The app does not run an endless/random bulk scan.
- Personal pairing-code request UI.
- Copy results and export the local list to TXT.

## Backend contract and deployment status

The uploaded `NewProject3.zip` contains an Android client only. Its original network contract is:
- `GET /pair?phone=<international-number>` → JSON such as `{"code":"XXXX-XXXX"}`
- `GET /check?phone=<international-number>&username=<one-name>` → JSON such as `{"available":true}`

There is **no compatible backend implementation in this repository**. A separate backend must be deployed and configured in the app's HTTPS server field before Pairing or server-backed results can work. The old `127.0.0.1:3000` default was removed because it would point to each installer's own phone, not a shared hosted service.

The saved WAHUNT CLI entry point found in the user's files imports missing modules under `src/` (including `src/wa.js` and `src/hunt.js`); those source files were not included in the available project bundle. Therefore this repository does not claim that a Baileys session server is already deployable or running.

Any future backend must authenticate each installer and isolate each user's WhatsApp session and data server-side. The phone number query parameter alone is not authentication and must not be treated as a privacy boundary. Do not publish session credentials or pairing data in logs.

WhatsApp username availability has no public directory. This app intentionally checks only a username explicitly selected by the user, and does not implement bulk enumeration or bypass WhatsApp limits. Verify availability and claim a username through WhatsApp's own app.

## Build APK

GitHub Actions builds a debug APK on pushes to `main`.
1. Open the repository's **Actions** tab.
2. Open the latest **Build Android APK** run.
3. Download the `user-debug-apk` artifact after the run succeeds.

The artifact is a debug build for testing and direct installation, not a Play Store-signed release.
