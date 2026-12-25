# QA report: Clipforge (app + server)

Date: 25 Dec 2026 · Build: branch `feature/security-hardening` · Tester: Claude (automated + review)

## Verdict

**Ready for phone testing; not yet for release.** Every automated P0, P1 and P2 case passes on the final build, after **3 bugs found in testing were fixed**. The open items are the phone-only checks (section 5) and the launch items in `docs/SECURITY_REVIEW.md`.

| Suite | Cases | Passed | Failed |
|---|---|---|---|
| P0 (release blockers) | 16 | 16 | 0 |
| P1 (main features, security, limits) | 29 | 29 | 0 |
| P2 (validation, edge cases) | 9 | 9 | 0 |
| Sanity (final smoke pass) | 12 | 12 | 0 |
| Server unit and API tests | 237 | 237 | 0 |
| App unit tests (ViewModels, use cases, data layer) | 262 | 262 | 0 |
| Android debug build | 1 | ✓ | |
| Phone-only checks (section 5) | 25 | **not run**: no phone or emulator in my environment | |

## 1. How it was tested
- **Two real servers:**
  - Server A: normal settings;
  - Server B: 3 logins a minute, behind-proxy mode, 20-second tokens, for the limit and expiry cases.
- **Real tools:** a fresh PostgreSQL database, FFmpeg 6.1, Whisper (base) with voice detection, and YOLOX object detection.
- **The app's own code:** the main journey (sign up, log in, reopen, upload, AI edit, token expiry, logout) runs through the app's own `RemoteAuthRepository`, `RemoteMediaRepository`, `StartAiEditUseCase`, `RemoteEditJobRepository` and `TokenRefresher`, the same code the phone runs. The other cases call the API directly, so status codes and messages can be checked exactly.
- **Real media:**
  - a 27 s talking video;
  - a 90 s gameplay clip;
  - your 4K phone street clip with a motorbike;
  - an 8 s video with no sound, and a 1 s video;
  - a corrupt file, and a playlist file disguised as a video.
- **Checking the output:** every result was opened with `ffprobe` to confirm length, shape and streams, not just "the job said done".
- **Strictness:** each case checks the exact status code, message and output. "It didn't crash" never counts as a pass.

## 2. Bugs found and fixed

| # | Severity | Bug | Found by | Fix |
|---|---|---|---|---|
| B1 | P1 | **Wrong message when a limit is hit.** A locked login (10 wrong passwords, locked for 15 minutes) and a 4th edit at once both showed "Too many attempts. Please wait a minute and try again." It's wrong for both: the lock lasts 15 minutes, and the edits case isn't about attempts. Two separate causes: the server's error handler replaced the message, and the app replaced every 429 answer with its own text. | P1-24, then sanity S-09 | Server keeps the route's own message (`respondTooMany`). App shows the server's message and keeps the generic text as a fallback. Now: "Too many wrong passwords. Wait 15 minutes, or reset your password." and "You already have 3 edits in progress. Wait for one to finish." |
| B2 | P2 | **A talking video was labelled "gameplay".** A person talking over a black screen was reported as "nothing from the real world in the picture, lots of sudden sounds like gunfire", so it was edited in the gaming style. The start of each spoken word counted as a "sudden sound". | Sanity S-07 | Only sudden sounds **outside speech** count as gunfire. New unit test: talking over a black screen → Talking; gunfire with no speech → Gaming. |
| B3 | P0 (build) | **The server build could fail after the security update.** On this machine, Maven Central was refusing downloads, so Gradle couldn't fetch two of Netty's files. | Building for this test run | Not a code bug; your PC downloads normally. I verified the build with Google's mirror of Maven Central. If Android Studio ever says "Could not find netty-…", run **File → Sync** again. |

Also checked and **not** bugs:
- **Captions "out of order":** the times are in order; the test video itself starts with that sentence.
- **Logout:** the app sends it to the server in the background, by design, so it works offline; the server ends the login about 1 second later.

## 3. Results by case

