# Clipforge API (server)

The backend for the Clipforge app, written in Kotlin with [Ktor](https://ktor.io).
Right now it has **sign-up**, **login**, **"who am I"** (`/auth/me`, protected by the
access token) and **refresh tokens** (`/auth/refresh`, `/auth/logout`) so users stay logged in
for weeks, and the **projects API** (`/projects`), the first video endpoint. Everything is
stored in a **PostgreSQL** database. It is written to be read and learned from, so every file is small and commented.

## Set up the database (once)

1. **Install PostgreSQL** from https://www.postgresql.org/download/ (on Windows, the EDB installer).
   Keep port **5432**, write down the password you choose for the `postgres` user, and keep
   **pgAdmin** selected. Skip Stack Builder at the end.
2. **Create the app's own database and user.** Open **pgAdmin**, expand *Servers*, log in
   with your `postgres` password, right-click the **postgres** database → **Query Tool**,
   paste this and press **Execute (F5)**:

   ```sql
   CREATE USER clipforge WITH PASSWORD 'clipforge';
   CREATE DATABASE clipforge OWNER clipforge;
   ```

   (Or in the *SQL Shell (psql)* app, log in as `postgres` and paste the same two lines.)

That's all. You don't create any tables yourself: the server creates them on its first start.
These login details are only for your own computer; a real server uses secret ones (see Settings).

## Run it

From the project root:

```bash
./gradlew :server:run
```

You'll see `Database ready: 1 new migration(s) applied` (the first time) and then
`Responding at http://...:8080`. In Android Studio you can also open
`server/src/main/kotlin/com/clipforge/server/Application.kt` and press the green ▶ next to `fun main()`.

Check it's up: open http://localhost:8080/health in a browser. You should see `{"status":"ok"}`.

## Try the login API

A demo account is created when the server starts:

| Email | Password |
|---|---|
| `demo@clipforge.ai` | `Clipforge@123` |

```bash
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"demo@clipforge.ai","password":"Clipforge@123"}'
```

You can also use Postman or Insomnia. The requests in `server/requests/login.http`
run with one click (▶) in IntelliJ IDEA Ultimate; in Android Studio, which has no HTTP
client built in, copy them into Postman or use the curl command above.

### What it returns

**200 OK**, correct email and password:
```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiIs...",
  "tokenType": "Bearer",
  "expiresIn": 3600,
  "user": { "id": "usr_demo_001", "name": "Demo Creator", "email": "demo@clipforge.ai" }
}
```

Every error has the same shape: `code` is for the app's code to check, and `message` can be shown to the user.

| Status | `code` | When |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Empty or badly formed email, empty or too-long password. `fieldErrors` says which field. |
| 400 | `INVALID_BODY` | The body isn't JSON, or a field is missing. |
| 401 | `INVALID_CREDENTIALS` | Wrong email **or** wrong password (on purpose, we never say which). |
| 429 | `TOO_MANY_REQUESTS` | More than 5 attempts in 60 seconds from the same address. |
| 404 | `NOT_FOUND` | No API at that address. |
| 500 | `INTERNAL_ERROR` | A bug on the server. The details go to the server log only. |

## The database, in short

```
AuthService → UserRepository (interface)
                 └─ DatabaseUserRepository  →  Exposed  →  HikariCP pool  →  PostgreSQL
```

- **PostgreSQL** stores the data in tables. Our first table is `users`
  (id, name, email, password_hash, created_at).
- **Flyway migrations**: the tables are defined in SQL files in
  `src/main/resources/db/migration` (`V1__create_users.sql`, later `V2__...`). At every start
  Flyway runs the files that haven't run yet and records them in `flyway_schema_history`.
  **Never edit a file that already ran; add a new one.**
- **HikariCP** keeps a few database connections open and reuses them (opening one is slow).
- **Exposed** lets us write queries in Kotlin: `UsersTable.selectAll().where { UsersTable.email eq email }`.
  `db/Tables.kt` describes the tables for it.
- **Transactions**: `db.query { ... }` runs database code as one unit (all or nothing) on a
  background thread, so slow database calls don't block other requests.
- **Demo account**: `DemoUser.ensureExists` adds `demo@clipforge.ai` if it's missing, so the
  app works on an empty database.

See your data in pgAdmin: *Servers → PostgreSQL → Databases → clipforge → Schemas → public →
Tables → users*, right-click → **View/Edit Data → All Rows**. The password column holds a
bcrypt hash, never the password.

## Try the sign-up API

```bash
curl -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{"name":"Ravi Kumar","email":"ravi@example.com","password":"secret-123"}'
```

| Status | Body / `code` | When |
|---|---|---|
| **201 Created** | Same as a login: `accessToken`, `user`... The new user is logged in straight away. | Account created |
| 400 | `VALIDATION_FAILED` + `fieldErrors` | Empty name, bad email, password shorter than 8 or longer than 72 characters |
| 409 Conflict | `EMAIL_TAKEN` | An account with this email already exists (any upper/lower case) |
| 429 | `TOO_MANY_REQUESTS` | More than 5 sign-ups in 60 seconds from the same address |

Rules worth knowing:
- The name is trimmed and the email is lowercased before saving.
- The duplicate check happens twice: once in `AuthService` (quick, gives a clear answer) and
  once by the database's `UNIQUE` rule on `users.email` (catches two sign-ups at the same
  moment). `DatabaseUserRepository` turns the database's "unique violation" error (SQL code
  `23505`) into `EmailAlreadyRegisteredException`.
- New user ids look like `usr_8bd55ede98ff48cd8425130f4b861fd5` (a random UUID).

## Try `GET /api/v1/auth/me` (needs a token)

Copy the `accessToken` from a login or sign-up reply, then:

```bash
curl http://localhost:8080/api/v1/auth/me -H "Authorization: Bearer PASTE_THE_TOKEN_HERE"
```

| Status | When |
|---|---|
| **200** `{"id","name","email"}` | The token is valid |
| 401 `UNAUTHORIZED` | No token, a changed/forged token, an expired one (after 1 hour), or the account no longer exists |

How it's protected (`plugins/Security.kt`): Ktor's **Authentication** plugin checks the token
*before* the route runs. It verifies the signature with `JWT_SECRET` (so nobody can make or
change a token without the secret), the issuer, the audience and the expiry time. Routes put
inside `authenticate(JWT_AUTH) { ... }` only run for valid tokens, and read the user id with
`call.principal<JWTPrincipal>()!!.subject`. Every future private API (projects, uploads...) is
protected the same way.

## How a request flows through the code

```
App / curl
   │  POST /api/v1/auth/login   {"email": "...", "password": "..."}
   ▼
plugins/          Run on every request: JSON parsing, logging, rate limit, error handling
   ▼
routes/AuthRoutes.kt      HTTP layer: read the JSON into LoginRequest, call the service,
   │                      turn the result into a status code + JSON
   ▼
auth/AuthService.kt       Business rules: validate, find the user, check the password,
   │                      create a token. Knows nothing about HTTP.
   ├──▶ auth/UserRepository.kt   Where users are stored (PostgreSQL, see DatabaseUserRepository)
   ├──▶ auth/PasswordHasher.kt   bcrypt: check the password against the stored hash
   └──▶ auth/TokenService.kt     Create the JWT access token
```

This is the same layering as the app: routes ≈ screens, service ≈ use cases,
repository ≈ data layer. Each layer only talks to the one below it, through an interface,
so each can be tested and replaced on its own.

## Refresh tokens: staying logged in for weeks

An access token lasts **1 hour** on purpose: a JWT can't be cancelled, so a stolen one should
stop working soon. To avoid asking for the password every hour, login and sign-up also return a
**refresh token** that lasts **30 days**:

```json
{ "accessToken": "eyJ...", "expiresIn": 3600, "refreshToken": "q0H3...", "refreshExpiresIn": 2592000, "user": { ... } }
```

