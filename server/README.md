# Clipforge API (server)

The backend for the Clipforge app, written in Kotlin with [Ktor](https://ktor.io).
Right now it has one real endpoint: **login**. It is written to be read and learned
from, so every file is small and commented.

## Run it

From the project root:

```bash
./gradlew :server:run
```

You'll see `Responding at http://0.0.0.0:8080`. In Android Studio you can also open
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
   ├──▶ auth/UserRepository.kt   Where users are stored (in memory for now)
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
| `auth/LoginResult.kt` | Sealed result: `Success`, `InvalidInput`, `InvalidCredentials` |
| `auth/AuthService.kt` | The login rules |
| `auth/UserRepository.kt` | Interface + in-memory implementation with the demo user |
| `auth/PasswordHasher.kt` | bcrypt hashing |
| `auth/TokenService.kt` | JWT creation |
| `routes/Routing.kt` | The URL map (`/health`, `/api/v1/...`) |
| `routes/AuthRoutes.kt` | `POST /api/v1/auth/login` |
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

## Tests

```bash
./gradlew :server:test
```

- `AuthServiceTest`: the login rules with fake hasher and tokens (fast, no HTTP).
- `SecurityComponentsTest`: real bcrypt and real JWT.
- `LoginApiTest`: starts the whole server in memory and sends real HTTP requests,
  checking status codes and JSON for every case above.

## Calling it from the Android emulator

The emulator reaches your computer at `http://10.0.2.2:8080`, not `localhost`.
A real phone needs your computer's Wi-Fi IP address (e.g. `http://192.168.1.20:8080`).
Android blocks plain `http://` by default, so the app will need a debug-only network
setting when we connect it.

## Not done yet (next lessons)

1. A protected endpoint (`GET /api/v1/auth/me`) that **checks** the token.
2. Sign-up and a real database (PostgreSQL) instead of the in-memory list.
3. Refresh tokens, so users stay logged in longer than an hour.
4. Connecting the app's login screen to this API.
