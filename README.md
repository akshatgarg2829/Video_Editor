# Clipforge AI — AI video editor (Android + iOS)

Kotlin Multiplatform app with a shared **Compose Multiplatform** UI. You upload footage, tell the AI what you want (YouTube long-form, Shorts/Reels, gaming montage, podcast), and the app returns an edited video ready to publish.

> "Clipforge AI" is a placeholder name. Change it in `composeApp/src/androidMain/res/values/strings.xml` and the screen copy.

## Status

Every screen works against the real server in `server/` (start it first: `./gradlew :server:run`). Log in with
`demo@clipforge.ai` / `Clipforge@123`, or sign up. The whole journey is real:

- **Accounts:** sign up, log in, stay logged in for weeks, forgot password (emailed code), change name or password, delete the account.
- **Upload:** pick a video; it uploads in the background with a notification.
- **AI edit:** the server's **AI edit engine** listens to every word, measures loudness, motion and scenes, scores every moment and
  edits for the type you chose (YouTube, Shorts, Gaming, Podcast) and what you wrote in the prompt: it cuts dead time, filler words and
  pauses, picks highlights, adds zooms, transitions, colour, cleaned and levelled sound, original music and burned-in captions
  (see "The AI edit engine" in `server/README.md`). The Processing screen shows its real stages.
- **Create:** several clips in one project (joined in order), the camera ("Record"), the Files/Google Drive browser, or
  "Share → Clipforge" from the gallery or another app. Templates ("Montage", "Viral Short", "Podcast clip"…), and the AI-minutes
  cost and processing time before you start. A running edit can be cancelled.
