# Testing on a real phone

Everything built since the sign-up API, as a checklist to try on a real Android phone. Each test says
what to do, what you should see on the phone, and what the server log (the Run panel in Android Studio)
should show. Tick the box when it works. If something doesn't, see "If something fails" at the end.

Use the branch **`feature/app-enhancements`**: it contains everything below (email notifications,
the hand editor, the create-flow and project tools, publishing extras, account extras, and all earlier
work). Restart the server once: the log should show migration **v9**.

---

## Part A: set up once

- [ ] **Get the code.** In Android Studio: **Git → Fetch**, open the branch menu (bottom-right), choose
  **Remote → origin/feature/captions → Checkout**, then **Sync Project with Gradle Files** (the elephant icon).
  The first sync downloads Media3 and WorkManager, so it takes a while.
- [ ] **PostgreSQL is running.** Press Win + R, type `services.msc`, find **postgresql-x64-…**; its status
  should be **Running**. (The `clipforge` user and database you made earlier are all the server needs.)
- [ ] **FFmpeg is installed** (needed for AI edits, thumbnails and captions).
  1. Download **ffmpeg-release-essentials.zip** from https://www.gyan.dev/ffmpeg/builds/
  2. Unzip it so that `C:\ffmpeg\bin\ffmpeg.exe` exists.
  3. Start menu → "Edit the system environment variables" → **Environment Variables** → under
     *User variables* select **Path** → **Edit → New** → `C:\ffmpeg\bin` → OK on every window.
  4. Restart Android Studio. In its Terminal, `ffmpeg -version` should print a version.
