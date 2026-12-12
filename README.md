# Clipforge AI — AI video editor (Android + iOS)

Kotlin Multiplatform app with a shared **Compose Multiplatform** UI. You upload footage, tell the AI what you want (YouTube long-form, Shorts/Reels, gaming montage, podcast), and the app returns an edited video ready to publish.

> "Clipforge AI" is a placeholder name. Change it in `composeApp/src/androidMain/res/values/strings.xml` and the screen copy.

## Status

The UI for the full flow runs on **mock data**. There is no backend yet: login, upload, AI editing, rendering and publishing are simulated.

| # | Screen | File |
|---|--------|------|
| 1 | Onboarding | `ui/screens/AuthScreens.kt` |
| 2 | Login | `ui/screens/AuthScreens.kt` |
| 3 | Dashboard (stats, quick presets, recent projects) | `ui/screens/DashboardScreen.kt` |
| 4 | New project (upload + edit type) | `ui/screens/CreateFlowScreens.kt` |
| 5 | AI edit settings (prompt, format, length, AI tools) | `ui/screens/CreateFlowScreens.kt` |
| 6 | AI processing (live progress) | `ui/screens/CreateFlowScreens.kt` |
| 7 | Editor & preview (timeline, AI suggestions) | `ui/screens/EditorScreens.kt` |
| 8 | Export & share | `ui/screens/EditorScreens.kt` |
| 9 | Projects (search + filters) | `ui/screens/TabScreens.kt` |
| 10 | Reports (charts, table view) | `ui/screens/TabScreens.kt` |
| 11 | Profile & settings | `ui/screens/TabScreens.kt` |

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
│   ├── App.kt                  app root + screen switching
│   ├── navigation/Navigator.kt back stack, screens, bottom tabs
│   ├── theme/                  colors, gradient, typography (design tokens)
│   ├── data/                   models + mock data
│   └── ui/
│       ├── components/         buttons, cards, bottom nav, toggles…
│       └── screens/            the 11 screens
├── androidMain/                MainActivity, manifest, resources
└── iosMain/                    MainViewController for iOS
iosApp/                         SwiftUI wrapper for iOS
```

## Design

- Theme: dark "creator studio", violet → pink brand gradient. Tokens live in `theme/Color.kt` and match the Figma file and the clickable prototype.
- Font: the design uses **Plus Jakarta Sans**. The app currently uses the system font; to switch, add the font files under `composeApp/src/commonMain/composeResources/font/` and update `theme/Theme.kt`.

## Next steps

1. **Backend & auth:** e.g. Firebase or Supabase for accounts, storage and project data.
2. **Video upload:** a platform picker (Android Photo Picker, iOS PHPicker) via `expect`/`actual`, plus resumable uploads.
3. **AI editing pipeline (server side):** transcription, highlight detection, silence and filler cuts, captions, music, then rendering with FFmpeg.
4. **Playback:** a real video player (ExoPlayer/Media3 on Android, AVPlayer on iOS).
5. **Publishing:** YouTube Data API and Instagram Graph API.

`mobile/` contains an earlier Expo (React Native) starter that this app doesn't use. It can be deleted.
