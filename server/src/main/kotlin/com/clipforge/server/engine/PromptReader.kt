package com.clipforge.server.engine

/**
 * What a written prompt asks for. Every field is null (or empty) when the prompt doesn't say,
 * so the edit type's defaults and the user's switches decide.
 */
data class PromptIntent(
    val targetSeconds: Int? = null,
    val fastPace: Boolean? = null,
    val music: Boolean? = null,
    /** "calm music", "energetic beat"...: the music's mood, separate from the editing pace. */
    val musicMood: MusicMood? = null,
    val captions: Boolean? = null,
    val zooms: Boolean? = null,
    val color: ColorLook? = null,
    /** Keep the opening (the user said "keep the intro"). */
    val keepIntro: Boolean = false,
    /** Cut waiting, menus and loading screens hard. */
    val cutDeadTime: Boolean = false,
    /** Words to look for in what's said (from "kills", "funny", "the part about pricing"...). */
    val focusWords: Set<String> = emptySet(),
    /** Make a highlight reel rather than a tightened full video. */
    val highlights: Boolean = false,
    /** A game the prompt names, for titles and tags. */
    val game: String? = null,
    /** Spoken language the prompt names ("hindi" → "hi"). */
    val language: String? = null,
) {
    /** Short descriptions of what was understood, shown in the edit summary. */
    fun describe(): List<String> = buildList {
        targetSeconds?.let { add("length about ${it}s") }
        fastPace?.let { add(if (it) "fast pace" else "calm pace") }
        music?.let { add(if (it) "with ${musicMood?.label?.plus(" ") ?: ""}music" else "no music") }
        captions?.let { add(if (it) "with captions" else "no captions") }
        zooms?.let { add(if (it) "with zooms" else "no zooms") }
        color?.let { add("${it.label} colour") }
        if (keepIntro) add("keep the intro")
        if (cutDeadTime) add("cut dead time")
        if (highlights) add("highlights only")
        if (focusWords.isNotEmpty()) add("focus on " + focusWords.take(4).joinToString(", "))
        game?.let { add(it) }
    }
}

/**
 * Understands the free-text prompt ("make a 30 second short of my best kills, no music").
 *
 * It's a rule-based reader, not a large language model: it looks for the phrases people use when
 * asking for an edit (lengths, pace, music, captions, colour looks, "best moments", "kills",
 * "the part about…") in English and common Hindi/Hinglish. The optional Claude planner reads
 * prompts with full understanding when an API key is set (see ClaudePlanner).
 */
object PromptReader {

    /** Things people ask a highlight reel to be about, and the spoken words that go with them. */
    private val TOPICS: Map<List<String>, Set<String>> = mapOf(
        listOf("kill", "kills", "killing", "killed", "killer", "headshot", "headshots", "frag", "frags", "fragging", "elimination", "eliminations", "knock", "knocks", "finish", "finishes") to
            setOf("kill", "killed", "kills", "headshot", "dead", "down", "eliminated", "one", "shot", "ace", "double", "triple"),
        listOf("funny", "fun", "laugh", "comedy", "fails", "fail", "lol") to
            setOf("haha", "lol", "funny", "laugh", "what", "bro", "dude", "no", "why", "bhai"),
        listOf("win", "wins", "victory", "clutch", "clutches", "ace", "aces") to
            setOf("win", "won", "victory", "clutch", "ace", "gg", "yes", "lets", "go", "jeet"),
        listOf("attack", "attacks", "raid", "raids", "three star", "3 star", "stars") to
            setOf("attack", "star", "stars", "three", "destroyed", "townhall", "hall", "base"),
        listOf("boss", "bosses", "fight", "fights", "combat", "action") to
            setOf("boss", "fight", "down", "shoot", "push", "kill", "dead", "reload"),
    )

    private val GAMES = linkedMapOf(
        "clash of clans" to "Clash of Clans", "coc" to "Clash of Clans", "clash royale" to "Clash Royale",
        "division resurgence" to "The Division Resurgence", "division" to "The Division Resurgence",
        "valorant" to "Valorant", "bgmi" to "BGMI", "pubg" to "PUBG", "free fire" to "Free Fire",
        "minecraft" to "Minecraft", "fortnite" to "Fortnite", "call of duty" to "Call of Duty", "cod" to "Call of Duty",
        "gta" to "GTA", "apex" to "Apex Legends", "cs2" to "Counter-Strike 2", "counter strike" to "Counter-Strike 2",
    )

    private val STOP = setOf(
        "the", "a", "an", "and", "or", "of", "to", "in", "on", "at", "for", "with", "my", "me", "i", "it", "is",
        "this", "that", "video", "part", "parts", "where", "about", "talk", "talks", "talking", "please", "make",
        "edit", "keep", "only", "just", "some", "all", "from", "into", "be", "so", "do", "want", "like", "more",
    )