When the app gets a 401, it swaps the refresh token for new tokens, then repeats the request:

```bash
curl -X POST http://localhost:8080/api/v1/auth/refresh -H "Content-Type: application/json" -d '{"refreshToken":"PASTE_IT_HERE"}'
```

| Status | When |
|---|---|
| **200** | Same shape as login: a new access token **and a new refresh token** |
| 401 `INVALID_REFRESH_TOKEN` | Unknown, expired (30 days unused), already used, or logged out |
| 429 | More than 30 refreshes a minute from one address |

`POST /api/v1/auth/logout` with the same body answers **204** and ends that login on the server.

How it works (`auth/RefreshTokenService.kt`):

- **Random, not a JWT.** 32 random bytes. It means nothing on its own; the server looks it up,
  which is what lets logout cancel it.
- **Only the hash is stored** (`refresh_tokens.token_hash`, SHA-256), like passwords. A copy of the
  table is useless to a thief.
- **Rotation.** Each refresh token works **once**; every refresh hands out a new one. Using the app at
  least once every 30 days keeps you logged in for good.
- **Reuse detection.** Tokens from one login share a `family_id`. If an already-used token comes
  back, someone copied it, so the whole family is cancelled and that device must log in again.
  Other devices stay logged in.

See it in the database:

```sql
SELECT id, user_id, family_id, expires_at, revoked_at FROM refresh_tokens ORDER BY created_at DESC;
```

To try expiry quickly, run the server with `JWT_TTL_SECONDS=60`: after a minute `/auth/me` gives 401,
and `/auth/refresh` gets a working token again.

## The projects API

A project is one video a user is editing. All five endpoints need a login (`Authorization: Bearer <accessToken>`),
and each user only ever sees their own projects (`routes/ProjectRoutes.kt`, `projects/ProjectService.kt`).

| Method and path | Does | Answers |
|---|---|---|
| `GET /api/v1/projects` | List mine, most recently changed first | 200 `{"projects":[...]}` |
| `POST /api/v1/projects` | Create one | 201 the project · 400 invalid fields |
| `GET /api/v1/projects/{id}` | Read one | 200 · 404 |
| `PATCH /api/v1/projects/{id}` | Change only the fields sent | 200 · 400 · 404 |
| `DELETE /api/v1/projects/{id}` | Delete one | 204 · 404 |

One project looks like this:

```json
{ "id": "prj_9b2c...", "title": "Valorant Ace Montage", "type": "gaming", "status": "ready",
  "aspectRatio": "landscape", "durationSeconds": 192, "sourceDurationSeconds": 3605,
  "createdAt": "2026-12-12T09:00:00Z", "updatedAt": "2026-12-12T09:00:00Z" }
```

- `type`: `youtube`, `shorts`, `gaming`, `podcast`. `status`: `draft`, `editing`, `ready`.
  `aspectRatio`: `landscape`, `portrait`, `square`. Any other word gets 400.
- **Creating:** `title`, `type` and `sourceDurationSeconds` are required; the rest have defaults.
- **PATCH** changes only what you send: `{"status":"ready"}` leaves the title alone. `title`, `status`
  and `durationSeconds` can be changed.
- **Someone else's project answers 404, not 403.** "Forbidden" would confirm that the id exists.
- **The list is wrapped** in `{"projects": [...]}` so paging can be added later without breaking older apps.
- The demo account gets six sample projects (`projects/DemoProjects.kt`).

Try it (PowerShell: use `curl.exe`; put the token from a login reply in place of TOKEN):

```bash
curl http://localhost:8080/api/v1/projects -H "Authorization: Bearer TOKEN"
curl -X POST http://localhost:8080/api/v1/projects -H "Authorization: Bearer TOKEN" -H "Content-Type: application/json" -d '{"title":"My first project","type":"youtube","sourceDurationSeconds":600}'
```

In psql: `SELECT id, user_id, title, status, updated_at FROM projects ORDER BY updated_at DESC;`

## Uploading videos

Videos are big, so they never travel inside a JSON request. Uploading takes three calls:

1. **Ask for an upload link.** `POST /api/v1/uploads` (login needed) with the file's details:
   ```json
   {"fileName": "clip.mp4", "contentType": "video/mp4", "sizeBytes": 3000, "durationSeconds": 12}
   ```
   The server checks them (a video type, at most `MAX_UPLOAD_MB`), saves a **pending** row in the
   `media` table, and answers `201` with the media and a **presigned link**: a URL that allows
   exactly one upload, of exactly that size and type, for one hour.
2. **Send the file to the link.** `PUT <upload.url>` with the file as the body and the headers from
   `upload.headers`. No token: the link's signature is the permission.
3. **Confirm.** `POST /api/v1/uploads/{id}/complete` (login needed). The server checks the file is
   really in storage with the announced size, then marks the media **ready** (`200`). Too early or
   too few bytes gives `409 UPLOAD_INCOMPLETE`.

`GET /api/v1/media/{id}` reads one media file. Other users' media answers `404`.

Try it with curl (Git Bash or a Mac/Linux terminal; `TOKEN` from a login):
```bash
curl -s localhost:8080/api/v1/uploads -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" -d '{"fileName":"clip.mp4","contentType":"video/mp4","sizeBytes":3000}'
```
```bash
curl -X PUT "http://localhost:8080<upload.url from the answer>" -H "Content-Type: video/mp4" --data-binary @clip.mp4
```
```bash
curl -s -X POST localhost:8080/api/v1/uploads/<media id>/complete -H "Authorization: Bearer $TOKEN"
```
(The file must be exactly `sizeBytes` long.)

### Where the files go

| `STORAGE` | Files are kept in | Upload link points at |
|---|---|---|
| not set (default) | the folder `UPLOAD_DIR` (default `server/uploads/`) | this server: `PUT /api/v1/storage/...`, checked with an HMAC signature |
| `s3` | an S3 bucket (MinIO, Cloudflare R2, Amazon S3, ...) | the bucket itself, signed with AWS Signature V4; the video never touches this server |

The default needs nothing installed. To try real S3-style storage on your computer, run
**MinIO** (free): download `minio.exe` from min.io, start it with `minio.exe server C:\minio-data`,
open http://localhost:9001 (login `minioadmin` / `minioadmin`), create a bucket
`clipforge-uploads`, then start this server with:
```
STORAGE=s3
S3_ENDPOINT=http://localhost:9000
S3_ACCESS_KEY=minioadmin
S3_SECRET_KEY=minioadmin
```
For a phone uploading to MinIO on your computer, also run `adb reverse tcp:9000 tcp:9000`.

## The AI edit engine

Starting an AI edit creates a **job**. It waits in the `edit_jobs` table until a background worker
inside this server runs it through the **AI edit engine** (`engine/`), in three steps:

| Stage (`stage`) | Progress | What happens | Code |
|---|---|---|---|
| `analysing` | 0–15 % | One FFmpeg pass measures **loudness** and **motion** every half second, finds **silences** and **scene changes** | `MediaAnalyzer` |
| `transcribing` | 15–45 % | Whisper writes down **every word with its timing** (and how sure it is) | `SpeechRecognizer` |
| `planning` | 45–50 % | Scores every moment and decides the edit (below) | `EditPlanner`, `PromptReader`, `EditStyle` |
| `rendering` | 50–95 % | One FFmpeg run: cuts, zooms, flashes, reframing, colour, clean sound, music, captions | `FfmpegRenderer`, `MusicSynth`, `CaptionBuilder` |
| `saving` | 95–100 % | Stores the video, its captions, a thumbnail of the best moment and the summary | `jobs/JobWorker.kt` |

The footage's measurements are saved (`analysis/...` in storage), so **re-edits and exports of the
same video skip analysing and transcribing** and finish in a fraction of the time.

### How it decides (the "model")

