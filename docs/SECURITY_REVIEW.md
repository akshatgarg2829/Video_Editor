# Security and bug review: Clipforge (app + server)

Date: 25 Dec 2026 · Branch: `feature/security-hardening` (built on `feature/scene-detection`)

## Summary

- **14 problems found and fixed.** 4 high, 7 medium, 3 low. One of the high ones is outdated libraries with published vulnerabilities (S11).
- **8 items still open.** None is urgent while the server runs only on your PC. Fix 2 of them before launch.
- **Libraries:** all 370 the app and server use were checked against the OSV vulnerability database; after the updates, **none has a known problem**.
- **Tests:** server **236/236** pass (19 new), app **261/261** pass, and the Android debug build succeeds.
- **Not tested on a real phone yet.** The Android changes are small (see A1–A3).

The most serious issues were in how the server would behave **online**. Behind a proxy, every user looked like one address, so rate limits would block them all. A public secret plus listening on every network address let anyone on the same Wi-Fi forge a login. And someone could sign up with another person's email, then keep access to that account after the real owner signed in with Google.

## What changes for you

| Before | Now |
|---|---|
| The server listened on every network address (`0.0.0.0`) | It listens only on your PC (`127.0.0.1`). `adb reverse` and the emulator keep working exactly as before. |
| `JWT_SECRET` was optional everywhere | It's still optional on your PC. The server **refuses to start** without it if it's reachable from other computers, or with `APP_ENV=production`. |
| Login limit: 5 tries a minute per address | 20 a minute per address, **plus** 10 wrong passwords in 15 minutes locks that email's password login. |
| Demo account and sample projects always created | Still created on your PC; off with `APP_ENV=production` (or set `DEMO_ACCOUNT=false`). |

New settings, also listed in `server/README.md`:
- `APP_ENV=production` for the real server;
- `TRUST_PROXY=true` when a proxy (Caddy, Nginx) is in front of it;
- `DEMO_ACCOUNT`.

## Fixed