- [ ] **Whisper is installed** (needed for captions only).
  1. Download **whisper-bin-x64.zip** from https://github.com/ggml-org/whisper.cpp/releases and unzip it to
     `C:\whisper` (so `whisper-cli.exe` is in it; in some zips it's inside a `Release` folder, then use that path).
  2. Download **ggml-base.bin** from https://huggingface.co/ggerganov/whisper.cpp/tree/main into `C:\whisper`.
     For Hindi, use **ggml-small.bin** instead (slower, much more accurate).
  3. Download **ggml-silero-v5.1.2.bin** from https://huggingface.co/ggml-org/whisper-vad/tree/main into
     `C:\whisper` (voice detection: stops made-up captions in game sounds and music).
- [ ] **Server settings.** Open `server/…/Application.kt`, press ▶ once so the run configuration exists, stop it,
  then **Run → Edit Configurations → ApplicationKt → Environment variables** and add:
  ```
  WHISPER_MODEL=C:\whisper\ggml-base.bin;WHISPER_PATH=C:\whisper\whisper-cli.exe;WHISPER_VAD_MODEL=C:\whisper\ggml-silero-v5.1.2.bin;CAPTION_LANGUAGE=en
  ```
  Use `CAPTION_LANGUAGE=hi` if you speak Hindi in your videos.

## Part B: every time you test

1. **Start the server** (▶ on `Application.kt`). Check the log contains:
   ```
   Successfully applied … migration(s) … now at version v7     (first time only; later: "up to date")
   Uploads are stored in: the folder uploads
   Captions: on (Whisper, with voice detection)
   Responding at http://127.0.0.1:8080
   ```
   `Captions: off` means the Whisper settings above are missing or wrong.
2. **Connect the phone** with USB debugging and run (in Android Studio's Terminal):
   ```powershell
   & "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" -d reverse tcp:8080 tcp:8080
   ```
   Run it again whenever you unplug or restart the phone.
3. **Check the connection:** on the phone, open Chrome at `http://localhost:8080/health` → `{"status":"ok"}`.
4. **Run the app** on the phone (▶ with the phone selected). Always re-run after pulling new code;
   the old app on the phone doesn't update by itself.

To look at the database, open **SQL Shell (psql)** and log in with database `clipforge`, user `clipforge`,
password `clipforge`.

---

## Part C: the tests

### 1. Sign-up (`POST /api/v1/auth/register`)

- [ ] On the welcome screen tap **Get started**. The Sign-up screen opens.
- [ ] Tap **Create account** with everything empty → errors under the fields ("Enter your name" and so on),
  and **no** line in the server log (the phone checks first).
- [ ] Enter a password shorter than 8 characters → an error under the password field.
- [ ] Fill in your name, a new email and a password of 8+ characters → **Create account**.
  - Phone: the Dashboard opens and greets you by **your** name.
  - Server log: `201 Created: POST - /api/v1/auth/register`.
  - psql: `SELECT name, email, created_at FROM users ORDER BY created_at DESC;` shows your account.
- [ ] Log out (avatar → drawer → **Log out** → confirm), tap **Get started** again and use the **same email**
  (try it in CAPITALS too) → "An account with this email already exists. Try logging in." Server log: `409`.
- [ ] On Sign-up tap **Log in**, then on Login tap **Sign up**: the two screens swap. Back from either
  returns to the welcome screen (not a pile of Login/Sign-up screens).

### 2. Login

- [ ] Log in with your new account → Dashboard with your name. Log: `200 OK: POST - /api/v1/auth/login`.
- [ ] Wrong password → "Wrong email or password." Log: `401`.
- [ ] Wrong password 6 times quickly → "Too many attempts. Please wait a minute and try again." Log: `429`.
  After a minute, logging in works again.
- [ ] Stop the server, try to log in → "Can't reach the server. Check your connection and that the server is running."
  Start the server again (and re-run the `adb reverse` command if needed).
- [ ] **Google** / **Apple** buttons → "… sign-in isn't available yet. Use your email for now."

### 3. Staying logged in (`GET /api/v1/auth/me`)

- [ ] While logged in, close the app completely (swipe it away from recent apps) and open it again.
  - Phone: it opens **straight on the Dashboard**, no login screen.
  - Log: `200 OK: GET - /api/v1/auth/me`.
- [ ] Stop the server and reopen the app → it still opens on the Dashboard (offline doesn't log you out).
  Start the server again.

### 4. Refresh tokens (staying logged in for weeks)

Make access tokens expire after one minute so you don't wait an hour:

- [ ] Add `;JWT_TTL_SECONDS=60` to the server's environment variables and restart the server.
- [ ] Log in, wait **more than one minute**, close the app completely and reopen it.
  - Phone: still on the Dashboard, no login screen.
  - Log, in this order: `401 … /api/v1/auth/me`, then `200 … /api/v1/auth/refresh`, then `200 … /api/v1/auth/me`.
- [ ] Wait another minute and open the Projects tab or start anything that talks to the server:
  it works, with a `/auth/refresh` line in the log first.
- [ ] psql: `SELECT family_id, created_at, revoked_at FROM refresh_tokens ORDER BY created_at DESC LIMIT 5;`
  Each refresh adds a new row and marks the previous one as used (`revoked_at` filled).

### 5. Session expired

Still with `JWT_TTL_SECONDS=60`:

- [ ] Log in. In psql run `UPDATE refresh_tokens SET revoked_at = now() WHERE revoked_at IS NULL;`
  (this cancels every saved login on the server).
- [ ] Wait more than a minute, close and reopen the app.
  - Phone: the **Login** screen with "Your session has expired. Please log in again."
  - Log: `401 … /auth/me`, then `401 … /auth/refresh`.
- [ ] **Remove `JWT_TTL_SECONDS`** from the environment variables and restart the server when you're done.

### 6. Logout

- [ ] Avatar → drawer → **Log out** → **Cancel**: nothing happens. **Log out** → confirm: the welcome screen.
  - Log: `POST - /api/v1/auth/logout`.
  - psql: the newest row in `refresh_tokens` now has `revoked_at` filled.
- [ ] Close and reopen the app → the welcome screen (the login was deleted from the phone).
- [ ] Logout also works with the server stopped (it's instant; the server is told in the background).

### 7. Projects (`/api/v1/projects`)

- [ ] Log in as `demo@clipforge.ai` / `Clipforge@123` → Dashboard and **Projects** show 6 sample projects.
  Log: `200 OK: GET - /api/v1/projects`.
- [ ] Projects tab: search and the filter chips narrow the list.
- [ ] Log out and log in with **your** account → the project list is **empty** (you can't see the demo's projects).
- [ ] psql: `SELECT title, type, status, user_id FROM projects ORDER BY updated_at DESC;`

### 8. Video upload

Use a short video (10–60 seconds) where someone talks with a few pauses; it's also used for tests 9–12.

- [ ] **New project** (the + button) → **Gallery**. The first time, on Android 13+, the app asks to allow
  notifications (used to show upload progress): tap **Allow**. Then the system photo picker opens (it needs no
  storage permission) → pick the video.
  - Phone: file name, size and a progress bar that fills smoothly, then "ready".
  - Log: `POST - /api/v1/uploads`, `PUT - /api/v1/storage/…`, `POST - /api/v1/uploads/…/complete`.
- [ ] Tap **Files** instead → the Files app opens; picking a video there works the same way.
- [ ] Back out of the picker without choosing → nothing happens, no error.
- [ ] On your computer the file is in `server/uploads/media/<your user id>/…`.
  psql: `SELECT file_name, size_bytes, status FROM media ORDER BY created_at DESC;` → status `ready`.
- [ ] **Background upload:** pick a bigger video (a few hundred MB), then press **Home** on the phone.
  - A notification shows the upload progress and it keeps going.
  - Tap the notification → the app opens; the New project screen shows where the upload is.
- [ ] **Leave the screen:** start an upload and press Back to the Dashboard, then open New project again →
  the same upload is still shown, still moving.
- [ ] **Failure:** start an upload and stop the server halfway → an error with **Try again**.
  Start the server and tap **Try again** → it uploads (from the start).
- [ ] **Drive** / **Record** → "coming later" message.

### 9. AI edit jobs (`/api/v1/jobs`, needs FFmpeg)

- [ ] After the upload, choose a type (e.g. Shorts) → **Continue** → AI settings → **Generate AI edit**.
  - Phone: the Processing screen goes through the steps (Measuring sound, motion & scenes → Listening to every
    word → Finding the best moments → Cutting, effects, music & captions → Saving).
  - Log: `Analysed N s: N words (en), N silences, N scene cuts` and `Plan (local): N clips, N s → N s`.
  - Log: `201 Created: POST - /api/v1/projects`, `POST - /api/v1/jobs`, `Job … started`, then `Job … done`.
- [ ] When it finishes the Editor opens. Press Back → you land on Home, **not** on Processing or AI settings.
- [ ] The project shows as **Ready** on the Dashboard and in Projects.
- [ ] The edited file is in `server/uploads/media/…` (newest file). Open it on your PC: the pauses are gone,
  and a Shorts edit is portrait (9:16).
- [ ] **Close the app during an edit**, wait, reopen → the project is Ready (the edit ran on the server).
- [ ] psql: `SELECT status, stage, progress, error FROM edit_jobs ORDER BY created_at DESC;`
- [ ] (Optional) Without FFmpeg (rename `C:\ffmpeg` and restart the server) → the job fails with
  "The video tools (FFmpeg) aren't installed on the server." and the project goes back to Draft.
  Rename it back afterwards.

### 10. Thumbnails

- [ ] After an edit finishes, the project's card on the Dashboard and in Projects shows a **real picture**
  from your video instead of the coloured gradient. Log: `GET - /api/v1/storage/…` for the image.
- [ ] Older and sample projects still show the gradient (that's expected).

### 11. Video player in the Editor (`/api/v1/projects/{id}/playback`)

- [ ] Open your edited project → the real video appears with the label **AI edit**. Press **play**: it plays
  with sound; the time and the white playhead on the timeline move.
  Log: `GET - /api/v1/projects/…/playback`, then `206 Partial Content: GET - /api/v1/storage/…`.
- [ ] Tap different places on the timeline → the video jumps there.
- [ ] Let it play to the end, press play again → it starts over.
- [ ] While playing, press **Home** → it pauses. A phone call or unplugging headphones also pauses it.
- [ ] Open a project whose edit isn't finished (or a just-uploaded one) → label **Original footage**.
- [ ] A sample project → the old gradient preview (no video), no error.
- [ ] A Short (9:16) plays with black bars at the sides: expected for now.

### 12. Captions (needs Whisper)

- [ ] Make a new edit with **Auto captions** switched **on** in AI settings (it's on by default).
- [ ] Open it in the Editor and play: the captions are **in the video itself** (burned in): word-by-word in bold
  for Shorts and Gaming, normal subtitles for YouTube and Podcast. The app doesn't draw them a second time.
- [ ] Tap the **Captions** tool at the bottom:
  - "Show on video" switch with the number of lines, then the list of lines with their start times.
  - The line being spoken is highlighted and the list scrolls to keep it in view.
  - Tap a line → the video jumps to it. Log: `200 OK: GET - /api/v1/media/…/captions`.
  - **Show on video** is off for burned-in captions (they're already in the picture); switching it on draws the
    app's own line too.
  - Tap **AI suggestions** (top right of the panel) → back to the suggestions.
- [ ] An edit made with Auto captions **off** → the Captions panel says the video has no captions.
  Log: `404 Not Found: GET - /api/v1/media/…/captions` (expected).
- [ ] A sample project → "Captions appear here once the project has a real video."
- [ ] psql: `SELECT start_ms, end_ms, text FROM caption_segments ORDER BY media_id, position;`
- [ ] (Optional) Remove `WHISPER_MODEL`, restart the server (log: `Speech-to-text: off`), make an edit → it
  still finishes, edited from sound and picture only (no captions, no filler-word cuts).

### 14. The AI edit for each type and prompt

Use a 1–5 minute video where you talk with some pauses and "umm"s, and a gameplay recording.

- [ ] **YouTube** with your talking video, prompt empty → the Editor's **What the AI did** card (tap it to open)
  lists what was cut ("Cut 0:40 (22%)", "Removed 6 filler words", "Tightened 9 long pauses"), the zooms,
  the colour, the cleaned sound, the music, the captions. Play it: no long pauses, no "umm", music quiet under
  your voice and louder in gaps.
- [ ] The **title** (on the Export screen) is your video's own topic if you said one ("today I want to show you
  how I …" → "How I …").
- [ ] **Shorts** with the same video → about a third as long (max 60 s), vertical, big yellow word-by-word captions,
  flash transitions between jumps.
- [ ] **Gaming**, vertical, with your gameplay, prompt "valorant best kills, 30 seconds" → about 30 s of the loudest,
  busiest moments (gunfire, shouts), the whole game picture over a blurred background (HUD not cropped), zooms
  on the biggest moments. Log: `Followed your prompt: length about 30s, highlights only, focus on kill…`.
- [ ] **Gaming**, landscape, no prompt, a 3–5 minute match → a reel of the fights (gunfire, kills), well under
  half the match, not the whole video. With no commentary there are **no captions** (game sound isn't words).
  Log: `Plan (local): N clips, 240 s → 40 s`. AI settings' length shows **Auto** for Gaming now.
- [ ] **Gaming**, landscape, prompt "remove the boring menu and loading parts" → the whole match without the menus
  and waiting (not a short reel).
- [ ] **Prompt words override the switches**: "no music, black and white, 20 seconds" → no music, grey picture, ~20 s.
- [ ] Prompt "keep it tight with calm music" → tight cuts and calm music (not energetic).

### 15. Suggestions and new versions

- [ ] In the Editor, the AI suggestions are real (e.g. "Add background music", "Make a 30-second Short",
  "Bold word-by-word captions"). Tap **Apply** on one or two → **Update edit with N changes** appears.
- [ ] Tap it → the Processing screen; it finishes **much faster** than the first edit (the analysis is reused;
  log: no `Analysed` delay, `Plan (local): …` straight away). The Editor then shows the new version.
- [ ] **Undo** before updating removes the last applied suggestion.
- [ ] Trash icon (top right) → "Delete this project?" → **Delete** → back to the list, the project is gone.

### 16. Export and share

- [ ] Editor → **Export** → pick 720p/1080p/4K and 30/60 fps, tick YouTube and/or Instagram → **Export & save**.
  - Progress: "Rendering on the server…" then "Saving to your gallery…".
  - Then "Saved to your gallery", with the file name. Open the phone's gallery: it's in **Movies/Clipforge**.
- [ ] **Share to YouTube** → the YouTube app opens its upload screen with the video (if YouTube isn't installed,
  the share sheet opens). **Share to Instagram Reels** the same. **More apps** → the share sheet.
- [ ] **Copy title & tags** → "copied"; paste them into the YouTube title box.
- [ ] Log: `POST - /api/v1/projects/…/export`, `Job … started (export …)`, `GET - /api/v1/media/…/download`.

### 17. Notifications, reports, plan

- [ ] After an edit or export finishes, the bell on Home gets a pink dot. Tap it → **Notifications** lists
  "Your edit is ready: …" / "Export ready: …"; tapping one opens the project. The dot goes away.
- [ ] **Reports** tab: the numbers are yours (videos edited, dead time cut, Shorts made, average render time),
  the chart shows the days you edited, "Edits by type" matches.
- [ ] The plan card (drawer, Profile) shows AI minutes used = minutes of footage you edited this month.

### 18. Account screens

- [ ] Profile → **Account & password** → change your name → **Save** → "Saved."; the drawer and Profile show it.
- [ ] Change password with a wrong current password → "That password isn't right." With the right one → "Password
  changed." Log out and log in with the new password.
- [ ] **Login → Forgot password?** → your email → **Send code**. Without SMTP set up, the code is in the server log
  (search `password reset code`). Enter it and a new password → "Password changed" → log in with it.
- [ ] Profile → **Help & FAQ** (questions open and close), **Privacy policy**, **Terms of use**.
- [ ] Account → **Delete my account** → wrong password → "That password isn't right."; right password → the welcome
  screen; logging in with that account no longer works. (Use a test account for this one.)

### 19. Emails when an edit is ready
- [ ] Without `SMTP_HOST`: finish an edit; the server log shows "No SMTP_HOST set, so this email is only logged" with the email.
- [ ] With SMTP (see "Emails" in `server/README.md`): the email arrives, with a dark HTML design.
- [ ] Profile → turn off **Notify when edit is ready**, finish another edit: no email (the in-app notification still appears).

### 20. Create flow extras
- [ ] **New project → Gallery**, then **Add another clip** twice: three upload cards; Continue → AI settings says "3 clips will be joined".
- [ ] **Record**: the camera app opens; the recording uploads. **Drive**: the system file browser opens (Google Drive is in its menu).
- [ ] From the phone's Gallery app: **Share → Clipforge** on a video: the app opens New project and the video uploads.
- [ ] AI settings: tap a **template**: the prompt, shape and length change. The line above Generate shows AI minutes and time.
- [ ] Processing: **Cancel this edit** → confirm → back home; the project goes back to Draft (or its last edit).

### 21. Edit by hand
- [ ] Editor → **Edit by hand**: the footage strip (pictures, sound wave, bright = kept) and the clip chips.
- [ ] Select a clip, trim its start/end, **Split**, **Delete**, **Earlier/Later**, **2×**: the chips change; **Undo/Redo** work.
- [ ] Captions tab: change style, font, colour, size, position; correct a line's text. Text tab: add a **Subscribe** item, move it with "Start here". Music tab: Chill, 40%, "start here".
- [ ] **Before/After** switches the player between the original footage and the edit. A Short shows upright.
- [ ] **Render this version** → Processing → the Editor shows the new version with your changes burned in.
- [ ] **Versions** (clock icon): both versions; **Use this** on the AI edit makes it current again.

### 22. Projects tools
- [ ] Pull down on Projects: it refreshes. Stop the server and pull: "You're offline" banner; start it, Try again.
- [ ] ⋮ on a project: **Rename**, **Make a copy**, **Move to folder** ("Valorant"): a folder filter appears.
- [ ] ⋮ → **Select several**, tick two, **Delete** → confirm. Sort menu: Name, Oldest, Longest.

### 23. Publishing extras
- [ ] Export: edit the **Title, Description, Tags**; leave and come back: your text is kept. Copy copies all three.
- [ ] **A vertical Short**: Processing for a new project "… · Short".
- [ ] **A cover picture**: pick a moment, type big text, choose Gaming, **Make preview**, **Save to gallery** (Pictures/Clipforge).

### 24. Account extras
- [ ] Sign up: the Dashboard shows "Confirm your email"; the code is in the email (or the server log); entering it hides the banner.
- [ ] First-use **tips** on the Dashboard; **Got it** hides them (Profile → Export, captions & storage → show them again).
- [ ] Profile: tap the round photo → pick a picture → it shows on Profile and the Dashboard.
- [ ] Profile → **Export, captions & storage**: default quality (4K says Pro), frame rate, caption style, language (Hindi), storage, **Clear temporary files**.
- [ ] **Google** on Login (needs `GOOGLE_CLIENT_IDS`, see `server/README.md`): Google's sheet, then the Dashboard. Without it: "isn't set up on this server yet".
- [ ] Profile → **Plan & billing**: Free/Pro cards. Buying needs the subscriptions in Play Console and a Play-installed build; without them: a clear message.

### 25. Push notifications
Set up Firebase first (server/README.md → "Setting up push notifications"): `google-services.json` in
`composeApp/`, `FIREBASE_SERVICE_ACCOUNT` for the server. The server log says `Push notifications: on`.
- [ ] Log in. In psql, `SELECT user_id, platform, updated_at FROM device_tokens;` shows your phone.
- [ ] Start an edit, press Home. When it's done a notification "Your edit is ready" appears; tapping it
  opens that project in the Editor.
- [ ] Start one and stay in the app: the notification still appears (from the app itself).
- [ ] An export finishing gives "Export ready"; a failed edit opens the Notifications screen when tapped.
- [ ] Profile → turn off "Notify me when edits are ready": no push (and no email) for the next edit.
- [ ] Log out: the row disappears from `device_tokens`; the next edit (by another account) doesn't notify you.
- [ ] Android 13+: if you denied notifications, nothing shows (Settings → Apps → Clipforge → Notifications).

### 26. Scene detection (dark, blurry, sideways shots and objects)
Download yolox_s.onnx and set `VISION_MODEL` (server/README.md → "Set up object detection"). The
server log says `Scene detection: on`.
- [ ] Record 10 s of a street, then point the camera at a dark desk for 3 s, then back. Edit it:
  the desk part is gone; "What the AI did" says `Cut 0:03 of shots that were too dark.`
- [ ] Record a clip and turn the phone sideways halfway for a few seconds, then back: that part is cut
  (log: `bad shots: … turned sideways`).
- [ ] "What the AI did" lists what was seen: `Saw in the video: car (0:13), person (0:10)`.
- [ ] A video that is dark all the way (night) is not cut for darkness.

### 27. Editing by description (type, commands, what's in the video)
Needs `VISION_MODEL` for objects (test 26).
- [ ] A street clip with bikes, description **"remove the parts with a bike"**: every bike moment is gone.
  "What the AI did" starts with `Video type: street or outdoor recording …`, then `Understood: Remove every part with bike.`
  and `Removed N parts with bike`.
- [ ] Your 12 s gaming clip, **"only the part when the shot is fired, remove all the extra part"**: about 2 s around the shot.
- [ ] **"remove the background audio"**: the result has no original sound. **"remove the background noise"**: sound kept, cleaner.
- [ ] **"remove the trees"**: a normal edit, and it says trees can't be recognised yet.
- [ ] A nonsense description: `Didn't understand the description, so this is a normal edit.`
- [ ] In the Editor, **What's in your video** lists things with times; tap **car** → "Remove every part with car?" →
  **Remove**: the Processing screen opens, and the new edit has no car parts.

### 28. Several Shorts from one video
- [ ] A long gameplay video (a few minutes or more), Gaming, description **"make 5 shorts of 10s each with the best killing moments"**.
  The log says `Series: 5 Shorts of 10 s asked, 5 made from […]`; Processing shows rendering for all of them.
- [ ] Editor: **Your 5 Shorts**, best first, each "0:10 · from 3:24". Tap one: it plays upright in the player.
- [ ] **Save** one → "Saved Short 2 to your gallery." **Share** one → the share sheet. **Save all** → 5 videos in Movies/Clipforge.
- [ ] Without typing: in AI settings set **How many clips** to 5 (− / +) and **Length of each clip** to 15 s. The Target
  length row disappears; Processing says "5 clips × 0:15 from …"; the Editor shows **Your 5 Shorts**.
- [ ] A 25 s clip with "make 10 shorts of 10s": 2 Shorts, and "Only found 2 separate moments for the 10 Shorts asked."

### 29. Watching an edit live
- [ ] Start an edit (a longer video is more fun to watch). On the Processing screen tap **Watch live**.
- [ ] While "analysing": progress rises; then the **picture** changes about once a second with boxes on cars and
  people, **Seen so far** grows (car · 0:12…), the **Timeline** shows bad shots (orange) and a white playhead.
- [ ] After planning: the **Plan** lane (green kept, red cut) or the **Shorts** lane; **Now: Rendering Short 2 of 5**.
- [ ] The **Log** shows each step. At the end: "Done. Go back to see the result."
- [ ] **Copy link**, open it in a browser on the PC: the same live view, bigger. After 2 hours the link stops working.

### 30. Coming back to an edit in progress
- [ ] Start an edit, tap **Keep editing in background**: you're on Home, the project shows "Editing" with its progress bar.
- [ ] Tap that project (on Home or in Projects): the **Processing** screen opens with the current percentage and steps
  (and **Watch live**), not the Editor. When it finishes, it opens the result.
- [ ] Close the app completely during an edit, open it again and tap the project: the same progress screen.
- [ ] A finished project still opens the Editor.

### 31. Montage from several clips
- [ ] New project: add 10 short gameplay clips (up to 20 allowed now), Gaming, description **"create a montage from them"**
  (or the **Montage** template).
- [ ] The result: many short plays (about 2.4 s), cut on the beat of energetic music, game sound lower under it, a slow-motion
  moment on the best plays, ending on the best play. Every clip appears at least once.
- [ ] "What the AI did": `Montage: N plays from 10 clips, cut on the beat (124 BPM), slow motion on …, ending on the best play.`
- [ ] **"montage, best first"** opens with the best play; **"fast montage"** makes the plays shorter; **"montage, no music"** keeps the game sound.

### 32. Montage types (kill shots, funny, hype, mix)
- [ ] AI settings → **Montage**: Off / Kill shots / Funny / Hype / Mix. Picking one shows what it does and **Order of the
  plays**: Build-up / Best first / As it happened. "How many clips" is replaced by "A montage is one video".
- [ ] **Kill shots** on a match with gunfights: every play is a gunfight that ends in the kill (the shots, then the enemy
  going down). No talking-only parts. The best kill is last and in slow motion. "What the AI did":
  `Montage of kill shots: N kills … ending on the best kill.`
- [ ] **Funny** on a video where you laugh or react: each play starts with the setup and ends after the laugh, no slow motion.
- [ ] **Mix**: kills, with a funny moment after every two; ends on the best kill. **As it happened**: plays in time order.
- [ ] **Kill shots** on a video without gunfights: "No gunfights were heard, so this is a hype montage …".
- [ ] The **Montage** template picks **Kill shots**. Writing "kill montage" / "funny moments montage" / "kills and funny"
  in the description works too when Montage is Off.

### 13. Moving around the app (quick check)

- [ ] Opening screens slides them in from the right; Back slides them out.
- [ ] **Predictive back** (Android 14+): start the back gesture slowly from the edge → the screen follows your
  finger and the previous one shows underneath; let go to go back, or slide back to cancel.
  (On Android 14 it may need Developer options → "Predictive back animations".)
- [ ] Bottom tabs cross-fade. Back from any tab goes to Home; Back from Home leaves the app.
- [ ] Avatar → the drawer slides in over everything, including the bottom bar. Back, swiping it left or tapping
  outside closes it. Projects / Reports / Profile / New AI edit in the drawer open the right screen.
- [ ] Rotate the phone on any screen → you stay where you were (same screen, same data).

---

## Known limits (not bugs)

- If Android kills the app during an upload, the upload starts again from zero.
- The server runs one AI edit at a time; the app asks for progress every second.
- The editor tools Trim, Music, Text and Crop aren't built: the AI does those for now.
- Posting goes through the YouTube/Instagram apps' own upload screens (no direct posting from Clipforge yet).
- iPhone: video picking, playback and saving aren't built yet.

## If something fails

Send me:
1. **What you did and what you saw** (a screenshot helps).
2. **Logcat:** open **Logcat** at the bottom of Android Studio, choose your phone, type `ClipforgeApi` in the
   search box, and copy the lines. For a crash, search `FATAL` instead.
3. **Server log:** the last 20 lines of the Run panel.
4. If the app didn't build: the first error from the **Build** panel.