It's a scoring model written by hand, not a neural network trained on data: every half second gets
a score from things that make a moment worth watching:

- **Loudness** compared with the rest of the video, and **sudden jumps** in volume (a shot, an
  explosion, a shout: 6 dB above the seconds around it).
- **Motion**: how much the picture changes.
- **Speech**: someone is talking.
- **Excited words**: "let's go", "headshot", "ace", "clutch", "no way", "bhai", "kya baat", "jeet"…
- **Words from the prompt**: "best kills" looks for "kill", "headshot", "ace"…; "the part about
  pricing" looks for "pricing".

The footage is split into **units**: spoken sentences, and the stretches between them. A stretch with
nobody talking, little sound and a still picture is **dead time** (for gameplay: a still picture with
flat sound, like menus, loading and waiting).

Then the **edit type** decides how to use the scores (`EditStyle.kt`):

| Type | Edit | Pauses kept | Captions | Look | Music | Effects |
|---|---|---|---|---|---|---|
| YouTube | everything worth keeping, tightened | 0.5 s | classic subtitles | natural | chill | gentle punch-ins every few sentences, zooms on peaks |
| Shorts | the best moments, ~35 % of the video, max 60 s | 0.25 s | **bold word-by-word** | vivid | energetic | zooms, white flash between jumps |
| Gaming | a highlight reel (~30 %), or everything minus dead time if you ask to "remove the boring parts" | 0.4 s | bold | vivid | energetic, quieter | zooms on gunfire/peaks, flashes; vertical videos keep the **whole gameplay over a blurred copy** so the HUD isn't cropped |
| Podcast | everything worth keeping | 0.6 s | classic | natural | calm | slow punch-ins |

**Gameplay** (Valorant, The Division, Clash of Clans…) is never silent, so loudness alone can't
find the fights. The analysis also listens every tenth of a second for **bursts**: sounds that jump
9 dB above the second before them (gunshots, explosions, the kill sound). A dense run of bursts is a
fight, and for Gaming it counts as much as everything else together. A gaming reel then keeps only
moments that stand out from the rest of the match (at least 20 s), and never keeps more than 60 %
of the footage unless the prompt names a length ("make it 3 minutes"), so picking "10 min" in the
app for a 4-minute match still gives a reel. Captions for gameplay keep only words Whisper is sure
of (≥ 0.5) that are part of real talking: a lone word between gunshots is game sound, and with
fewer than 6 such words there's no commentary, so no captions. (Saved analyses from before this
are measured again automatically: the cache key ends in `_a2`.)

Inside what's kept it cuts **filler words** ("um", "uh", "hmm"), **stutters** ("I I think") and long
pauses. If there's a target length, a reel takes the best moments until it's reached; a full edit
drops its weakest sentences first.

**The prompt** (`PromptReader.kt`) understands, in English and Hinglish: lengths ("30 seconds",
"2 min", "under a minute"), pace ("fast", "tight", "calm"), music on/off and its mood ("calm
music"), captions on/off, zooms on/off, colour looks (cinematic, vivid, warm, black and white,
natural), "keep the intro", "remove the boring/loading/menu parts", highlights ("best moments",
"kills", "funny", "wins", "clutch", "three stars"), topics ("the part about X"), game names
(Valorant, Clash of Clans, The Division Resurgence, BGMI, Free Fire…) and the spoken language ("hindi").

**Sound**: noise cleanup for voices (`afftdn`), and every edit is levelled to **-14 LUFS**, the
loudness YouTube plays at. **Music** is composed by `MusicSynth` for each edit (royalty-free, no
copyright claims) and gets quieter whenever someone talks (`sidechaincompress`).

**Captions** are made from the words that survived the cut, moved to where they now play, and
burned into the video with FFmpeg's `subtitles` filter (needs a build with libass; the gyan.dev
builds have it). If FFmpeg can't draw them, the app shows them instead.

**Summary**: the engine explains the edit ("Cut 0:13 (30%)", "Removed 2 filler words"…), lists the
best moments, writes a title (the topic the video announces, e.g. "How I Edit My Videos", or
"Valorant Highlights: The Best Moments"), a description and tags, and **suggests another version**
(add music, captions, a vertical Short, zooms, colour…). The app shows these in the Editor; applying
one re-runs the edit with that change.

### The optional Claude planner

