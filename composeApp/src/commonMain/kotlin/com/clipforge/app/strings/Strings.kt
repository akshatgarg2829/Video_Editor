package com.clipforge.app.strings

/**
 * Every piece of text the app shows lives here, grouped by feature.
 *
 * - Fixed text is a `const val`.
 * - Text that includes values is a function, so the wording and the order of the values stay in one place.
 *
 * This file has no dependencies, so every layer (domain, data, presentation, UI) can use it.
 * When the app is translated, these entries move to `composeResources/values/strings.xml`
 * with the same names, and call sites change from `Strings.X` to `stringResource(Res.string.x)`.
 */
object Strings {

    object App {
        const val NAME = "Clipforge AI"
        const val VERSION = "1.0.0"
        const val VERSION_LABEL = "$NAME · version $VERSION"
    }

    object Common {
        const val BACK = "Back"
        const val CLOSE = "Close"
        const val CANCEL = "Cancel"
        const val TRY_AGAIN = "Try again"
        const val CONTINUE = "Continue"
        const val SELECTED = "Selected"
        const val EDIT = "Edit"
        const val DONE = "Done"
        const val ALL = "All"
        const val JUST_NOW = "Just now"
        const val SEPARATOR = " · "
        const val NEW_PROJECT = "New project"
        const val LOADING = "Loading"

        fun percent(value: Int) = "$value%"
    }

    /** "Last changed" labels, e.g. "10 min ago". */
    object Time {
        const val YESTERDAY = "Yesterday"
        fun minutesAgo(n: Long) = "$n min ago"
        fun hoursAgo(n: Long) = "${n}h ago"
        fun daysAgo(n: Long) = "$n days ago"
        fun weeksAgo(n: Long) = if (n == 1L) "1 week ago" else "$n weeks ago"
        fun monthsAgo(n: Long) = if (n == 1L) "1 month ago" else "$n months ago"
    }

    object Units {
        const val GB = "GB"
        const val MB = "MB"
        const val VIDEO = "video"
        const val PLATFORM = "platform"
        const val AI_TOOL = "AI tool"
        const val UNTITLED_PROJECT = "Untitled project"

        fun gigabytes(value: String) = "$value $GB"
        fun megabytes(value: Int) = "$value $MB"
        fun count(count: Int, singular: String, plural: String) = "$count ${if (count == 1) singular else plural}"
    }

    object Greeting {
        const val MORNING = "Good morning"
        const val AFTERNOON = "Good afternoon"
        const val EVENING = "Good evening"
    }

    // ---------------------------------------------------------------- Domain labels

    object EditTypes {
        const val YOUTUBE = "YouTube Long"
        const val YOUTUBE_SHORT = "YouTube"
        const val YOUTUBE_DESC = "Smart cuts, chapters, B-roll and captions"
        const val SHORTS = "Shorts / Reels"
        const val SHORTS_SHORT = "Shorts"
        const val SHORTS_DESC = "Best moments auto-clipped to 9:16"
        const val GAMING = "Gaming Montage"
        const val GAMING_SHORT = "Gaming"
        const val GAMING_DESC = "Kills, clutches and hype moments + FX"
        const val PODCAST = "Podcast / Talk"
        const val PODCAST_SHORT = "Podcast"
        const val PODCAST_DESC = "Speaker focus and filler-word removal"
    }

    object ProjectStatuses {
        const val READY = "Ready"
        const val EDITING = "Editing"
        const val DRAFT = "Draft"

        fun editingProgress(type: String, percent: Int) = "$type · AI editing $percent%"
        fun notStarted(type: String) = "$type · Not started"
        fun updated(type: String, updated: String) = "$type · $updated"
    }

    object AuthProviders {
        const val GOOGLE = "Google"
        const val APPLE = "Apple"
    }

    object AspectRatios {
        const val LANDSCAPE = "16:9"
        const val PORTRAIT = "9:16"
        const val SQUARE = "1:1"
    }

    object TargetLengths {
        const val AUTO = "Auto"
        const val ONE_MINUTE = "60 s"
        const val TEN_MINUTES = "10 min"
        const val FULL = "Full"
    }