### P0: release blockers (16/16 pass)
| ID | Case | Result |
|---|---|---|
| P0-01 | Sign up from the app creates the account and signs in | ✅ tokens saved on the phone |
| P0-02 | Log in: right password works (email in capitals too), wrong password gives a clear message | ✅ "Wrong email or password." |
| P0-03 | Reopening the app keeps you logged in | ✅ session restored with /auth/me |
| P0-04 | Upload from the app: progress only goes up and reaches 100%; file ready | ✅ 46 progress updates |
| P0-05 | Start an AI edit from the app; it finishes; project Ready | ✅ 19 progress updates to 100% |
| P0-06 | Expired access token is renewed automatically (20 s tokens) | ✅ request worked, refresh token rotated |
| P0-07 | Edited video is a valid MP4 with picture and sound, not longer than the source | ✅ 27 s → 13 s |
| P0-08 | Captions match what was said | ✅ |
| P0-09 | Logout ends the session on the server | ✅ refresh → 401 |
| P0-10 | Shorts edit is vertical 1080×1920 | ✅ |
| P0-11 | Another user can't see, play, delete, edit or open your project, video or job | ✅ 6/6 → 404, not in their list |
| P0-12 | Protected endpoints refuse a missing or forged token | ✅ 5/5 → 401 |
| P0-13 | Export 720p downloads a valid file | ✅ 720×1280 |
| P0-14 | Forgot password: code resets it; old password and old sessions stop | ✅ |
| P0-15 | Delete a project | ✅ 204, then 404 |
| P0-16 | Delete account: wrong password refused; login fails after; no files left | ✅ 0 files left |

### P1: main features (29/29 pass)
| ID | Case | Result |
|---|---|---|
| P1-01 | Gaming edit keeps the fights | ✅ 90 s → 23 s, "Picked the 3 best moments" |
| P1-02 | 3 Shorts × 8 s from one match | ✅ 3 Shorts of 8 s, no overlap |
| P1-03 | "remove the section when the bike comes" | ✅ understood, 10 s → 6 s |
| P1-04 | "remove the background audio" | ✅ output has no sound track |
| P1-05 | Montage from 3 clips | ✅ "9 plays from 3 clips, cut on the beat (124 BPM)" |
| P1-06 / 07 | No-sound video; 1-second video | ✅ both edit fine |
| P1-08 | Corrupt file | ✅ fails with "This file doesn't look like a video we can read."; project not stuck |
| P1-09 | Playlist disguised as video | ✅ refused |
| P1-10 | Edit by hand (split, 2× speed, text) → new version → restore | ✅ |
| P1-11 | Cancel a running edit | ✅ cancelled, project back to draft |
| P1-12 | Live view, active-job, browser link; another user 404; forged link 403 | ✅ |
| P1-13 | Notifications appear; mark all read | ✅ |
| P1-14 | Re-edit with a suggestion (music) | ✅ |
| P1-15 | Rename (with Ü and 名前), settings, photo (JPEG ok, GIF refused) | ✅ |
| P1-16 | Change password (wrong current refused) | ✅ |
| P1-17 | Email confirmation code | ✅ |
| P1-18 | Pro purchase (test token); the same purchase can't upgrade a second account | ✅ |
| P1-19 | Duplicate, vertical variant, cover picture | ✅ |
| P1-20 | Reports, usage, estimate | ✅ |
| P1-21 | Push device register and remove; bad token refused | ✅ |
| P1-22 | Thumbnail downloads | ✅ |
| P1-23 | Login limit per address behind a proxy; another address not affected | ✅ 200,200,200,429,429; other 200 |
| P1-24 | 10 wrong passwords lock that email | ✅ (message fixed: B1) |
| P1-25 | At most 3 edits in progress | ✅ (message fixed: B1) |
| P1-26 | Upload links: tampered 403, too big 413, cut off 400, non-video 400, 3 GB 400, confirming before uploading 409 | ✅ |
| P1-27 | Request over 6 MB | ✅ 413 |
| P1-28 | Reusing an old refresh token ends the whole login | ✅ |
| P1-29 | Reset emails limited to one a minute | ✅ |