Set `ANTHROPIC_API_KEY` and the engine also asks **Claude** (Anthropic's large language model) to
choose the moments from the transcript and the scores, following the prompt with full
understanding, and to write the title and description. Only text is sent (what's said, the scores and
the prompt), never the video. If anything goes wrong, the built-in planner's edit is used. The log
says `Edit planner: Claude (...)`. Turn it off with `EDIT_PLANNER=local`; pick the model with
`CLAUDE_MODEL` (default `claude-opus-5-5`). This costs money per edit on your Anthropic account.

Thumbnails: a frame of the footage when the edit starts, then the **best moment** of the finished
edit. Because progress is saved in the database, it survives the app being closed. If the server
stops mid-edit, the job goes back to the queue on the next start.

### Install FFmpeg (once)

**Windows:**
1. Download a build from https://www.gyan.dev/ffmpeg/builds/: **ffmpeg-release-essentials.zip**.
2. Unzip it to `C:\ffmpeg` (so that `C:\ffmpeg\bin\ffmpeg.exe` exists).
3. Add `C:\ffmpeg\bin` to **Path**: Start → "Edit the system environment variables" →
   Environment Variables → *User variables* → Path → Edit → New → `C:\ffmpeg\bin` → OK.
4. **Restart Android Studio**, then check in its Terminal: `ffmpeg -version`.

If you'd rather not change Path, set `FFMPEG_PATH=C:\ffmpeg\bin\ffmpeg.exe` and
`FFPROBE_PATH=C:\ffmpeg\bin\ffprobe.exe` in the run configuration instead.
Without FFmpeg the server still starts; jobs fail with "The video tools (FFmpeg) aren't installed on the server."

**Mac:** `brew install ffmpeg`. **Linux:** `sudo apt install ffmpeg`.

### Try it with curl

After uploading a video (above) and creating a project:
```bash
curl -s -X POST localhost:8080/api/v1/jobs -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" -d '{"projectId":"<project id>","mediaId":"<media id>","aspectRatio":"portrait","targetSeconds":60,"removeSilences":true}'
```
```bash
curl -s localhost:8080/api/v1/jobs/<job id> -H "Authorization: Bearer $TOKEN"
```
Repeat the second command to watch `stage` and `progress` change. When `status` is `done`,
`outputMediaId` is the edited video, saved under `uploads/media/<user id>/`.

| Answer | When |
|---|---|
| `201 Created` | Job queued |
| `400 VALIDATION_FAILED` | Brief over 2000 characters, or `targetSeconds` not between 5 and 43200 |
| `404 PROJECT_NOT_FOUND` / `MEDIA_NOT_FOUND` / `JOB_NOT_FOUND` | Doesn't exist, or belongs to someone else |
| `409 MEDIA_NOT_READY` | The upload hasn't been completed yet |

In psql:
```sql
SELECT id, status, stage, progress, error FROM edit_jobs ORDER BY created_at DESC;
```

The prompt (`brief`) is stored but not used yet: captions, music, highlights and B-roll need AI
models and come in later steps. Only one job runs at a time.

## Suggestions, re-edits, exports, notifications, reports, account

| Method and path | Does |
|---|---|
| `GET /api/v1/projects/{id}/edit` | what the AI did: summary, best moments, title, tags, suggestions |
| `POST /api/v1/projects/{id}/reedit` `{"changes":{"music":"true"}}` | edit again with a suggestion applied (fast: reuses the analysis) |
| `POST /api/v1/projects/{id}/export` `{"quality":"uhd","fps":60}` | render the edit at 720p (`hd`), 1080p (`fullhd`) or 4K (`uhd`), 30 or 60 fps |
| `GET /api/v1/media/{id}/download` | a 1-hour link to save the file, and its name |
| `GET /api/v1/notifications`, `POST /api/v1/notifications/read` | "Your edit is ready", "Export ready"… |
| `GET /api/v1/reports?period=week\|month\|year` | edits per day/week/month, dead time cut, Shorts made, render time, edits by type, storage |
| `GET /api/v1/me/usage` | plan, AI minutes used this month (minutes of footage edited), storage |
| `PATCH /api/v1/me` `{"name":"..."}` | change your name |
| `POST /api/v1/me/password` `{"currentPassword":"...","newPassword":"..."}` | change your password; other phones are signed out (wrong password: 403) |
| `DELETE /api/v1/me` `{"password":"..."}` | delete the account, its projects, videos and files |
| `POST /api/v1/auth/forgot-password` `{"email":"..."}` | email a 6-digit code (always answers the same, so nobody can find out who has an account) |
| `POST /api/v1/auth/reset-password` `{"email","code","newPassword"}` | set a new password; the code works once, for 30 minutes, 5 tries |

**Emails** go through any SMTP server when `SMTP_HOST` is set (Gmail with an app password, Brevo,
Mailgun, Amazon SES…). Without it, the email is written to the server log, so on your computer you
can read the codes there. Three kinds go out:

- **Codes:** "forgot password" and "confirm your email" (sent after sign-up).
- **Notifications:** every "Your edit is ready", "Export ready" and "Your edit didn't finish" also goes
  by email (plain text plus a dark HTML version), unless the user turned **Email me when edits are
  ready** off in Profile. They're sent in the background (`notifications/Notifier.kt`), so a slow mail
  server never holds up an edit.

Gmail example (use an **app password**, not your normal one: Google Account → Security → App passwords):
`SMTP_HOST=smtp.gmail.com SMTP_PORT=587 SMTP_USER=you@gmail.com SMTP_PASSWORD=<app password> MAIL_FROM=you@gmail.com`

## The Editor's tools, versions and project extras (`routes/StudioRoutes.kt`)

| Method and path | Does |
|---|---|
| `GET /api/v1/projects/{id}/timeline` | the current version's clips (footage times, speed, zoom), caption style/look/corrections, text items, music; the footage's sound wave, a filmstrip picture, the caption lines, and links to the original footage ("before") and the edit ("after") |
| `POST /api/v1/projects/{id}/manual` (body: the timeline) | render a hand-made version: trim/split/delete/reorder clips, 0.25–4× speed, caption text, font, colour, size and position, text items (title, Subscribe button, name strip, arrow, label), music mood, volume and start. Reuses the analysis, so it's quick |
| `GET /api/v1/projects/{id}/versions`, `POST …/versions/{job}/restore` | every finished version; make an older one current (shown, played and exported) |
| `POST /api/v1/projects/{id}/duplicate` | a copy of the project with its current version |
| `POST /api/v1/projects/delete` `{"ids":[…]}` | delete several projects |
| `POST /api/v1/projects/{id}/variants` `{"type":"shorts"}` | the same footage edited for another format, as a new project (a Short is vertical, 60 s, with captions) |
| `POST /api/v1/projects/{id}/cover` `{"atSeconds":12,"text":"INSANE CLUTCH","look":"gaming"}` | a 1280×720 (or 1080×1920) cover picture with big text, as a download link |
| `PATCH /api/v1/projects/{id}` | now also `folder`, `publishTitle`, `publishDescription`, `publishTags` |
| `GET /api/v1/jobs/estimate?mediaIds=a,b&captions=true` | AI minutes it will use, minutes left, rough processing time |
| `POST /api/v1/jobs/{id}/cancel` | stop a queued or running edit (FFmpeg and Whisper are stopped too) |
| `POST /api/v1/jobs` | now also `extraMediaIds` (up to 8 more clips, joined in order before the AI edits) and `language` |

## Account extras and purchases (`routes/MeRoutes.kt`)

| Method and path | Does |
|---|---|
| `GET /api/v1/me/profile` | name, email, confirmed or not, photo link, plan, AI minutes, storage, Google linked, settings |
| `GET`/`PUT /api/v1/me/settings` | email notifications, Wi-Fi-only uploads, default export quality and frame rate, caption style and language, first-use tips |
| `PUT /api/v1/me/avatar` (the image bytes, `Content-Type: image/jpeg`) · `DELETE` | profile photo (JPEG/PNG/WebP, up to 5 MB) |
| `POST /api/v1/me/verify-email/send`, `POST /api/v1/me/verify-email` `{"code":"123456"}` | confirm the email address |
| `GET /api/v1/auth/config` | the Google client id for the app's sign-in sheet, and whether purchases are on |
| `POST /api/v1/auth/google` `{"idToken":"…"}` | sign in with Google. The ID token is checked against Google's public keys, issuer, audience (`GOOGLE_CLIENT_IDS`) and expiry; the same Google account always finds the same user, and an existing account with the same email is linked |
| `POST /api/v1/billing/google` `{"productId","purchaseToken"}` | a Google Play subscription becomes **Pro** after the server checks it with the Google Play Developer API |

**Plans:** Free has 120 AI minutes a month (minutes of footage edited; re-editing a video already
counted is free), 1080p export and 10 GB; Pro has 1,500 minutes, 4K and 200 GB. Over the limit, starting
an edit answers **402** (`QUOTA_EXCEEDED`), and 4K on Free answers 402 (`PLAN_REQUIRED`).

## Caption training data (`training/CaptionTraining.kt`, `routes/TrainingRoutes.kt`)

For training better (e.g. Hinglish) captions on your own voice: see `training/whisper-hinglish/README.md`.
With `TRAINING_COLLECT_EMAILS=you@example.com`, the server keeps every caption line you **correct** in
the hand editor (when you render), and every line of a version where you tap **These captions are
correct**. Only the listed accounts are collected; nobody else's speech is kept.

| Method and path | Does |
|---|---|
| `GET /api/v1/training/captions` | how many examples, how many corrected/confirmed, seconds of speech |
| `GET /api/v1/training/captions/export` | a zip: `audio/<id>.wav` (16 kHz mono) and `metadata.jsonl` (file, text, language) |
| `DELETE /api/v1/training/captions` | forget them all |
| `POST /api/v1/projects/{id}/captions/confirm` | keep every caption line of the current version |

### Setting up Google sign-in (once)
1. In Google Cloud Console → APIs & Services → Credentials, create an **OAuth client ID** of type
   **Web application** (its id is what the app asks Google for), and one of type **Android** with the
   app's package name `com.clipforge.app` and your signing key's SHA-1.
2. Start the server with `GOOGLE_CLIENT_IDS=<the web client id>`.

### Setting up Google Play purchases (once)
1. In Play Console, create subscriptions `clipforge_pro_monthly` and `clipforge_pro_yearly` (or set
   `PLAY_PRODUCT_IDS`).
2. Create a Google Cloud **service account**, give it access in Play Console (Users and permissions →
   "View financial data, orders"), download its JSON key, and start the server with
   `GOOGLE_PLAY_SERVICE_ACCOUNT=/path/to/key.json` (and `GOOGLE_PLAY_PACKAGE` if the package differs).
3. To try the flow before that, `BILLING_TEST_MODE=true` accepts purchase tokens starting with `test-`.
   Never turn it on for real users.

### Setting up push notifications (once)
"Your edit is ready" also arrives as a phone notification, with **Firebase Cloud Messaging** (free).
1. In the [Firebase console](https://console.firebase.google.com), **Add project** (Google Analytics
   isn't needed), then **Add app → Android** with the package name `com.clipforge.app`.
2. Download **google-services.json** and put it in `composeApp/` (next to `build.gradle.kts`). It's
   in `.gitignore`. Rebuild the app: without this file the app builds fine but push stays off.
3. Project settings → **Service accounts** → **Generate new private key**. Keep the JSON file
   private (never commit it), and start the server with `FIREBASE_SERVICE_ACCOUNT=/path/to/key.json`.
   The log says `Push notifications: on (Firebase project …)`.

How it works: after login the app asks Firebase for this phone's token and sends it to
`POST /api/v1/me/devices`; when an edit or export finishes (or fails), the server sends a push to
every phone on the user's list (`notifications/Push.kt`), unless they turned notifications off in
Profile. Logging out removes the phone first (`DELETE /api/v1/me/devices/{token}`); tokens Firebase
says are gone are forgotten. Tapping the notification opens that project in the Editor.

## Watching a video (playback)

The Editor asks which video to show for a project:
```bash
curl -s localhost:8080/api/v1/projects/<project id>/playback -H "Authorization: Bearer $TOKEN"
```
The answer names the newest finished AI edit (`"edited": true`), or the original upload while
no edit has finished (`"edited": false`), with a `url` that works for one hour **without** a login
header: the signature in the link is the permission, like upload links. A project with no video
(e.g. the demo samples) gets `404 NO_VIDEO`.

The link supports **Range requests** (`Range: bytes=1000-1999` → `206 Partial Content`): players
ask for the piece they need, so they can start before the whole file has arrived and jump to any
moment. With `STORAGE=s3` the link is a presigned S3 `GET` and the video never passes through this server.

Try it: paste the `url` (with `http://localhost:8080` in front) into VLC → *Media → Open Network Stream*.

## Scene detection (what's in each piece of the video)

While it measures sound and motion, the analysis also saves pictures of the video (2 a second,
1280 px on the long side; 1 a second over 3 minutes, 1 every 2 s over 15 minutes) from the **same decode**,
and looks at each one (`engine/vision/`):

| Check | How | Needs |
|---|---|---|
| **Brightness** and **sharpness** | measured in Kotlin: average brightness, and how much fine detail there is (the "variance of the Laplacian") | nothing |
| **Objects**: people, cars, motorcycles, bicycles, buses, trucks, dogs… (the 80 COCO kinds) | the **YOLOX-S** model (Megvii, Apache 2.0) run on the CPU with ONNX Runtime, on the whole frame **and on overlapping square tiles** of it, so small, far-away things (a bike down the road) are found too | `VISION_MODEL` |
| **Sideways** (the phone was turned while recording) | when hardly anything is found the right way up, the frame is also tried turned both ways; if things are clearly found turned, for 1.5 s or more, that stretch is sideways | `VISION_MODEL` |

The result is a list of half-second pieces (`SceneTimeline`): what's in each, how bright, how sharp,
sideways or not. It's saved with the analysis, so re-edits don't look again.

**Bad shots are cut** from every AI edit: stretches of at least a second that are **too dark**
(darker than 0.07, or much darker than the rest of the video: pointing at a desk or a curtain),
**blurry** (far less detail than the rest: a whip pan) or **sideways**. Each is judged against the
video's own usual level, so a night video isn't "dark" everywhere. If cutting them would leave less
than 30 % of the edit, they stay and "What the AI did" says so. Scraps under a second between two
cut shots go too. "What the AI did" also lists what was seen: `Saw in the video: car (0:13), person (0:10)`.

These pieces are what prompt-driven editing works with (next section).

**Limits:** the model sometimes names a wrong kind (tall buildings as a "train"); it knows the 80
COCO kinds only (no trees, roads or sky yet); sideways needs something it can recognise in the
picture. On a CPU, decoding 4K 60 fps phone video takes about as long as the video itself, and the
detection (whole frame + 3 tiles) adds roughly 0.3–0.5 s per picture.

### Set up object detection (once)
1. Download **yolox_s.onnx** (36 MB) from the YOLOX releases on GitHub:
   https://github.com/Megvii-BaseDetection/YOLOX/releases/download/0.1.1rc0/yolox_s.onnx
   and save it as, for example, `C:\clipforge-models\yolox_s.onnx`.
2. Add `VISION_MODEL=C:\clipforge-models\yolox_s.onnx` to the server's environment variables.
   The log says `Scene detection: on (objects with yolox_s.onnx, …)`. Optional: `VISION_THREADS`
   (CPU threads, default half the cores). Without the model, the dark/blurry checks still run.
3. Each analysis then logs a line like `Seen: car 12 s, person 9 s; bad shots: 2.8–9.3 s turned sideways`.

## Prompt-driven editing (type, description, skills)

Every AI edit now goes through four steps before the usual planning:

**1. What kind of footage is it?** (`engine/VideoKind.kt`) gameplay, talking/podcast, vlog,
street/outdoor, or everyday recording, from what's heard and seen: Gaming picked or a game named →
gameplay; no real-world objects but lots of gunfire → gameplay; talking ≥ 50 % with a steady camera →
talking; talking ≥ 20 % → vlog; vehicles in ≥ 30 % of the pieces → street; else everyday.
"What the AI did" starts with `Video type: street or outdoor recording (vehicles in 92% of the video, …)`.

**2. Its skill** (`src/main/resources/skills/<kind>.md`): settings between `---` lines, then plain
instructions. Settings: `mode` (keep / highlights; used for YouTube edits, Shorts and Gaming stay
reels), `cut_bad_shots`, `max_pause`, `denoise`, `action_weight`, `pre_roll`, `post_roll`,
`min_word_confidence`, `music` (calm/chill/energetic/none). The instructions go to the Claude planner
when it's on. To change them without rebuilding, copy the files into a folder and set `SKILLS_DIR`.

**3. The description as a command** (`engine/EditCommand.kt`): *remove* or *keep only* the parts with
something, *mute* the video's own sound, *clean noise*. Understood without AI (English and Hinglish):

| Say | Becomes |
|---|---|
| "remove the section when the bike comes", "bike wala part hata do" | remove every piece with a motorcycle or bicycle |
| "only the part when the shot is fired… remove all the extra part" | keep only the gunshots (0.5 s before, 1.2 s after each) |
| "sirf car wale parts rakho", "show only the part with people" | keep only the pieces with cars / people |
| "remove the background audio", "mute it", "awaaz hatao" | the video's own sound is left out (music, if on, stays) |
| "remove the background noise" | noise cleanup on (also for gameplay), sound kept |
| "1 second before and 2 seconds after" | the time kept around each part |

Names: bike/scooter/scooty → motorcycle, cycle → bicycle, gaadi/taxi → car, lorry/tempo → truck,
people/aadmi/log → person, kutta → dog, and every COCO name itself. Things it can't see yet (trees,
roads, autos) are named in "What the AI did". With `ANTHROPIC_API_KEY`, Claude reads the description
instead (any phrasing; only the text is sent), into the same command. "What the AI did" says
`Understood: Remove every part with bike.`, or `Didn't understand the description, so this is a normal
edit.` with examples.

**4. Cutting / keeping** (`EditPlanner.commandCuts`): every matching piece in the whole video, with a
little margin, merged. *Remove* cuts them from the edit last (nothing brings them back); *keep only*
uses exactly those parts and no default length. If nothing matches, or the thing is in practically
the whole video, the edit is normal and says why. Short videos: a reel's default length is now at
most half the video (a 12 s gaming clip gives about 6 s; "only the gunshots" about 2 s).

The app's Editor shows the video type and the understood line in "What the AI did", and a **What's
in your video** list (car 0:13, person 0:10…). Tapping one asks, then edits again with the description
"remove the parts with car" (`POST /projects/{id}/reedit` with `{"changes": {"brief": "…"}}`).

### Montage mode

"create a montage from them", "frag movie of my best kills", "montage bana do" (the app's **Montage**
template says it too). Instead of a highlight reel (`EditPlanner.planMontage`):

- **Short plays**: one around each strong moment (gunfire, loud peaks, motion), 5 beats long
  (about 2.4 s at 124 BPM; "fast": 4 beats, "calm": 8). Strong moment = the highest score within
  1.5 s either side; dead time and bad shots are skipped.
- **Every clip counts**: with several clips joined (up to **20** now), each clip gives at least its own
  best play, and no play runs across the edge of a clip (the worker tells the engine where each
  clip starts: `EditRequest.clipStarts`).
- **Cut on the beat**: every play lasts whole beats of the music, which starts on a beat, so every
  cut lands on one.
- **Slow motion** (half speed, a punch-in zoom) on the 1–3 best plays, for 0.8 s around the moment;
  the play is shortened so it still lasts whole beats.
- **Build-up**: weaker plays first, ending on the best; "best first" opens with it instead.
- **Sound**: the music leads (energetic unless the prompt names a mood); the game sound plays at 45 %
  under it, so gunshots still punch through. Captions only if asked.
- Length: about a quarter of the footage (15–90 s), or the prompt's length.
- **Rendering out of time order**: plays don't follow the footage's order, so the renderer first cuts
  each play into a small file (in `play-order/` in the job folder) and joins them in play order, then
  renders as usual. One FFmpeg run would keep every frame between plays in memory, which runs out
  of RAM on 4K footage. Clips moved around in **Edit by hand** use the same path.

"What the AI did" says, e.g., `Montage of kill shots: 14 kills from 10 clips, cut on the beat (124 BPM),
slow motion on 2 kills, ending on the best kill.`

**Montage types** (`MontageStyle`, chosen in the app's AI settings, or read from the description;
`engine/Montage.kt`, `MomentFinder`):

| Type | Made of | How a moment is found |
|---|---|---|
| **Kill shots** (`kills`) | gunfights that end in a kill | a run of gunshot-like sounds with gaps under 2.5 s; the fight lasts while it stays 5 dB above the usual level and the **kill is where it ends**. Shots at the start of a spoken word don't count. Stronger with more shots, louder, longer, the **kill feed** (the top-right corner changing on its own just after: `FrameStats.cornerChange`) and cheers after it. Play: 6 beats, 70 % before the kill. |
| **Funny** (`funny`) | laughs and reactions | laughter Whisper hears ("[laughter]", "(laughs)", kept out of the captions), reaction words ("bro", "what", "no way", "haha", "bhai", "kya"), shouts (8 dB above your usual voice). Play: the whole sentence (its setup) plus 1 s, 6–12 beats, never slow motion. |
| **Hype** (`hype`) | the loudest, busiest moments | the general moment score (the old montage). |
| **Mix** (`mix`) | mostly kills, a funny moment after every two | both of the above. |

Gaming defaults to **Mix**, anything else to **Hype**. No kills found → a hype montage, and "What the
AI did" says so. **Order** (`MontageOrder`): `buildup` (best last), `best_first`, `story` (as it
happened). Without music the plays still keep a steady rhythm. Gunshot-like sounds: 6 dB above the
second before and above the video's usual level (was 9 dB, which missed shots under game music).