    object AiTools {
        const val REMOVE_SILENCES = "Remove silences & mistakes"
        const val REMOVE_SILENCES_DESC = "Cuts dead air, retakes, menus"
        const val CAPTIONS = "Auto captions"
        const val CAPTIONS_DESC = "Word-by-word captions in the video"
        const val HYPE_FX = "Hype moments & FX"
        const val HYPE_FX_DESC = "Punch-in zooms and flash transitions"
        const val MUSIC = "Background music"
        const val MUSIC_DESC = "Royalty-free, auto-ducked under voice"
        const val REMOVE_FILLERS = "Remove filler words"
        const val REMOVE_FILLERS_DESC = "Cuts \"umm\", \"uh\" and stutters"
        const val COLOR_GRADE = "Color grade"
        const val COLOR_GRADE_DESC = "A look that fits the edit type"
        const val CLEAN_AUDIO = "Clean & level sound"
        const val CLEAN_AUDIO_DESC = "Less background noise, YouTube loudness"
    }

    object JobStages {
        const val ANALYSING = "Measuring sound, motion & scenes"
        const val TRANSCRIBING = "Listening to every word"
        const val PLANNING = "Finding the best moments"
        const val RENDERING = "Cutting, effects, music & captions"
        const val SAVING = "Saving your edit"
    }

    object VideoQualities {
        const val HD = "720p"
        const val FULL_HD = "1080p"
        const val ULTRA_HD = "4K"
    }

    object FrameRates {
        const val FPS_30 = "30 fps"
        const val FPS_60 = "60 fps"
    }

    object Destinations {
        const val YOUTUBE = "YouTube"
        const val YOUTUBE_SHORTS = "YouTube Shorts"
        const val INSTAGRAM_REELS = "Instagram Reels"
        const val DEVICE = "Save to device"
        const val YOUTUBE_MARK = "YT"
        const val YOUTUBE_SHORTS_MARK = "S"
        const val INSTAGRAM_REELS_MARK = "IG"
    }

    object ReportPeriods {
        const val WEEK = "Week"
        const val MONTH = "Month"
        const val YEAR = "Year"
    }

    /** Starting prompts suggested for each kind of edit. */
    object Briefs {
        const val GAMING = "Make a 10-minute highlight video. Keep all the clutch fights, cut the looting and menus, add hype music and big captions."
        const val SHORTS = "Find the 5 most engaging moments and turn each into a 45-second vertical Short with captions."
        const val YOUTUBE = "Tighten the pacing, remove mistakes, add chapters and B-roll where I mention products."
        const val PODCAST = "Remove filler words and long pauses, keep the camera on whoever is speaking."
    }

    object Errors {
        const val WRONG_CREDENTIALS = "Wrong email or password."
        const val WRONG_PASSWORD = "That password isn't right."
        const val EXPORT_NOT_ON_THIS_PHONE = "Saving videos isn't available on this phone yet."
        const val LOGIN_FAILED = "Couldn't log in. Try again."
        const val SIGN_IN_FAILED = "Couldn't sign in."
        const val SIGN_UP_FAILED = "Couldn't create your account. Try again."
        const val REQUEST_FAILED = "Something went wrong. Please try again."
        const val EMAIL_TAKEN = "An account with this email already exists. Try logging in."
        const val SESSION_EXPIRED = "Your session has expired. Please log in again."
        const val PROJECT_GONE = "This project no longer exists."
        const val PROJECT_CREATE_FAILED = "Couldn't create the project. Try again."
        const val EXPORT_FAILED = "Export failed. Try again."
        const val JOB_LOST = "Lost track of this edit."
        const val JOB_FAILED = "The edit failed. Please try again."
        const val SERVER_UNREACHABLE = "Can't reach the server. Check your connection and that the server is running."
        const val TOO_MANY_ATTEMPTS = "Too many attempts. Please wait a minute and try again."
        const val SERVER_ERROR = "Something went wrong on our side. Please try again."
        const val UNEXPECTED_RESPONSE = "Got an unexpected reply from the server. Please try again."
        const val MEDIA_GONE = "This video no longer exists. Upload it again."
        const val UPLOAD_INCOMPLETE = "The upload didn't finish. Try again."
        const val UPLOAD_LINK_EXPIRED = "The upload took too long. Try again."
        const val FILE_TOO_LARGE = "This video is bigger than expected. Pick it again."
        const val VIDEO_UNREADABLE = "Couldn't read this video from your phone. Try another one."
        fun providerNotAvailable(provider: String) = "$provider sign-in isn't available yet. Use your email for now."
    }

