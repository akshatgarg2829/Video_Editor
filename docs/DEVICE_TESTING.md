# Testing on a real phone

Everything built since the sign-up API, as a checklist to try on a real Android phone. Each test says
what to do, what you should see on the phone, and what the server log (the Run panel in Android Studio)
should show. Tick the box when it works. If something doesn't, see "If something fails" at the end.

Use the branch **`feature/captions`**: it contains everything below. `main` has everything except captions.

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
  - Phone: the Processing screen goes through the steps (Analysing → Finding silences → Planning the cuts →
    Cutting, reframing & rendering → Writing captions → Saving).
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
  - Processing shows the **Writing captions** step.
  - Log: `Job …: N caption line(s), language en` before `Job … done`.
- [ ] Open it in the Editor and play: the spoken line appears over the bottom of the video, changing with
  the speech and disappearing in pauses.
- [ ] Tap the **Captions** tool at the bottom:
  - "Show on video" switch with the number of lines, then the list of lines with their start times.
  - The line being spoken is highlighted and the list scrolls to keep it in view.
  - Tap a line → the video jumps to it. Log: `200 OK: GET - /api/v1/media/…/captions`.
  - Switch **Show on video** off → the text over the video disappears; the list still highlights.
  - Tap **AI suggestions** (top right of the panel) → back to the suggestions.
- [ ] An edit made with Auto captions **off** → the Captions panel says the video has no captions.
  Log: `404 Not Found: GET - /api/v1/media/…/captions` (expected).
- [ ] A sample project → "Captions appear here once the project has a real video."
- [ ] psql: `SELECT start_ms, end_ms, text FROM caption_segments ORDER BY media_id, position;`
- [ ] (Optional) Remove `WHISPER_MODEL`, restart the server (log: `Captions: off`), make an edit with captions
  on → the edit still finishes, just without captions.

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
- Captions are shown over the video in the app; they aren't burned into the video file yet.
- Music, AI suggestions, Reports, Export and the other editor tools (Trim, Music, Text, Crop) are still sample data.
- iPhone: video picking and playback aren't built yet.

## If something fails

Send me:
1. **What you did and what you saw** (a screenshot helps).
2. **Logcat:** open **Logcat** at the bottom of Android Studio, choose your phone, type `ClipforgeApi` in the
   search box, and copy the lines. For a crash, search `FATAL` instead.
3. **Server log:** the last 20 lines of the Run panel.
4. If the app didn't build: the first error from the **Build** panel.