### P2: validation and edge cases (9/9 pass)
| ID | Case | Result |
|---|---|---|
| P2-01 | Sign-up with empty name, bad email, short password | ✅ 400 with all 3 field errors |
| P2-02 | Same email twice (different capitals) | ✅ 409 |
| P2-03 | Broken JSON 400; unknown address 404 JSON; health 200 | ✅ |
| P2-04 | Name over 80 characters refused; emoji name kept | ✅ |
| P2-05 | Someone else's or unknown video 404; 50 Shorts or 1-second Shorts refused | ✅ 404, 404, 400, 400 |
| P2-06 | Hinglish: "bike wale part hata do" | ✅ understood |
| P2-07 | Bulk delete only deletes your own projects | ✅ 2 of 3 |
| P2-08 | Training export refused when it isn't on for the account | ✅ 403 |
| P2-09 | 5 requests at once with an expired token: one refresh, session kept | ✅ |

### Sanity: final build (12/12 pass)
Server up, sign up, log out and in, upload, AI edit, playback, "What the AI did", 1080p export, locked-login message (B1), 4th-edit message (B1), per-address limit message, project list and logout.

After the fixes, the talking video reads "Video type: talking to the camera / podcast (talking 77% of the time, a steady camera)" (B2), and the app shows "Too many wrong passwords. Wait 15 minutes, or reset your password." (B1). The whole P0–P2 suite was re-run on the final build: 54/54.

## 4. Not covered by automation
Screens, taps and phone features can't run here. The app's screen logic (ViewModels) is covered by the 262 unit tests, but how it looks and feels needs your phone. So does Google sign-in (Google's sheet), Play purchases (need Play Console), push delivery to a phone, and iPhone.

## 5. Phone checklist (run these before release)

| ID | Pri | Check | Expected |
|---|---|---|---|
| M-01 | P0 | Fresh install, open the app | Onboarding or login, no crash, text readable in the dark theme |
| M-02 | P0 | Login screen: type, show/hide password, wrong password | Error shown under the form; keyboard doesn't cover the button |
| M-03 | P0 | New project → Gallery → pick a video | Upload bar moves; press Home: notification keeps counting |
| M-04 | P0 | Generate → Processing → "Keep editing in background" → tap the project | Processing screen with the same % |
| M-05 | P0 | Editor: play, pause, tap the timeline | The edited video plays and jumps |
| M-06 | P0 | Export → Save to gallery | Video appears in Gallery (Movies/Clipforge) and plays |
| M-07 | P0 | Swipe the app away, reopen | Still logged in, projects listed |
| M-08 | P0 | Close the app during an edit | "Your edit is ready" notification; tapping it opens the Editor |
| M-09 | P1 | Continue with Google | Sheet opens, lands on Dashboard |
| M-10 | P1 | Gallery → Share → Clipforge (1 and 3 videos) | New project with those clips |
| M-11 | P1 | New project → Record | Camera opens; recording is used |
| M-12 | P1 | Processing → Watch live | Picture and boxes update about once a second |
| M-13 | P1 | Edit by hand: split, delete, 2×, text, music, Undo/Redo, Before/After, Render | Each change shows; render makes a new version |
| M-14 | P1 | AI settings: 3 clips × 15 s | "Your 3 Shorts": each plays; Save all puts 3 in the gallery |
| M-15 | P1 | Profile → photo | Picked photo shows in Profile and the drawer |
| M-16 | P1 | Android 13+: first video pick | Notification permission asked once |
| M-17 | P1 | Stop the server, pull to refresh | Offline banner, no crash; restart the server and it recovers |
| M-18 | P1 | Tap the initials (top left) | Drawer opens; every item goes to the right screen |
| M-19 | P1 | 10 wrong passwords, then the right one | "Too many wrong passwords. Wait 15 minutes…" (B1 fix) |
| M-20 | P2 | Rotate on each screen | Nothing typed or chosen is lost |
| M-21 | P2 | Back gesture on every screen | Goes back one step; never closes the app by surprise |
| M-22 | P2 | Phone font size at largest | No cut-off text or overlapping buttons |
| M-23 | P2 | TalkBack on the main buttons | Each button says what it does |
| M-24 | P2 | Airplane mode during an upload | Clear error and "Try again" works |
| M-25 | P2 | A very long project title | Shortened with "…", layout intact |

## 6. Recommendations
1. Run the P0 phone checks (M-01 to M-08) on the branch first. Send me a screenshot and the Logcat lines (`ClipforgeApi`) for anything that fails.
2. Then merge `feature/security-hardening` into `main`.
3. Before launch, fix these from the security report:
   - account deletion for Google sign-in accounts (O1);
   - turn on Dependabot alerts (O2).