    // ---------------------------------------------------------------- Screens

    object Onboarding {
        const val HEADLINE = "Edit like a pro.\nIn minutes, with AI."
        const val BODY = "Upload raw footage, tell the AI what you need — YouTube videos, Shorts or gaming montages — and get a ready-to-post edit."
        const val GET_STARTED = "Get started"
        const val HAVE_ACCOUNT = "I already have an account"
        const val CHIP_SILENCES = "Silences removed"
        const val CHIP_CAPTIONS = "Auto captions"
        const val CHIP_SHORTS = "9:16 Shorts"
    }

    object Login {
        const val TITLE = "Welcome back"
        const val SUBTITLE = "Log in to keep creating with ${App.NAME}."
        const val EMAIL = "Email"
        const val EMAIL_PLACEHOLDER = "you@example.com"
        const val PASSWORD = "Password"
        const val PASSWORD_PLACEHOLDER = "At least 8 characters"
        const val SHOW_PASSWORD = "Show password"
        const val HIDE_PASSWORD = "Hide password"
        const val FORGOT_PASSWORD = "Forgot password?"
        const val LOG_IN = "Log in"
        const val OR_CONTINUE_WITH = "or continue with"
        const val NO_ACCOUNT = "Don't have an account?"
        const val SIGN_UP = "Sign up"

        const val ERROR_EMAIL_BLANK = "Enter your email"
        const val ERROR_EMAIL_INVALID = "Enter a valid email, like you@example.com"
        const val ERROR_PASSWORD_BLANK = "Enter your password"
        fun errorPasswordTooShort(min: Int) = "Password must be at least $min characters"
    }

    object SignUp {
        const val TITLE = "Create your account"
        const val SUBTITLE = "Start editing with ${App.NAME} in a minute."
        const val NAME = "Name"
        const val NAME_PLACEHOLDER = "Your name"
        const val CREATE_ACCOUNT = "Create account"
        const val HAVE_ACCOUNT = "Already have an account?"
        const val LOG_IN = "Log in"
        const val TERMS = "By creating an account you agree to the Terms and Privacy Policy."

        const val ERROR_NAME_BLANK = "Enter your name"
        fun errorNameTooLong(max: Int) = "Name must be $max characters or fewer"
    }

    object Dashboard {
        const val READY_TO_CREATE = "Ready to create?"
        const val NOTIFICATIONS = "Notifications"
        const val NOTIFICATIONS_UNREAD = "Notifications, unread"
        const val ALL_CAUGHT_UP = "You're all caught up."
        const val CTA_TITLE = "Start a new AI edit"
        const val CTA_BODY = "Upload footage — AI cuts, captions and exports it for you."
        const val THIS_MONTH = "This month"
        const val VIEW_REPORT = "View report"
        const val EDIT_FOR = "Edit for…"
        const val RECENT_PROJECTS = "Recent projects"
        const val SEE_ALL = "See all"
        const val NO_PROJECTS = "No projects yet — start your first AI edit above."
    }

    object Drawer {
        const val OPEN_MENU = "Open menu"
        const val SECTION_WORKSPACE = "WORKSPACE"
        const val SECTION_ACCOUNT = "ACCOUNT"
        const val HOME = "Home"
        const val PROJECTS = "My projects"
        const val REPORTS = "Reports & analytics"
        const val NOTIFICATIONS = "Notifications"
        const val NEW_EDIT = "New AI edit"
        const val PROFILE = "Profile & settings"
        const val CONNECTED_ACCOUNTS = "Connected accounts"
        const val UPGRADE = "Upgrade to Pro"
        const val UPGRADE_NOTE = "4K exports and more AI minutes"
        const val HELP = "Help & feedback"
        const val UNREAD = "Unread"