| # | Severity | Problem | Fix |
|---|---|---|---|
| S1 | High | **Rate limits behind a proxy:** online, every request arrives from the proxy, so all users would share one limit and get "429 Too Many Requests". | `TRUST_PROXY=true` reads the real address from `X-Forwarded-For`, using only the entry the proxy itself added. Higher per-address limit, plus a per-email lock on wrong passwords (`LoginGuard`). |
| S2 | High | **Forgeable logins on your network:** the server listened on all addresses while using the public development secret (it's in the code). Anyone on the same Wi-Fi (college, café) could make a token for any user. | Default address is now `127.0.0.1`. The development secret is refused on any other address. Production needs a secret of 32+ characters. |
| S3 | High | **Account pre-hijacking:** someone signs up with *your* email (never confirmed) and their own password. When you later use Google sign-in, the server linked Google to that account, and the other person's password still worked. | When Google links to an account whose email was never confirmed, the old password is replaced and every device is signed out. |
| S4 | Medium | **Demo account in production:** `demo@clipforge.ai` / `Clipforge@123` was created on every server. Anyone could log in and use AI minutes and storage. | Off with `APP_ENV=production`. |
| S5 | Medium | **Free Pro:** `BILLING_TEST_MODE` could be left on in production, letting anyone make their account Pro. | Refused with `APP_ENV=production`. |
| S6 | Medium | **No body size limit:** JSON and profile-picture requests were read whole, with no limit, so one huge request could fill the server's memory. | New `BodyLimit`: at most 6 MB, and bodies without a stated size are refused. Video uploads are unaffected; their signed link already fixes the exact size. |
| S7 | Medium | **One user could block everyone:** re-editing the same footage costs no AI minutes, and the server edits one video at a time, so one account could queue hundreds of edits. | At most **3** edits waiting or running per user. A 4th gets "You already have 3 edits in progress". |
| S8 | Medium | **Email flooding:** "Forgot password" could send unlimited emails to someone, and fetch unlimited fresh codes to guess at. | At most 1 code a minute and 5 an hour per person and purpose. The answer looks the same either way. |
| S9 | Medium | **Deleted accounts left data behind:** thumbnails, saved analyses (which include the transcript of what was said), profile photos, covers, filmstrips and joined clips stayed on disk. The Play Store requires deleting everything. | Account deletion now removes every per-user storage folder (local and S3). |
| S10 | Low–Medium | **Fake videos:** a "video" that is really a playlist (HLS, ffconcat…) makes FFmpeg open the files or web addresses listed inside it. FFmpeg 6.1+ already refuses this for our file names. | Defence in depth: such files are refused at the first check (`ffprobe`). |
| S11 | High | **Outdated libraries:** the server's network engine, **Netty 4.2.7** (it comes in through Ktor), had 33 published vulnerabilities, including HTTP request smuggling, denial of service and one marked critical. **Guava** 32.1.2 / 33.3.1 and **OpenTelemetry** 1.62 also had one each. | Pinned **Netty 4.2.22**, **Guava 33.8.0** and **OpenTelemetry 1.69.1** (in `gradle/libs.versions.toml`, `server/build.gradle.kts` and `composeApp/build.gradle.kts`). The re-check found 0 problems; server tests and the Android build pass. |
| A1 | Medium | **Share → Clipforge accepted any link:** any app can send a "share". It could point at the app's own private files (`file://…`) and get them uploaded as if they were a video. This needed the user to tap through. | Only `content://` links from other apps are accepted. |
| A2 | Low | `allowBackup="true"`: app data went into Android cloud backups. | Turned off. |
| A3 | Low | The file-sharing provider (`FileProvider`) could expose the app's whole private folder. | Limited to the app's own `Clipforge/` folder. |

Every fix has tests, for example `ClientAddressTest`, `LoginGuardTest`, `AppConfigTest`, `BodyLimitTest`, the Google linking test, the email cooldown test, the storage deletion test and the playlist refusal test.

## Still open

| # | Severity | Problem | What to do |
|---|---|---|---|
| O1 | Medium (**before launch**) | **Google-only accounts can't delete the account or change the password in the app**, because both ask for the current password, and a Google-made account has a random one. The workaround is "Forgot password" to set one. The Play Store requires deletion inside the app. | Let deletion be confirmed by an emailed code or by signing in with Google again. About half a day of work on the app and server. |
| O2 | Medium (**before launch**) | **No automatic library checks.** Today's check (S11) is a one-off, and new vulnerabilities are published every week. **Dependabot alerts are switched off** on your GitHub repo. | Turn on GitHub → repo **Settings → Code security → Dependabot alerts** (free). Also keep **FFmpeg and whisper.cpp** on your PC updated, because they read the files that users upload. Online, run the server in a container with limited permissions. |
| O3 | Low | After logout, a password change or account deletion, an access token keeps working until it expires (up to 1 hour). The refresh token stops at once. | Accept it (common), or shorten `JWT_TTL_SECONDS` to 900, or add a "token version" check per user. |
| O4 | Low (only with several servers) | Rate limits, the wrong-password lock and the live view live in one server's memory. A restarting server also re-queues jobs that **other** servers are running. | Fix when running more than one server, as in the scaling plan. |
| O5 | Low | Without `SMTP_HOST`, reset and verification codes are printed in the server log. | Set SMTP on the real server. |
| O6 | Low | "Forgot password" takes slightly longer for emails that have an account, so careful timing could reveal who's registered. | Send the email in the background. |
| O7 | Info | The release build is signed with the debug key, and the app's server address is `http://localhost`. | Already on the launch list: release key, an `https://` address. |
| O8 | Info | A live-view browser link works for anyone who has it, for 2 hours. | By design; just don't share it. |

## Checked and found fine
- **Access control:** every route reads the user from the token and filters by user id. One user can't see, change or delete another's projects, videos, jobs, captions, notifications or live view.
- **Database:** all queries go through Exposed's query builder, with no SQL built from text, so no SQL injection.
- **Passwords:**
  - bcrypt hashes;
  - the same timing for unknown emails and wrong passwords;
  - email codes stored hashed, valid 30 minutes, 5 tries.
- **Tokens:**
  - signed JWTs, checked for issuer, audience and expiry;
  - refresh tokens stored hashed, used once, and reuse ends the whole login;
  - signatures compared in constant time.
- **Google sign-in:** the signature is checked against Google's public keys, plus the issuer, audience (your client id), expiry and verified email.
- **Upload and download links:**
  - HMAC-signed and time-limited;
  - upload links allow the exact size only;
  - storage keys can't use `../` to leave the folder;
  - only video types are allowed.
- **FFmpeg and Whisper** are started with an argument list, never through a shell, so text from users can't become commands.
- **Text in videos:** captions and text typed by users are cleaned before they go into the subtitle file, and the live page shows values as text, not HTML.
- **Secrets:**
  - none in the code or the git history;
  - `google-services.json` and keys are git-ignored;
  - settings come from environment variables;
  - logs don't contain query strings or tokens.
- **Phone:**
  - the login is saved encrypted (AES-GCM) with a key in the Android Keystore;
  - plain `http` is allowed only for `localhost`, `127.0.0.1` and `10.0.2.2`;
  - only the main screen is exported, and the file provider and push service are not.

## How this was checked
- **Read** every server route, the services behind them, the storage, the token and Google code, the account and email-code code, the FFmpeg and subtitle code, and the Android manifest, providers and session storage.
- **Tried** the playlist trick against FFmpeg 6.1 directly.
- **Ran** all server and app tests and the Android build after the fixes.
- **Checked** all 370 libraries in the server and the Android release build against **OSV** (osv.dev, Google's open-source vulnerability database), before and after the updates.
- **Not done:** testing on a real phone, and checking FFmpeg and whisper.cpp themselves (they're separate programs on your PC, not libraries in the project).