### Several Shorts from one video

"make 10 shorts of 10s each with the best killing moments", "5 reels of 30 seconds", "das short
bana do" (up to 20; without a length, 30 s each). The engine (`AiEditEngine.series`,
`EditPlanner.planSeries`) analyses the footage **once**, then picks the N best **separate** moments:
every stretch of that length is scored (the same moment scores as a highlight reel: loudness,
gunfire, motion, excited words), dead time and bad shots count against it, and the best ones that
don't overlap (at least 1 s apart) win, best first. Each is one continuous piece (a fight isn't
chopped up), rendered as its own **vertical** video (gameplay kept whole over a blurred background).
Fewer good moments than asked (a short video) makes fewer Shorts, and says so.

The app's AI settings also have **How many clips** (1–20) and **Length of each clip** (10 s, 15 s,
30 s, 1 min) controls: they're sent as `shortsCount` / `shortSeconds` on `POST /api/v1/jobs`
(checked: 1–20 and 3–180 s) and win over numbers in the description, so no typing is needed.

Short 1 is the edit's main video; Shorts 2…N are saved as their own media (`med_…_s2`, …), and the
edit summary lists them all (`shorts`: index, title, where it starts in the footage, length,
`mediaId`). Each can be downloaded with `GET /api/v1/media/{mediaId}/download`. In the app's Editor,
**Your N Shorts** lists them: tap one to play it, **Save** / **Share** each, or **Save all** to the gallery.

