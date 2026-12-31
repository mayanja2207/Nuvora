# NUVORA

This project was imported from [Xtream-hash/NUVORA](https://github.com/Xtream-hash/NUVORA). This repository is a standalone copy; changes to the upstream repository are not synced automatically.

NUVORA is an Android-only messaging app backed by a Render-hosted API. The website does not offer user registration or messaging; `/adminxtream` is the only interactive web dashboard. Existing user accounts, messages, and database records are preserved.

## Privacy and account behavior

Legacy browser messages and previously stored message history are still plaintext in the existing PostgreSQL tables; they have not been removed or converted. New native text messages use AES-GCM content encryption, RSA-OAEP recipient key wrapping, and RSA signatures. The Android app keeps private keys in Android Keystore and stores its local message body encrypted in Room. The server queues only the encrypted envelope, clears it after the recipient confirms local storage, and expires undelivered envelopes after seven days. It retains temporary message IDs and delivery/read timestamps for receipts.

The native client displays a safety-code fingerprint and gates sending and inbox acknowledgement until the user compares and pins the contact key on-device. Public keys are still initially delivered by the server, and this protocol has not received an independent cryptographic audit; do not treat it as a high-risk-communications guarantee. Do not describe legacy browser messaging as encrypted.

Passwords are salted and hashed with Node.js scrypt. New accounts sign in with their registered international phone number, email, and password (at least six characters with a special character). Existing password-protected username accounts can link phone/email credentials from sign-in. Older accounts with no password can submit their username with phone/email for administrator-reviewed recovery; the administrator must independently verify identity before issuing a four-digit, single-use code valid for 24 hours. Android account tokens are stored locally using Android Keystore encryption.

Native users can update their profile photo, create groups with a name and photo, invite members by username, and discover/join groups by searching their names. Native text messages use the encrypted inbox described above. Legacy browser messages and attachment data remain in PostgreSQL, but the browser chat is no longer served; native media messaging is not implemented.

The app administrator can see current online status and account IDs, review and delete messages, send notifications, ban/unban accounts, and reply to user reports. Set `ADMIN_PHONE`, `ADMIN_EMAIL`, and `ADMIN_KEY`; all three must match exactly to create an admin session. Keep all admin secrets in Render environment settings. Admin sessions expire after one hour.

## Run the API locally

Requirements: Node.js 22+ and PostgreSQL.

1. Create a PostgreSQL database and set `DATABASE_URL`.
2. Set `ADMIN_PHONE`, `ADMIN_EMAIL`, and `ADMIN_KEY`; use a unique key such as `openssl rand -hex 32`.
3. Run `npm ci`.
4. Run `npm start`. The root page explains that the Android app is required; the admin dashboard is at `http://localhost:3000/adminxtream`.

The server creates its database tables at startup. `npm run dev` restarts the server when files change, and `npm test` runs the validation tests. API routes remain available to the Android client. Browser-origin requests to user APIs are rejected.

## Deploy to Render

1. Create a PostgreSQL database in Render.
2. Create a Node web service from this repository with build command `npm ci` and start command `npm start`.
3. Set `DATABASE_URL` to the database's internal connection URL, `NODE_ENV` to `production`, `ADMIN_PHONE`, `ADMIN_EMAIL`, and `ADMIN_KEY` in the web service's environment settings.
4. For a database connection that requires TLS, set `DATABASE_SSL` to `true`; keep certificate verification enabled.
5. Once deployed, visit `/adminxtream` and enter the configured phone number, email, and admin key.

Render's HTTPS URL is required for secure API transport. `render.yaml` points to this repository and documents the Node service build/start and health-check commands; it intentionally does not declare or overwrite database credentials. Keep existing `DATABASE_URL`, `DATABASE_SSL`, and admin secret values in Render's dashboard. Do not commit environment secrets to this repository.

## Get the Android app

Download the [NUVORA Android APK](https://github.com/mayanja2207/Nuvora/releases/download/android-latest/nuvora.apk) and open it on an Android device to install. Every successful build on `main` refreshes this direct download. Web registration and messaging are not available.

## Android app

The `android/` project is a standalone Kotlin/Jetpack Compose application with application ID `com.nuvora.app`; it has no WebView. Implemented native screens include welcome, phone/email registration and sign-in, recovery, chats, direct conversations, device-contact matching, group discovery/create/join, encrypted group text conversations, profile photo, settings/privacy, notifications, channels/calls status, and navigation. Contact matching is permission-gated and sends up to 250 internationalized phone numbers to the server for a non-persistent lookup. Native messaging uses the encrypted temporary inbox APIs, local Room history, delivery/read ticks, presence heartbeats, and WorkManager synchronization. The app requires an HTTPS API base URL; the configured Render URL is `https://nuvora-n6dl.onrender.com/`. Override it for Android builds with `NUVORA_API_BASE_URL`, including the trailing slash, for example `cd android && gradle -PNUVORA_API_BASE_URL=https://your-service.onrender.com/`. Verify that `<base-url>/api/health` responds before distributing a build.

Native group text and channel posts are encrypted separately to each current member and stored only in the temporary inbox until each recipient saves them locally; each recipient key must be safety-code verified first. The native client supports public channel discovery/subscription and private-channel invitations. Only owners/admins can publish. Existing browser/group history remains plaintext and is not imported into native chats. Native media, voice/video calls, and FCM push delivery are not implemented; calling remains unavailable and is not simulated. Foreground synchronization polls the HTTPS API; WebSocket chat delivery is disabled. The GitHub Actions workflow builds an APK on pushes to `main` and on manual dispatch, uploading it as `nuvora-native-android`.

For a signed release build, configure GitHub repository Actions secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`, and `ANDROID_KEY_PASSWORD`. Generate and store the signing keystore securely outside the repository. Without these secrets, the workflow intentionally produces only the debug APK.

## Technical overview

- Express serves the Android REST API and the restricted admin dashboard. Web registration/chat assets are not served, browser-origin user API calls are rejected, and Socket.IO delivery is removed.
- PostgreSQL stores existing accounts, profile photos, groups/memberships, channels/subscriptions, legacy messages, and notifications. Native pending encrypted envelopes share a separate inbox table; schema startup adds channel tables and native conversation metadata and adjusts that inbox's key while leaving existing accounts and legacy message records untouched.
- The native Android app uses Kotlin, Jetpack Compose, Retrofit/OkHttp, DataStore, Room, and WorkManager.
- The admin dashboard is at `/adminxtream`; it requires the configured phone, email, and key and uses an HttpOnly one-hour session cookie.
- The Android app polls the REST API and retries background synchronization when network access returns.
- Password recovery requests are reviewed at the admin dashboard; four-digit recovery codes are single-use and expire after 24 hours. Admins can see pending, active, used, and expired requests.
- The API is internet-accessible and does not cryptographically attest that a request came from the official Android app; the website is the only part restricted to the app-only experience.


## V38 admin control-room refresh

The `/adminxtream` dashboard now has a responsive NUVORA-branded control-room layout, live counts derived from existing administrator API responses, quick links to the existing management workspaces, and updated dark purple/gold styling. The existing login/session flow and administrator API routes are retained. Management workspaces include upgrade requests, assistant, announcements, people, user reports, problem reports, password recovery, plans, groups and channels, system health, and audit log.

The visual refresh does not add new server capabilities or fabricate analytics. A page can only perform actions already supported by the current backend API. The dashboard does not expose native end-to-end encrypted Android message contents. Keep all existing Render environment variables and secrets unchanged when deploying this update.