- **Editor:** plays the edit (Shorts upright), shows what the AI did, its best moments and captions; applying its suggestions makes a
  new version. **Edit by hand** opens the hand editor: the footage overview (filmstrip, sound wave, what's kept), trim, split, delete,
  reorder, add back cut footage, speed 0.25–4×, zoom; caption corrections and style (font, colour, size, position); text items (title,
  Subscribe button, name strip, arrow, label); music mood, volume and start; undo/redo; before/after; versions.
- **Projects:** pull to refresh, offline banner, sort, search, filter, folders, rename, make a copy, select several to move or delete.
- **Export:** renders 720p/1080p/4K at 30/60 fps on the server, saves it to the phone's gallery, and shares it to YouTube or Instagram
  with a title, description and tags you can edit (the AI's to start with). Also makes a vertical Short from the same footage, and
  cover pictures with big text.
- **Account:** Google sign-in, profile photo, confirm your email, Plan & billing (Pro with Google Play), default export quality,
  caption style and language, storage, first-use tips, and emails when an edit is ready (`SMTP_HOST` on the server).
- **Reports, plan and notifications** come from your real edits.
- **Training better captions:** caption lines you correct or confirm in the hand editor can be kept (for your
  account only) and used to fine-tune Whisper on your own voice: see `training/whisper-hinglish/README.md`.

The fakes in `data/fake` are only used by tests and previews.

| # | Screen | ViewModel | UI |
|---|--------|-----------|----|
| 1 | Onboarding | – (static) | `ui/screens/AuthScreens.kt` |
| 2 | Login | `presentation/auth` | `ui/screens/AuthScreens.kt` |
| 3 | Dashboard (+ side drawer from the avatar) | `presentation/dashboard` | `ui/screens/DashboardScreen.kt`, `ui/screens/HomeDrawer.kt` |
| 4 | New project (upload + edit type) | `presentation/newproject` | `ui/screens/CreateFlowScreens.kt` |
| 5 | AI edit settings | `presentation/aisettings` | `ui/screens/CreateFlowScreens.kt` |
| 6 | AI processing | `presentation/processing` | `ui/screens/CreateFlowScreens.kt` |
| 7 | Editor & preview | `presentation/editor` | `ui/screens/EditorScreens.kt` |
| 8 | Export & share | `presentation/export` | `ui/screens/EditorScreens.kt` |
| 9 | Projects | `presentation/projects` | `ui/screens/TabScreens.kt` |
| 10 | Reports | `presentation/reports` | `ui/screens/TabScreens.kt` |
| 11 | Profile & settings | `presentation/profile` | `ui/screens/TabScreens.kt` |
| 12 | Notifications | `presentation/notifications` | `ui/screens/AccountScreens.kt` |
| 13 | Account (name, password, delete) | `presentation/account` | `ui/screens/AccountScreens.kt` |
| 14 | Forgot password | `presentation/account` | `ui/screens/AccountScreens.kt` |
| 15 | Help & FAQ, Privacy policy, Terms of use | – (static) | `ui/screens/AccountScreens.kt` |
| 16 | Edit by hand (timeline, captions, text, music, versions) | `presentation/studio` | `ui/screens/StudioScreen.kt` |
| 17 | Cover picture | `presentation/cover` | `ui/screens/CoverScreen.kt` |
| 18 | Plan & billing | `presentation/account` (PlansViewModel) | `ui/screens/AccountExtrasScreens.kt` |
| 19 | Confirm your email | `presentation/account` (VerifyEmailViewModel) | `ui/screens/AccountExtrasScreens.kt` |
| 20 | Export, captions & storage | `presentation/account` (EditingSettingsViewModel) | `ui/screens/AccountExtrasScreens.kt` |

## Architecture

```
UI (Compose)  ──Event──▶  ViewModel  ──calls──▶  Use case  ──▶  Repository (interface)
     ▲                       │                                     ▲
     └──── UiState (StateFlow) + Effect (one-off: navigate, message)   └── data/fake today, API client later
```

- **domain/** – pure Kotlin: models, repository interfaces, use cases (validation, filtering, estimates), formatters. No Compose, no platform code.
- **data/** – repository implementations. `data/fake` simulates the backend; `data/sample` holds sample content.
- **di/AppContainer.kt** – manual dependency injection: the one place that picks implementations.
- **presentation/** – one ViewModel per screen, extending `MviViewModel<UiState, Event, Effect>`:
  - `state: StateFlow<UiState>` – everything the screen shows, immutable.
  - `onEvent(Event)` – every user action goes in here.
  - `effects: Flow<Effect>` – one-off actions (navigation, snackbar).
- **navigation/Navigator.kt** – back stack as a `StateFlow`; each entry owns a `ViewModelStore`, so a screen's ViewModel lives exactly as long as the screen is on the stack.
- **strings/Strings.kt** – every piece of text the app shows, grouped by feature (`Strings.Login.TITLE`, `Strings.Export.success(...)`). No hard-coded text anywhere else; tests use the same constants.
- **ui/** – stateless `XScreen(state, onEvent)` composables plus thin `XRoute` wrappers that connect them to the ViewModel.

## Tests

181 unit tests in `composeApp/src/commonTest` cover the use cases, formatters, fake repositories, the API login code (with Ktor's MockEngine), navigator, screen-transition rules and every ViewModel (states, events and effects), using `kotlinx-coroutines-test` virtual time and Turbine.

```bash
./gradlew :composeApp:testDebugUnitTest
```

In Android Studio you can also right-click `composeApp/src/commonTest` → **Run Tests**. On a Mac, `./gradlew :composeApp:iosSimulatorArm64Test` runs the same tests on iOS.

## Motion & performance

- **Navigation** (`ui/navigation/AnimatedNavHost.kt`): push/pop slide, tab switches cross-fade, login/logout fade through. The back gesture is interactive: predictive back on Android 14+, edge swipe on iOS. Each screen keeps its scroll position while it is on the back stack.
- **Motion** (`ui/components/Motion.kt`): `Modifier.pressable` (press-to-shrink with ripple and optional haptics), eased progress bars and counters, animated selection colors, animated error messages. Haptics on toggles, selections, Generate/Export, success and errors.
- **Loading** (`ui/components/Skeleton.kt`): shimmer skeletons in the shape of the real content instead of spinners.
- **Performance**: Projects is a `LazyColumn` with stable keys and item animations; fast-changing values (playhead, progress ring, shimmer, press scale) are read in the draw/layout phase so they don't recompose screens; `compose-stability.conf` marks domain models and read-only lists as stable; release builds use R8 (`isMinifyEnabled`) and `baseline-prof.txt`; the window is dark from the first frame, with an Android 12+ splash icon.
- **Judge smoothness on a release build** (Build Variants → `release`). It is signed with the debug key so it installs directly; switch to a real signing config before publishing.

## Open and run on Android

1. Install the latest **Android Studio** (it includes the JDK and the Android SDK).
2. Get the code, using either option:
   - **File → New → Project from Version Control…**, paste this repository's URL, and pick the branch `claude/busy-brahmagupta-mmgjh6`.
   - Or clone it in a terminal and use **File → Open** on the cloned folder:
     ```bash
     git clone -b claude/busy-brahmagupta-mmgjh6 https://github.com/akshatgarg2829/Video_Editor.git
     ```
3. Wait for **Gradle sync** to finish. The first sync downloads Gradle, the Android Gradle Plugin and the Compose libraries, which takes a few minutes. If Android Studio asks to install SDK 35 or to upgrade the Android Gradle Plugin, accept.
4. Pick the **composeApp** run configuration, choose an emulator or a USB-connected phone, and press **Run ▶**.

From the command line: `./gradlew :composeApp:installDebug`.

## Run on iOS (needs a Mac)

iOS builds need macOS with Xcode. The shared Kotlin UI is already set up for iOS (`iosArm64`, `iosSimulatorArm64`, framework `ComposeApp`). `iosApp/iosApp/` holds the SwiftUI entry point (`iOSApp.swift`, `ContentView.swift`), but there is **no Xcode project file yet**. To add one, generate a new project with the [Kotlin Multiplatform wizard](https://kmp.jetbrains.com) (Android + iOS, shared UI) and copy its `iosApp/iosApp.xcodeproj` folder into `iosApp/`. Then open `iosApp` in Xcode and run.

## Project structure

```
composeApp/src/
├── commonMain/kotlin/com/clipforge/app/   ← shared code (Android + iOS)
│   ├── App.kt                  app root: theme, snackbar, screen → route mapping
│   ├── domain/                 models, repository interfaces, use cases
│   ├── data/                   fake repositories + sample data
│   ├── di/                     AppContainer (dependency injection)
│   ├── presentation/           ViewModels (UiState / Event / Effect)
│   ├── navigation/             back stack, screens, bottom tabs
│   ├── strings/                all app text (Strings.kt)
│   ├── platform/               expect/actual helpers (back handler, clock)
│   └── ui/
│       ├── theme/              colors, gradient, typography (design tokens)
│       ├── components/         buttons, cards, fields, bottom nav…
│       └── screens/            the 11 screens
├── commonTest/                 unit tests
├── androidMain/                Application, MainActivity, manifest, resources
└── iosMain/                    MainViewController for iOS
iosApp/                         SwiftUI wrapper for iOS
server/                         Ktor backend (login API), see server/README.md
```

## Backend (server)

`server/` is the Kotlin/Ktor API. It has `POST /api/v1/auth/login` so far. Run it with
`./gradlew :server:run` and test it with `./gradlew :server:test`. See
[server/README.md](server/README.md) for how it works, curl examples and the demo account.

## Connecting the app to the server

Login goes through the network code in `composeApp/.../data/remote/`:

```
LoginViewModel → LoginUseCase → AuthRepository (interface)
                                   └─ RemoteAuthRepository → AuthApi → Ktor HttpClient → server
```

- `ApiConfig.kt`: server addresses. `AppContainer` gets the address from `ClipforgeApplication` (Android)
  and `MainViewController` (iOS).
- `HttpClientFactory.kt`: one shared `HttpClient` (JSON, timeouts, base URL). OkHttp on Android, NSURLSession on iOS.
- `AuthApi.kt`: the `/auth` HTTP calls.
- `ApiCall.kt`: `apiCall` turns every failure (wrong password, server down, 429, 500…) into a readable
  message; `authorizedCall` is for endpoints that need a login and renews an expired token automatically.
- `TokenRefresher.kt`: swaps the 30-day refresh token for new tokens (`POST /auth/refresh`), at most one at a time.
- `RemoteAuthRepository.kt`: calls the API, saves the login in a `SessionStore`, exposes the signed-in user,
  and checks the saved login with `GET /auth/me` when the app starts.
- `SessionStore.kt`: the saved login (access token, refresh token, user).
- `ProjectsApi.kt` + `RemoteProjectRepository.kt`: projects on the server. Screens get the copy in memory
  at once and a fresh list in the background; AI-edit progress stays on the phone, and only real changes
  (title, status, length) are sent with `PATCH`. `ProjectMapping.kt` converts the JSON words
  (`"gaming"`, `"ready"`) to the app's enums and `updatedAt` to "10 min ago". Encrypted on the device: `AndroidSessionStore`
  (Android Keystore key, AES-GCM) and `KeychainSessionStore` (iOS Keychain).
- `HttpClientFactory.kt` adds `Authorization: Bearer <token>` to every request once logged in.
- `ApiModels.kt`: the JSON shapes, matching the server's.
- `MediaApi.kt` + `RemoteMediaRepository.kt`: video upload in three steps: ask the server for an upload
  link (`POST /uploads`), stream the file to that link with progress (no login token: the link's
  signature is the permission; marked with `SkipAuth`), then confirm (`POST /uploads/{id}/complete`).
  Failures become `UploadState.Failed` with a message, and the screen offers "Try again".
- `VideoFileReader.kt`: opens a picked video as a stream. `AndroidVideoFileReader` reads `content://` URIs.
- `platform/Platform.kt` → `rememberVideoPicker`: the system picker. Android uses the Photo Picker
  (Gallery, no storage permission needed) or the Files app (Files). iOS shows "not available yet" for now.

Uploading from a real phone: the phone sends the video to the same address as the API, so the
`adb reverse tcp:8080 tcp:8080` command covers it. The server keeps files in `server/uploads/`
(see "Uploading videos" in `server/README.md`, including S3/MinIO storage).

Which address to use:

| Running the app on | Server address |
|---|---|
| Android emulator | `http://10.0.2.2:8080` (chosen automatically) |
| Real Android phone | `http://localhost:8080` (chosen automatically). Run `adb reverse tcp:8080 tcp:8080` once each time the phone connects (USB or wireless debugging). |
| iOS simulator | `http://localhost:8080` |

Android only allows plain `http://` to the local addresses listed in `network_security_config.xml`.
On iOS, add `NSAppTransportSecurity → NSAllowsLocalNetworking = YES` to the Info.plist when the Xcode project is created.

AI edits: "Generate AI edit" calls `POST /api/v1/jobs`. The app then asks `GET /api/v1/jobs/{id}`
every second and moves the Processing screen and the project's progress along. The edit runs on the
server, so closing the app doesn't stop it; the project shows Ready when it's done.
(`data/remote/JobsApi.kt`, `data/remote/RemoteEditJobRepository.kt`.)

Background uploads: the upload runs in an app-wide **UploadQueue**, not in the screen, so leaving the
New Project screen doesn't stop it and coming back shows its progress. On Android it runs in
**WorkManager** as a foreground service with a progress notification (`data/upload/UploadWorker.kt`),
so it also finishes when the app is closed, and a "Upload finished" notification opens the app.
Android 13+ asks for the notification permission the first time you pick a video. On iOS the upload
continues while the app is open (`InAppUploadQueue`).

Thumbnails: edited projects show a real frame in the project lists. `data/remote/ImageLoader.kt`
downloads it (and keeps the last 60 in memory); `ui/components/RemoteImage.kt` decodes and fades it
in over the gradient placeholder.

Watching the video: the Editor asks `GET /api/v1/projects/{id}/playback` and plays the link it gets
with **Media3 ExoPlayer** (`platform/VideoPlayer.android.kt`): the finished AI edit, or the original
footage while the edit is still running. Tap the timeline to jump. Sample projects have no video and
keep the old placeholder. On iPhone the player isn't built yet.

Staying logged in: the app opens straight to the Dashboard when a login is saved, then asks
`/auth/me` in the background. The access token lasts 1 hour; when it has expired, the app quietly
gets a new one with the refresh token and repeats the request. Only when the refresh token has expired
too (30 days without opening the app) or was cancelled does the app go to Login with a message.
No connection keeps you logged in. Logging out also cancels the refresh token on the server. Google/Apple sign-in shows a "not available yet" message.

## Design

- Theme: dark "creator studio", violet → pink brand gradient. Tokens live in `ui/theme/Color.kt` and match the clickable prototype. Every text color meets WCAG AA contrast on its background (ratios are listed in that file).
- Font: **Plus Jakarta Sans** (in `composeApp/src/commonMain/composeResources/font/`, OFL licence in `composeApp/PLUS_JAKARTA_SANS_OFL.txt`), set up in `ui/theme/Theme.kt`.

## Next steps

**Prompt-driven editing** (understand the video, then follow the description):
1. ✅ **Scene detection**: the video is looked at in half-second pieces: objects (people, cars,
   bikes… with YOLOX), brightness, sharpness, sideways. Dark, blurry and sideways shots are cut.
   See server/README.md, "Scene detection".
2. ✅ **Video type**: gaming, vlog, daily routine, street/outdoor, talking/podcast, from what's seen and heard.
3. ✅ **Description → command**: "remove the parts with a bike", "only the gunshots", "mute the
   sound" become a clear instruction (with Claude when turned on, else an extended word list), and
   "What the AI did" says what was understood.
4. ✅ **Remove/keep planner**: every matching piece in the whole video is cut (or kept), the rest joined;
   short videos can become a few seconds.
5. ✅ **Skill files per type** (`server/src/main/resources/skills/`): rules plus plain instructions for each type.
6. ✅ **In the app**: "What's in your video" (tap one to cut every part with it) and the "understood" line.
7. **Next**: turn sideways parts upright instead of cutting them; a fine-tuned detector for game events (kill feed, ACE) and
   things COCO lacks (trees, autos); "erase" an object from the picture rather than cut the time.

**Several Shorts** ✅: "make 10 shorts of 10s each with the best killing moments" makes 10 separate
vertical videos from the best moments (one analysis), listed in the Editor to play, save or share.

**Live view** ✅: watch an edit while the server works on it (the picture it's looking at with boxes, what's seen,
bad shots, the plan, rendering, the log), in the app (**Watch live** on Processing) or in a browser on the PC.

**Montage mode** ✅: "create a montage from them" (up to 20 clips): short plays cut on the music's beat, slow motion on the
best plays, a build-up ending on the best one, every clip used, music first with the game sound under it.

Other work:

1. **Upload, part 2:** resume after a lost connection (instead of starting over).
2. **AI, part 2:** face tracking for reframing, a trained highlight model per game (kill feed, round results), B-roll.
3. **Publishing, part 2:** post straight to YouTube with the YouTube Data API (needs a Google Cloud project and OAuth).
4. **Live preview in the hand editor:** today changes show after Render (the player plays the last rendered version).
6. **iPhone:** the Xcode project, picker (PHPicker), player (AVPlayer), saving to Photos (needs a Mac).
7. **Launch:** put the server online (a cloud machine with FFmpeg and Whisper, managed PostgreSQL, HTTPS), signing key, store listing.