        fun planUsage(used: Int, total: Int) = "$used of $total AI minutes used"
        fun projectCount(count: Int) = "$count projects"
    }

    /** The upload notification (Android). */
    object UploadNotification {
        const val CHANNEL = "Uploads"
        const val CHANNEL_DESCRIPTION = "Progress of videos being uploaded"
        const val DONE_TITLE = "Upload finished"
        const val DONE_TEXT = "Open Clipforge to start the AI edit."
        const val FAILED_TITLE = "Upload failed"

        fun uploading(fileName: String) = "Uploading $fileName"
        fun percent(percent: Int) = "$percent%"
    }

    object NewProject {
        const val TITLE = Common.NEW_PROJECT
        const val WHAT_ARE_YOU_MAKING = "What are you making?"
        const val TAP_TO_UPLOAD = "Tap to upload footage"
        const val FORMATS = "MP4, MOV, MKV · up to 2 GB · 4K"
        const val UPLOADED = "Uploaded"
        const val CANCEL_UPLOAD = "Cancel upload"
        const val HINT_UPLOAD_FIRST = "Upload a video to continue"
        const val HINT_UPLOADING = "Uploading… pick the video type meanwhile, or leave: it keeps going"
        const val SOURCE_GALLERY = "Gallery"
        const val SOURCE_FILES = "Files"
        const val SOURCE_DRIVE = "Drive"
        const val SOURCE_RECORD = "Record"

        const val UPLOAD_FAILED = "Upload failed"
        const val RETRY = "Try again"
        const val PICKER_UNAVAILABLE = "Picking videos on this device arrives in a later update."

        fun sourceSoon(source: String) = "$source arrives in a later update. Use Gallery or Files for now."
        fun uploadProgress(uploaded: String, total: String, duration: String) = "$uploaded of $total · $duration footage"
        fun uploadDone(total: String, duration: String) = "$total · $duration footage · Uploaded"
    }

    object AiSettings {
        const val TITLE = "AI edit settings"
        const val BRIEF_LABEL = "Tell the AI what you want"
        const val BRIEF_PLACEHOLDER = "e.g. Keep the funny moments, cut the menus, add captions"
        const val BRIEF_SUPPORTING = "AI understands plain language"
        const val OUTPUT_FORMAT = "Output format"
        const val TARGET_LENGTH = "Target length"
        const val AI_TOOLS = "AI tools"
        const val GENERATE = "Generate AI edit"
        const val VIDEO_LOADING = "Your video is still loading. Try again in a moment."
        const val CHECK_SETTINGS = "Check your settings and try again."
        const val ERROR_NO_TOOLS = "Turn on at least one AI tool"

        fun errorBriefTooShort(min: Int) = "Tell the AI a bit more (at least $min characters)"
        fun summary(tools: String, aspect: String, length: String, minutes: Int) =
            "$tools on · $aspect · $length · about $minutes min to render"
    }

    object Processing {
        const val TITLE_WORKING = "AI is editing"
        const val TITLE_DONE = "Your edit is ready"
        const val READY_TO_PREVIEW = "Ready to preview"
        const val PREVIEW = "Preview your edit"
        const val KEEP_IN_BACKGROUND = "Keep editing in background"
        const val NOTIFY_NOTE = "We'll notify you when it's ready — you can close the app."

        fun minutesLeft(minutes: Int) = "About $minutes min left"
        fun outputWithTarget(target: String, source: String) = "$target from $source"
        fun outputFromSource(source: String) = "from $source of footage"
        fun subtitle(type: String, aspect: String, output: String) = "$type · $aspect · $output"
    }

