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

## AI edit jobs

Starting an AI edit creates a **job**. The job waits in the `edit_jobs` table until a background
worker inside this server picks it up and edits the video with **FFmpeg**:

| Stage (`stage`) | Progress | What happens |
|---|---|---|
| `analysing` | 0–5 % | Download the footage to a temp folder, read its length with `ffprobe` |
| `finding_silences` | 5–25 % | `silencedetect` finds every pause longer than 0.7 s (quieter than −35 dB) |
| `cutting` | 25–30 % | Plan the cuts: keep the talking parts (`video/EditPlan.kt`), trim to the target length |
| `rendering` | 30–97 % | One FFmpeg run cuts, joins, reframes to 16:9 / 9:16 / 1:1 and encodes H.264 + AAC |
| `saving` | 97–100 % | Store the result as a new video (`media` row, `<name>_edit.mp4`), set the project to Ready |

Along the way the worker takes a **thumbnail** (a typical frame, 480 px wide JPEG, with FFmpeg's
`thumbnail` filter): one of the footage when the edit starts, then one of the finished edit. It's
stored next to the videos (`thumbs/...`) and the project remembers it (`projects.thumbnail_key`,
migration V6). Projects then come with a `thumbnailUrl`: a signed link that stays the same for an
hour, so the app can cache the picture. If a thumbnail can't be made, the edit carries on without one.

Because progress is saved in the database, it survives the app being closed. If the server stops
mid-edit, the job goes back to the queue on the next start and runs again from the beginning.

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

## Captions (speech-to-text)

When an AI edit is started with `"captions": true` (the app sends it when **Auto captions** is on
in AI settings), the job adds one more stage after rendering, **captions** (90 → 97%):

1. FFmpeg pulls the sound out of the *edited* video as a small 16 kHz mono WAV file
   (`-vn -ac 1 -ar 16000`), the format the speech model wants.
2. **whisper.cpp** (`whisper-cli`), a free speech-to-text program that runs on your own computer,
   writes the words with their times as JSON.
3. `WhisperTranscriber.parse` turns that into lines of at most 42 characters, skips marks like
   `[BLANK_AUDIO]` or `(music)`, and the lines are saved in the `caption_tracks` and
   `caption_segments` tables (migration `V7__create_captions.sql`).

The captions are made from the edited video, not the upload, so their times match what the player
shows. If speech-to-text isn't set up or fails, the edit still finishes, just without captions
(the log says why).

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
| `captions/Transcriber.kt`, `captions/WhisperTranscriber.kt` | Speech-to-text: runs FFmpeg + whisper.cpp and reads its JSON |
| `captions/CaptionRepository.kt`, `captions/CaptionService.kt` | Saves captions per video file and answers `GET /media/{id}/captions` |
| `video/ProgramRunner.kt` | Runs an outside program (FFmpeg, whisper-cli) and stops it if the server shuts down |
| `video/VideoProcessor.kt` | The interface for "edit this video" (a fake one is used in tests) |
| `video/FfmpegVideoProcessor.kt` | Runs `ffprobe` and `ffmpeg`, reads their progress |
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
| `HOST` | `0.0.0.0` | Address to listen on |
| `JWT_SECRET` | a development value (logs a warning) | Signs tokens. **Must** be a long random secret in production |
| `JWT_ISSUER` / `JWT_AUDIENCE` | `clipforge-api` / `clipforge-app` | Written into each token |
| `JWT_TTL_SECONDS` | `3600` | How long an access token is valid |
| `REFRESH_TTL_SECONDS` | `2592000` (30 days) | How long an unused refresh token is valid |
| `LOGIN_MAX_ATTEMPTS` / `LOGIN_WINDOW_SECONDS` | `5` / `60` | Login rate limit |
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
| `WHISPER_VAD_MODEL` | none | Voice-detection model (ggml-silero-….bin): Whisper only hears the parts with a voice |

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

## Calling it from the Android emulator

The emulator reaches your computer at `http://10.0.2.2:8080`, not `localhost`.
A real phone needs your computer's Wi-Fi IP address (e.g. `http://192.168.1.20:8080`).
Android blocks plain `http://` by default, so the app will need a debug-only network
setting when we connect it.

## Not done yet (next lessons)

1. Burning captions into the exported video, and using the prompt to plan the edit with an AI model.
2. Thumbnails in several sizes, and a disk cache in the app.
3. More than one worker, for many users at once.

## Troubleshooting

| Error when starting | Fix |
|---|---|
| `Connection to localhost:5432 refused` | PostgreSQL isn't running. Windows: open *Services*, start **postgresql-x64-…**. |
| `password authentication failed for user "clipforge"` | The user wasn't created, or with another password. Run the SQL from "Set up the database" again. |
| `database "clipforge" does not exist` | Run the `CREATE DATABASE` line. |
| `Validate failed: Migration checksum mismatch` | A migration file that already ran was edited. Undo the edit and add a new `V2__...` file instead. |
