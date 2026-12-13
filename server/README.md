# Clipforge API (server)

The backend for the Clipforge app, written in Kotlin with [Ktor](https://ktor.io).
Right now it has **sign-up**, **login** and **"who am I"** (`/auth/me`, protected by the
access token), with users stored in a **PostgreSQL** database. It is written to be read and learned from, so every file is small and commented.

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
| `routes/Routing.kt` | The URL map (`/health`, `/api/v1/...`) |
| `routes/AuthRoutes.kt` | `POST /auth/login`, `POST /auth/register`, `GET /auth/me` |
| `plugins/Security.kt` | Checks the Bearer token on protected routes |
| `routes/ApiError.kt` | The shared error JSON and error codes |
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
| `JWT_TTL_SECONDS` | `3600` | How long a token is valid |
| `LOGIN_MAX_ATTEMPTS` / `LOGIN_WINDOW_SECONDS` | `5` / `60` | Login rate limit |
| `DATABASE_URL` | `jdbc:postgresql://localhost:5432/clipforge` | Where the database is |
| `DATABASE_USER` / `DATABASE_PASSWORD` | `clipforge` / `clipforge` | Database login. **Must** be secret values in production |
| `DATABASE_POOL_SIZE` | `10` | How many connections to keep open |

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
- `LoginApiTest`: starts the whole server in memory and sends real HTTP requests,
  checking status codes and JSON for every case above.

## Calling it from the Android emulator

The emulator reaches your computer at `http://10.0.2.2:8080`, not `localhost`.
A real phone needs your computer's Wi-Fi IP address (e.g. `http://192.168.1.20:8080`).
Android blocks plain `http://` by default, so the app will need a debug-only network
setting when we connect it.

## Not done yet (next lessons)

1. Refresh tokens, so users stay logged in longer than an hour without logging in again.
4. Connecting the app's login screen to this API.

## Troubleshooting

| Error when starting | Fix |
|---|---|
| `Connection to localhost:5432 refused` | PostgreSQL isn't running. Windows: open *Services*, start **postgresql-x64-…**. |
| `password authentication failed for user "clipforge"` | The user wasn't created, or with another password. Run the SQL from "Set up the database" again. |
| `database "clipforge" does not exist` | Run the `CREATE DATABASE` line. |
| `Validate failed: Migration checksum mismatch` | A migration file that already ran was edited. Undo the edit and add a new `V2__...` file instead. |