    object Editor {
        const val TITLE = "Editor"
        const val UNDO = "Undo"
        const val EXPORT = "Export"
        const val PLAY = "Play"
        const val PAUSE = "Pause"
        const val STILL_RENDERING = "AI is still finishing this edit — you're seeing a draft."
        const val CAPTION_PREVIEW_START = "THAT WAS "
        const val CAPTION_PREVIEW_HIGHLIGHT = "INSANE!"
        const val TRACK_VIDEO = "Video"
        const val TRACK_TEXT = "Text"
        const val TRACK_MUSIC = "Music"
        const val TRACK_FX = "FX"
        const val AI_SUGGESTIONS = "AI suggestions"
        const val ALL_APPLIED = "All applied"
        const val APPLIED = "Applied"
        const val APPLY = "Apply"
        const val TOOL_AI = "AI"
        const val TOOL_TRIM = "Trim"
        const val TOOL_CAPTIONS = "Captions"
        const val TOOL_MUSIC = "Music"
        const val TOOL_TEXT = "Text"
        const val TOOL_CROP = "Crop"

        const val ORIGINAL_FOOTAGE = "Original footage"
        const val EDITED_VIDEO = "AI edit"
        const val VIDEO_LOAD_FAILED = "Couldn't load the video. Showing a preview instead."
        const val VIDEO_PLAY_FAILED = "The video stopped playing. Tap play to try again."
        const val VIDEO_NOT_ON_IPHONE = "Video playback on iPhone is coming soon."
        const val SEEK = "Timeline: tap to jump to a moment"
        const val WHAT_AI_DID = "What the AI did"
        const val UPDATE_EDIT = "Update edit"
        const val NO_SUGGESTIONS = "No suggestions: this edit already uses every tool."
        const val NO_EDIT_YET = "Suggestions appear once the AI edit has finished."
        const val PLANNED_BY_CLAUDE = "Planned with Claude"
        fun updateEdit(count: Int) = "Update edit with $count change${if (count == 1) "" else "s"}"
        const val REEDIT_FAILED = "Couldn't start the new edit. Try again."
        const val DELETE_PROJECT = "Delete project"
        const val DELETE_TITLE = "Delete this project?"
        const val DELETE_BODY = "Its videos and edits are deleted for good."
        const val DELETE = "Delete"

        const val CAPTIONS_TITLE = "Captions"
        const val CAPTIONS_SHOW = "Show on video"
        const val CAPTIONS_LOADING = "Loading captions…"
        const val CAPTIONS_NONE = "This video has no captions yet. Turn on Auto captions in AI settings, then generate a new edit."
        const val CAPTIONS_NO_VIDEO = "Captions appear here once the project has a real video."
        const val CAPTIONS_LOAD_FAILED = "Couldn't load the captions."
        const val CAPTIONS_HINT = "Tap a line to jump to it."
        const val BACK_TO_AI = "AI suggestions"

        fun toReview(count: Int) = "$count to review"
        fun toolSoon(tool: String) = "$tool tools arrive with the video engine."
        fun captionCount(count: Int) = if (count == 1) "1 line" else "$count lines"
        fun time(position: String, duration: String) = "$position / $duration"
        fun savedSubtitle(edit: String, source: String) = "Saved · $edit edit from $source"
    }

    object Export {
        const val TITLE = "Export & share"
        const val QUALITY = "Quality"
        const val FRAME_RATE = "Frame rate"
        const val PUBLISH_TO = "Share to after saving"
        const val AI_METADATA = "AI-written title & tags"
        const val EXPORT_AND_PUBLISH = "Export & save"
        const val EXPORTING = "Exporting…"
        const val RENDERING = "Rendering on the server…"
        const val SAVING = "Saving to your gallery…"
        const val SUCCESS_TITLE = "Saved to your gallery"
        const val SHARE_TO = "Share it"
        const val SHARE_MORE = "More apps"
        const val COPY_TITLE = "Copy title & tags"
        const val COPIED = "Title and tags copied. Paste them when you post."
        const val NO_EDIT = "This project has no finished AI edit to export yet."
        fun shareTo(app: String) = "Share to $app"
        fun saved(quality: String, size: String, file: String) = "$quality · $size · $file, in Movies/Clipforge."
        const val BACK_TO_HOME = "Back to home"
        const val OPEN_PROJECTS = "Open Projects"
        const val SAVED_TO_DEVICE = "saved to your device"
        const val ERROR_NO_DESTINATION = "Choose at least one place to publish or save"