## Live view (watching an edit while the server works)

Every running edit keeps a small **live state** in memory (`engine/Live.kt`): the step and progress,
the **latest picture** being looked at (the right way up, at most 480 px, about 3 a second) with the
**boxes** the detector found, what's been **seen** so far (1 s or more), the **bad shots**, the
**video type** and **understood** line, the **plan** (kept / cut stretches, or the Shorts picked),
"Rendering Short 3 of 10", and the last 14 **log** lines. The engine and the worker write to it as
they go (through the coroutine context), so watching costs almost nothing. It stays 15 minutes
after the edit ends.

| Method and path | Does |
|---|---|
| `GET /api/v1/projects/{id}/active-job` | the edit of that project running now (so the app can reopen its progress screen); 404 when none |
| `GET /api/v1/jobs/{id}/live` | the live state (JSON); 404 when there's none (finished long ago, or the server restarted) |
| `GET /api/v1/jobs/{id}/live/frame` | the latest picture (JPEG) |
| `GET /api/v1/jobs/{id}/live/link` | a 2-hour link to watch it in a browser: `/live/{id}?t=…` |
| `GET /live/{id}?t=…` | the browser page (no login: the signed link is the permission) |

In the app: **Watch live** on the Processing screen. The page on the computer: tap **Copy link** in
the live view, or open `http://localhost:8080/live/{jobId}?t=…` there; it shows the same thing,
bigger, refreshed every second.

## Captions (speech-to-text)

Speech-to-text runs on the **footage**, in the `transcribing` stage, word by word (`whisper-cli -ml 1
-sow -ojf`): every word with its start, end and Whisper's confidence. The engine uses the words to
cut fillers and pauses, find excited moments and the topic, and make captions:

1. FFmpeg pulls the sound out as a small 16 kHz mono WAV file (`-vn -ac 1 -ar 16000`), the format
   the speech model wants.
2. **whisper.cpp** (`whisper-cli`), a free speech-to-text program that runs on your own computer,
   writes the words as JSON.
3. `WhisperWordRecognizer.parse` keeps real words: it drops marks like `[BLANK_AUDIO]`, words Whisper
   was unsure of, and repetition loops.
4. After the edit, the words that survived the cut are moved to where they now play and grouped into
   caption lines (`CaptionBuilder`), burned into the video when **Auto captions** is on, and saved in
   the `caption_tracks` / `caption_segments` tables (migration `V7`) for the app's Captions panel.

Without `WHISPER_MODEL` the engine still edits from sound and picture, but can't cut filler words or
make captions.

### Set up Whisper on Windows (once)

1. Download **whisper-bin-x64.zip** from the latest release at
   https://github.com/ggml-org/whisper.cpp/releases and unzip it to `C:\whisper`
   (so `C:\whisper\whisper-cli.exe` exists; older zips are inside a `Release` folder).
2. Download a model file into the same folder: **ggml-base.bin** (148 MB, good for English) from
   https://huggingface.co/ggerganov/whisper.cpp/tree/main. For Hindi or mixed Hindi/English, use
   **ggml-small.bin** (488 MB): slower but much more accurate.
3. In **Run → Edit Configurations → ApplicationKt → Environment variables**, add:
   ```
   WHISPER_MODEL=C:\whisper\ggml-base.bin;WHISPER_PATH=C:\whisper\whisper-cli.exe
   ```