    fun read(prompt: String): PromptIntent {
        val text = " " + prompt.lowercase().replace(Regex("[^\\p{L}\\p{N}&]+"), " ") + " "
        fun has(vararg phrases: String) = phrases.any { " $it " in text }
        fun negated(vararg things: String) = things.any { t ->
            has("no $t", "without $t", "dont add $t", "don t add $t", "remove $t", "no need of $t", "$t nahi", "$t mat")
        }

        // Length: "30 seconds", "30s", "1 minute", "2 min", "under a minute", "1 minute ka"
        var target: Int? = null
        Regex("(\\d+(?:\\.\\d+)?)\\s*(seconds|second|secs|sec|s|minutes|minute|mins|min|m)\\b").find(text)?.let { m ->
            val n = m.groupValues[1].toDouble()
            target = if (m.groupValues[2].startsWith("m")) (n * 60).toInt() else n.toInt()
        }
        if (target == null && has("under a minute", "less than a minute", "one minute", "a minute")) target = 59
        if (target == null && has("half a minute", "half minute")) target = 30
        target = target?.coerceIn(5, 3 * 60 * 60)

        // Music mood words right before "music"/"beat"/"bgm" describe the music, not the pace.
        val musicMood = Regex("(calm|chill|relaxed|soft|lofi|lo fi|slow|peaceful|energetic|upbeat|hype|fast|epic|intense)\\s+(music|beat|beats|bgm|song|track)").find(text)?.groupValues?.get(1)?.let { w ->
            when (w) {
                "calm", "soft", "slow", "peaceful", "relaxed" -> MusicMood.Calm
                "chill", "lofi", "lo fi" -> MusicMood.Chill
                else -> MusicMood.Energetic
            }
        }
        val paceText = Regex("(calm|chill|relaxed|soft|lofi|lo fi|slow|peaceful|energetic|upbeat|hype|fast|epic|intense)\\s+(music|beat|beats|bgm|song|track)").replace(text, " ")
        fun pace(vararg phrases: String) = phrases.any { " $it " in paceText }
        val fast = when {
            pace("fast", "fast paced", "energetic", "hype", "tight", "quick", "snappy", "punchy", "high energy", "tez") -> true
            pace("calm", "slow", "relaxed", "chill", "smooth", "aaram se") -> false
            else -> null
        }
        val music = when {
            negated("music", "bgm", "background music", "song", "songs") -> false
            has("music", "bgm", "background music", "beat", "beats", "song") -> true
            else -> null
        }
        val captions = when {
            negated("captions", "subtitles", "subs", "text") -> false
            has("captions", "caption", "subtitles", "subtitle", "subs") -> true
            else -> null
        }
        val zooms = when {
            negated("zoom", "zooms", "effects", "zoom ins") -> false
            has("zoom", "zooms", "zoom in", "zoom ins", "punch in", "effects", "fx") -> true
            else -> null
        }
        val color = when {
            has("black and white", "b&w", "black white", "monochrome", "grayscale", "greyscale") -> ColorLook.Mono
            has("cinematic", "film look", "movie look", "filmic") -> ColorLook.Cinematic
            has("warm", "golden", "sunny") -> ColorLook.Warm
            has("vivid", "colorful", "colourful", "vibrant", "saturated", "bright colors", "bright colours") -> ColorLook.Vivid
            has("natural", "no filter", "original colors", "original colours") -> ColorLook.Natural
            else -> null
        }

        val focus = mutableSetOf<String>()
        var highlights = has("highlight", "highlights", "best moments", "best parts", "best part", "montage", "top moments")
        for ((asked, spoken) in TOPICS) {
            if (asked.any { " $it " in text }) {
                focus += spoken
                highlights = true
            }
        }
        // "the part where I talk about pricing" / "focus on pricing" / "about the new update"
        Regex("(?:about|focus on|focusing on|regarding|on the topic of|related to)\\s+([\\p{L}\\p{N} ]{2,40})").findAll(text).forEach { m ->
            m.groupValues[1].split(" ").filter { it.length >= 3 && it !in STOP }.take(4).forEach { focus += it }
        }

        val game = GAMES.entries.firstOrNull { (k, _) -> " $k " in text }?.value
        val language = when {
            has("hindi", "hinglish") -> "hi"
            has("english") -> "en"
            else -> null
        }

        return PromptIntent(
            targetSeconds = target,
            fastPace = fast,
            music = music ?: musicMood?.let { true },
            musicMood = musicMood,
            captions = captions,
            zooms = zooms,
            color = color,
            keepIntro = has("keep the intro", "keep intro", "keep the start", "keep the beginning", "keep my intro"),
            cutDeadTime = has("boring", "dead time", "loading", "waiting", "menu", "menus", "lobby", "afk", "useless", "faltu"),
            focusWords = focus,
            highlights = highlights,
            game = game,
            language = language,
        )
    }
}