        fun publishedTo(platforms: String) = "published to $platforms"
        fun success(quality: String, size: String, where: String) =
            "Exported in $quality · $size and $where. We saved a copy in Projects."
        fun summary(duration: String, aspect: String, quality: String, size: String) = "$duration · $aspect · $quality · $size"
        fun metadataDetails(tags: String, thumbnails: Int) = "$tags · Thumbnail: $thumbnails options ready"
    }

    object Projects {
        const val TITLE = "Projects"
        const val SEARCH = "Search projects"
        const val EMPTY = "No projects yet. Tap + to start your first AI edit."
        const val NO_MATCH = "No projects match. Try another search or filter."
    }

    object Reports {
        const val TITLE = "Reports"
        const val TAP_A_BAR = "Tap a bar to see the number"
        const val SHOW_TABLE = "Show table"
        const val SHOW_CHART = "Show chart"
        const val EDITS_BY_TYPE = "Edits by type"
        const val CLOUD_STORAGE = "Cloud storage"

        fun videos(count: Int) = "$count videos"
        fun selectedBar(label: String, count: Int) = "$label · ${videos(count)}"
        fun barDescription(label: String, count: Int) = "$label: ${videos(count)}"
        fun share(count: Int, percent: Int) = "$count · $percent%"
        fun storage(used: String, total: String) = "$used of $total GB"
    }

    object Account {
        const val TITLE = "Account"
        const val NAME = "Name"
        const val EMAIL = "Email"
        const val SAVE = "Save"
        const val SAVED = "Saved."
        const val PASSWORD_SECTION = "PASSWORD"
        const val CURRENT_PASSWORD = "Current password"
        const val NEW_PASSWORD = "New password"
        const val CHANGE_PASSWORD = "Change password"
        const val PASSWORD_CHANGED = "Password changed. Other phones were signed out."
        const val DANGER_SECTION = "DELETE ACCOUNT"
        const val DELETE_ACCOUNT = "Delete my account"
        const val DELETE_EXPLAIN = "Deletes your projects, videos and edits for good. This can't be undone."
        const val DELETE_CONFIRM_TITLE = "Delete your account?"
        const val DELETE_CONFIRM_BODY = "Enter your password to delete everything. This can't be undone."
        const val DELETE_CONFIRM = "Delete forever"
        const val CANCEL = "Cancel"
        const val ERROR_NAME_BLANK = "Enter your name"

        // Forgot password
        const val FORGOT_TITLE = "Reset your password"
        const val FORGOT_SUBTITLE = "We'll email you a 6-digit code."
        const val SEND_CODE = "Send code"
        const val CODE_SENT = "If that email has an account, a code is on its way. It works for 30 minutes."
        const val CODE = "6-digit code"
        const val RESET = "Set new password"
        const val RESET_DONE = "Password changed. Log in with your new password."
        const val CODE_WRONG = "That code is wrong or has expired. Ask for a new one."
        const val ERROR_CODE = "Enter the 6-digit code from the email"
        const val RESEND = "Send a new code"
    }

    object Notifications {
        const val TITLE = "Notifications"
        const val EMPTY = "Nothing yet. You'll see a note here when an edit or export is ready."
        const val MARK_ALL_READ = "Mark all read"
        const val LOAD_FAILED = "Couldn't load notifications."
    }