4. **Recommended, especially for gameplay:** download the voice-detection model
   **ggml-silero-v5.1.2.bin** (under 1 MB) from https://huggingface.co/ggml-org/whisper-vad/tree/main
   into `C:\whisper` and add `;WHISPER_VAD_MODEL=C:\whisper\ggml-silero-v5.1.2.bin`. Whisper then
   only hears the parts where someone talks, instead of guessing words in game sounds and music.
5. **Recommended:** set the language you speak, e.g. `;CAPTION_LANGUAGE=hi` (Hindi) or `en`.
   Guessing the language from noisy audio often goes wrong (it can pick Thai for Hindi over gunfire).
6. Restart the server. The log says `Captions: on (Whisper, with voice detection)` (or `off` with the reason).

### Why captions can come out as nonsense ("-4-4-4-4…")

Whisper "hallucinates" on sound that isn't clear speech: game music, gunfire, long quiet parts.
It invents words, or gets stuck writing the same few characters again and again. The server
guards against this: it runs whisper-cli with `-mc 0` (each piece is transcribed fresh, so one
mistake can't turn into an endless loop) and `-sns` (no symbol-only output), and throws away lines
with no letters, lines that are one short piece repeated, and the same line more than twice in a row.
The voice-detection model and a fixed language (steps 4 and 5) help the most. Captions made
before this fix stay as they were: make a new edit to get new ones.

FFmpeg must also be installed (see "AI edit jobs").

### Try it with curl

Start a job with captions (same as before, plus `"captions": true`), wait for `"status":"done"`,
then ask for the edited video's captions. The `mediaId` is in the playback answer:
```bash
curl -s localhost:8080/api/v1/projects/<project id>/playback -H "Authorization: Bearer $TOKEN"
curl -s localhost:8080/api/v1/media/<mediaId>/captions -H "Authorization: Bearer $TOKEN"
```
```json
{"mediaId":"med_…","language":"en","segments":[
  {"startMs":0,"endMs":2300,"text":"Welcome back to the channel. Today we are"},
  {"startMs":2300,"endMs":4750,"text":"testing automatic captions."}]}
```
A video without captions (the original upload, or an edit made without them) gets
`404 NO_CAPTIONS`. Another user's video also gets 404, so nobody can find out it exists.

In psql: `SELECT start_ms, end_ms, text FROM caption_segments ORDER BY media_id, position;`

## Files

| File | What it does |
|---|---|
| `Application.kt` | `main()` starts the server; `module()` installs plugins, wires the objects together, adds routes |
| `config/AppConfig.kt` | All settings, read from environment variables |
| `auth/AuthModels.kt` | `User` (stored, has the hash) and the JSON DTOs `LoginRequest`, `LoginResponse`, `UserDto` |
| `auth/LoginResult.kt` | Sealed results: `LoginResult` and `RegisterResult` (`Success`, `InvalidInput`, `EmailTaken`) |
| `auth/AuthService.kt` | The login and sign-up rules |
| `auth/UserRepository.kt` | Interface + in-memory implementation (used in unit tests) |
| `auth/DatabaseUserRepository.kt` | Reads and saves users in the `users` table |
| `auth/DemoUser.kt` | Adds the demo account on start if it's missing |
| `db/DatabaseFactory.kt` | Connection pool + migrations at startup; `query { }` helper |
| `db/Tables.kt` | Kotlin description of the tables for Exposed |
| `resources/db/migration/*.sql` | The table definitions (Flyway migrations) |
| `auth/PasswordHasher.kt` | bcrypt hashing |
| `auth/TokenService.kt` | JWT creation |
| `auth/RefreshTokenService.kt` | Refresh tokens: create, rotate, detect reuse, log out |
| `auth/RefreshTokenRepository.kt` / `DatabaseRefreshTokenRepository.kt` | Stores refresh-token hashes (in memory for tests / `refresh_tokens` table) |
| `routes/Routing.kt` | The URL map (`/health`, `/api/v1/...`) |
| `routes/AuthRoutes.kt` | `POST /auth/login`, `/auth/register`, `/auth/refresh`, `/auth/logout`, `GET /auth/me` |
| `plugins/Security.kt` | Checks the Bearer token on protected routes |
| `routes/ApiError.kt` | The shared error JSON and error codes |
| `routes/ProjectRoutes.kt` | The five `/projects` endpoints |
| `projects/ProjectModels.kt` | `Project`, its enums and JSON shapes |
| `projects/ProjectService.kt` | Project rules: validation, defaults, owner checks |
| `projects/ProjectRepository.kt` | Reads and writes the `projects` table, always filtered by owner |
| `projects/DemoProjects.kt` | Sample projects for the demo account |
| `routes/MediaRoutes.kt` | `POST /uploads`, `POST /uploads/{id}/complete`, `GET /media/{id}`, and the local `PUT /storage/...` |
| `media/MediaService.kt` | Upload rules: checks the details, hands out the link, verifies the file on complete |
| `media/MediaRepository.kt` | Reads and writes the `media` table, always filtered by owner |
| `storage/FileStorage.kt` | The storage interface: make an upload link, check a file's size, delete |
| `storage/LocalFileStorage.kt` | Files in a folder on this computer, with HMAC-signed links |
| `storage/S3FileStorage.kt` | Files in an S3 bucket, with AWS presigned links |
| `media/PlaybackService.kt` | Which video to play for a project, and its signed link |
| `routes/JobRoutes.kt` | `POST /jobs` and `GET /jobs/{id}` |
| `jobs/JobModels.kt` | `EditJob`, its status and stages, and the JSON shapes |
| `jobs/JobService.kt` | Job rules: checks the project and video, queues the job |
| `jobs/JobRepository.kt` | The `edit_jobs` table: create, claim the next job, save progress, finish |
| `jobs/JobWorker.kt` | The background worker: download, edit, save the result, update the project |
| `engine/AiEditEngine.kt` | The AI edit engine: analyse → plan → render |
| `engine/MediaAnalyzer.kt`, `engine/SpeechRecognizer.kt` | Loudness, motion, silences, scenes; every word with Whisper |
| `engine/EditPlanner.kt`, `engine/EditStyle.kt`, `engine/PromptReader.kt` | Scoring moments, the edit types, understanding the prompt |
| `engine/FfmpegRenderer.kt`, `engine/CaptionBuilder.kt`, `engine/MusicSynth.kt` | Rendering, captions (ASS), original background music |
| `engine/Summarizer.kt`, `engine/ClaudePlanner.kt` | The edit's summary, title, tags and suggestions; the optional Claude planner |
| `account/`, `notifications/`, `reports/` | Account changes and forgot password, notifications, reports and plan usage |
| `captions/CaptionRepository.kt`, `captions/CaptionService.kt` | Saves captions per video file and answers `GET /media/{id}/captions` |
| `video/ProgramRunner.kt` | Runs an outside program (FFmpeg, whisper-cli) and stops it if the server shuts down |
| `video/VideoProcessor.kt` | The interface for "edit this video" (a fake one is used in tests) |
| `video/ProgramRunner.kt`, `video/EditPlan.kt` | Runs FFmpeg/Whisper and stops them on shutdown; silence parsing and segment helpers |
| `video/EditPlan.kt` | Pure Kotlin: which parts to keep, output size, the FFmpeg filter text |
| `plugins/*.kt` | JSON, request logging, error pages, rate limiting |

## Key ideas, briefly

- **Never store passwords.** We store a **bcrypt hash**. bcrypt is deliberately slow
  (about 0.25 s per check) and salted, so a leaked database can't be reversed easily.
- **Don't reveal which part was wrong.** "Incorrect email or password" for both cases,
  and an unknown email still runs a hash check so the response time doesn't give it away.
  Otherwise attackers could find out which emails have accounts.
- **JWT access token.** After login the app keeps `accessToken` and sends it with later
  requests as `Authorization: Bearer <token>`. The token is signed with `JWT_SECRET`, so
  the server can trust it without a database lookup. Paste one into https://jwt.io to see
  what's inside (`sub` = user id, `exp` = expiry). Anyone can *read* it, so never put secrets in it.
- **Rate limiting** slows down password guessing.
- **Versioned URLs** (`/api/v1`) let a future `/api/v2` exist without breaking old apps.
- **One error format** keeps the app's error handling simple.

## Settings (environment variables)

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | `8080` | Port to listen on |
| `APP_ENV` | `development` | `production`: refuses to start without a strong `JWT_SECRET` (32+ characters) or with `BILLING_TEST_MODE`, turns the demo account off, and listens on every address |
| `HOST` | `127.0.0.1` (`0.0.0.0` in production) | Address to listen on. Without `JWT_SECRET`, only this computer's own addresses are allowed |
| `JWT_SECRET` | a development value (logs a warning) | Signs tokens. **Must** be a long random secret in production |
| `JWT_ISSUER` / `JWT_AUDIENCE` | `clipforge-api` / `clipforge-app` | Written into each token |
| `JWT_TTL_SECONDS` | `3600` | How long an access token is valid |
| `REFRESH_TTL_SECONDS` | `2592000` (30 days) | How long an unused refresh token is valid |
| `LOGIN_MAX_ATTEMPTS` / `LOGIN_WINDOW_SECONDS` | `20` / `60` | Login, sign-up and code attempts per address. Separately, 10 wrong passwords in 15 minutes lock that email's password login for a while |
| `TRUST_PROXY` | `false` | `true` when a reverse proxy (Caddy, Nginx, a load balancer) sits in front: the caller's address is read from `X-Forwarded-For`. Leave it off otherwise |
| `DEMO_ACCOUNT` | `true` (`false` in production) | Creates demo@clipforge.ai with its public password and sample projects |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/clipforge` | Where the database is |
| `DATABASE_USER` / `DATABASE_PASSWORD` | `clipforge` / `clipforge` | Database login. **Must** be secret values in production |
| `DATABASE_POOL_SIZE` | `10` | How many connections to keep open |
| `MAX_UPLOAD_MB` | `2048` | Largest video accepted |
| `UPLOAD_LINK_TTL_SECONDS` | `3600` | How long an upload link works |
| `STORAGE` | local folder | `s3` to keep videos in an S3 bucket |
| `UPLOAD_DIR` / `UPLOAD_SIGNING_SECRET` | `uploads` / derived from `JWT_SECRET` | Local storage folder and the secret that signs its links |
| `S3_ENDPOINT` / `S3_REGION` / `S3_BUCKET` | none / `us-east-1` / `clipforge-uploads` | Where the bucket is (no endpoint = Amazon S3) |
| `S3_ACCESS_KEY` / `S3_SECRET_KEY` | required with `STORAGE=s3` | Bucket login. Keep them secret |
| `FFMPEG_PATH` / `FFPROBE_PATH` | `ffmpeg` / `ffprobe` (found on Path) | Where the video tools are |
| `JOB_WORK_DIR` | the system temp folder + `clipforge-jobs` | Where jobs keep temporary files while editing |
| `WHISPER_MODEL` | none (captions off) | The Whisper model file, e.g. `ggml-base.bin`. Setting it turns captions on |
| `WHISPER_PATH` | `whisper-cli` (found on Path) | The whisper.cpp program |
| `CAPTION_LANGUAGE` | `auto` | The spoken language (`en`, `hi`, …), or `auto` to detect it |
| `WHISPER_THREADS` | `4` | CPU threads Whisper may use |
| `VISION_MODEL` | none | Object detection model (yolox_s.onnx): objects and sideways shots in each piece of the video |
| `VISION_THREADS` | half the CPU cores | Threads for object detection |
| `SKILLS_DIR` | none (built-in skills) | Folder with your own `gaming.md`, `vlog.md`, `street.md`, `talking.md`, `daily.md` |
| `WHISPER_VAD_MODEL` | none | Voice-detection model (ggml-silero-….bin): Whisper only hears the parts with a voice |
| `ANTHROPIC_API_KEY` | none | Turns on the Claude planner (text only is sent to Anthropic; costs per edit) |
| `EDIT_PLANNER` / `CLAUDE_MODEL` | Claude when a key is set / `claude-opus-5-5` | `local` turns Claude off; the model Claude plans with |
| `SMTP_HOST` / `SMTP_PORT` / `SMTP_USER` / `SMTP_PASSWORD` / `MAIL_FROM` | none (log) / `587` | Where emails go out: codes and "your edit is ready" |
| `GOOGLE_CLIENT_IDS` | none (Google sign-in off) | OAuth client ids whose Google ID tokens are accepted, comma-separated; the first is given to the app |
| `FIREBASE_SERVICE_ACCOUNT` | none (push off) | Firebase service account key file, for push notifications |
| `GOOGLE_PLAY_SERVICE_ACCOUNT` / `GOOGLE_PLAY_PACKAGE` | none / `com.clipforge.app` | Service account key file for checking Play purchases; the app's package |
| `PLAY_PRODUCT_IDS` | `clipforge_pro_monthly,clipforge_pro_yearly` | The Pro subscriptions in Play Console |
| `TRAINING_COLLECT_EMAILS` | none | Accounts whose caption fixes are kept as training data, comma-separated |
| `BILLING_TEST_MODE` | `false` | `true`: purchase tokens starting with `test-` make an account Pro (testing only) |

In Android Studio, set these in the run configuration: **Run → Edit Configurations → ApplicationKt →
Environment variables**.

## Tests

```bash
./gradlew :server:test
```

Tests don't need PostgreSQL: they use **H2**, a database that runs in memory (in PostgreSQL mode),
with a fresh empty database for each test.

- `AuthServiceTest`: the login rules with fake hasher and tokens (fast, no HTTP).
- `DatabaseUserRepositoryTest`: real migrations and real SQL queries against H2.
- `SecurityComponentsTest`: real bcrypt and real JWT.
- `LoginApiTest`, `RegisterApiTest`, `MeApiTest`, `RefreshApiTest`: start the whole server in memory
  and send real HTTP requests, checking status codes and JSON for every case above.
- `RefreshTokenServiceTest`, `DatabaseRefreshTokenRepositoryTest`: rotation, expiry, reuse and logout.
- `ProjectServiceTest`, `ProjectsApiTest`: the project rules, owner checks and all five endpoints.
- `StudioApiTest`: email notifications, the timeline and hand-made edits, versions, several clips, cancelling,
  folders/copies/deleting several, Shorts from the same footage, covers, profile, settings, photo,
  email confirmation, Google sign-in, purchases and plan limits.
- `engine/StudioEngineTest`: hand-made plans, caption corrections, speed and text in the render recipe,
  and, with the real FFmpeg, joining clips, the filmstrip, a cover and a hand-made render.

## Calling it from the Android emulator

The emulator reaches your computer at `http://10.0.2.2:8080`, not `localhost`.
A real phone needs your computer's Wi-Fi IP address (e.g. `http://192.168.1.20:8080`).
Android blocks plain `http://` by default, so the app will need a debug-only network
setting when we connect it.

## Not done yet (next lessons)

1. More AI: face tracking for reframing, a trained highlight model per game, B-roll.
2. Thumbnails in several sizes, and a disk cache in the app.
3. More than one worker, for many users at once.

## Troubleshooting

| Error when starting | Fix |
|---|---|
| `Connection to localhost:5432 refused` | PostgreSQL isn't running. Windows: open *Services*, start **postgresql-x64-…**. |
| `password authentication failed for user "clipforge"` | The user wasn't created, or with another password. Run the SQL from "Set up the database" again. |
| `database "clipforge" does not exist` | Run the `CREATE DATABASE` line. |
| `Validate failed: Migration checksum mismatch` | A migration file that already ran was edited. Undo the edit and add a new `V2__...` file instead. |