    object Help {
        const val TITLE = "Help & FAQ"
        const val CONTACT = "Still stuck? Email support@clipforge.app"
        val FAQ = listOf(
            "What does the AI actually do?" to "It listens to every word, measures loudness, motion and scene changes every half second, and scores each moment. Then it keeps the best parts for your edit type: highlights for Shorts and Gaming, everything worth keeping (tightened) for YouTube and podcasts. It cuts silences, \"umm\"s and long pauses, and adds zooms, captions, colour and music if you leave those on.",
            "How do I tell it what I want?" to "Write it in the prompt on the AI settings screen, for example: \"30 second short of my best kills, no music, cinematic\". It understands lengths, pace, music, captions, zooms, colour looks, \"keep the intro\", \"remove the boring parts\", topics and game names, in English and Hinglish.",
            "Why are my captions wrong?" to "Captions come from speech-to-text. Loud game sound, music or several people talking at once make it harder. Speak clearly over the gameplay, and on your own server set the language (CAPTION_LANGUAGE) and the voice-detection model.",
            "Is the music safe to post on YouTube?" to "Yes. The music is composed by the app for each edit, so it's royalty-free and won't get a copyright claim.",
            "How do I post to YouTube or Instagram?" to "Export the edit: it's saved to your gallery in Movies/Clipforge. Then tap Share to YouTube or Instagram. The AI's title and tags can be copied with one tap.",
            "Can I change an edit?" to "Open it in the Editor and apply the AI's suggestions (music, captions, a vertical Short...), then tap Update edit. The new version is ready in a fraction of the time, because the footage is already analysed.",
            "How long can my videos be?" to "Up to 2 GB per upload. A 10-minute video usually takes a few minutes to edit, depending on the server.",
        )
    }

    object Legal {
        const val PRIVACY_TITLE = "Privacy policy"
        const val TERMS_TITLE = "Terms of use"
        const val PRIVACY = "Clipforge stores your account (name, email and a scrambled form of your password), the videos you upload, the edits made from them, and their captions, so you can use them in the app. Your videos are processed on Clipforge's servers and are never shown to anyone else or used to train AI models. If the AI planner powered by Claude is turned on, the text of what's said in your video and your prompt (never the video) are sent to Anthropic to plan the edit. You can delete your account at any time from Profile > Account; that deletes your videos, edits and data for good. Contact: support@clipforge.app."
        const val TERMS = "You may upload only videos you have the right to use. You keep all rights to your videos and edits. Don't use Clipforge to make content that is illegal or that harms others. The service is provided as it is; edits are made automatically and you should check them before publishing. We may change these terms, and will tell you in the app when we do. Contact: support@clipforge.app."
    }

    object Plans {
        const val FREE = "Free plan"
    }

    object Profile {
        const val TITLE = "Profile"
        const val AI_MINUTES = "AI edit minutes"
        const val UPGRADE = "Upgrade to Pro — 4K, unlimited exports"
        const val PREFERENCES = "PREFERENCES"
        const val ACCOUNT = "ACCOUNT"
        const val NOTIFY_WHEN_READY = "Notify when edit is ready"
        const val UPLOAD_WIFI_ONLY = "Upload on Wi-Fi only"
        const val AUTO_PUBLISH = "Auto-publish when ready"
        const val LINK_CONNECTED_ACCOUNTS = "Connected accounts"
        const val LINK_EXPORT_QUALITY = "Default export quality"
        const val LINK_CAPTIONS = "Caption style & language"
        const val LINK_STORAGE = "Storage"
        const val LINK_HELP = "Help & FAQ"
        const val LINK_ACCOUNT = "Account & password"
        const val LINK_PRIVACY = "Privacy policy"
        const val LINK_TERMS = "Terms of use"
        const val VALUE_CONNECTED_ACCOUNTS = "YouTube, Instagram"
        const val VALUE_EXPORT_QUALITY = "1080p 60"
        const val VALUE_CAPTIONS = "Bold · English"
        const val VALUE_STORAGE = "12.4 GB"
        const val LOG_OUT = "Log out"
        const val LOG_OUT_TITLE = "Log out?"
        const val LOG_OUT_BODY = "Edits that are still rendering keep going on our servers."
        const val EDIT_PROFILE_SOON = "Profile editing arrives with the backend."
        const val UPGRADE_SOON = "Plans and payments arrive with the backend."

        fun linkSoon(link: String) = "$link opens in a later update."
        fun planUsage(used: Int, total: Int) = "$used of $total used"
    }
}
