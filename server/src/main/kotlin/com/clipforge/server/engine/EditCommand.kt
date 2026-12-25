package com.clipforge.server.engine

import kotlinx.serialization.Serializable

/** What to do with the parts of the video the description is about. */
@Serializable
enum class CommandAction { None, Remove, KeepOnly }

/** What the description is about: things in the picture, gunshots, or words that are said. */
@Serializable
enum class TargetKind { Object, Gunshot, Speech }

@Serializable
data class CommandTarget(
    val kind: TargetKind,
    /** For objects, the detector's names (COCO: "motorcycle", "bicycle"…); for speech, the words. */
    val labels: Set<String> = emptySet(),
    /** How the user said it ("bike"), for the "Understood" line. */
    val said: String = "",
)

/**
 * The description turned into a clear instruction, for example "remove the parts with a bike" →
 * Remove [motorcycle, bicycle]; "only the part when the shot is fired" → KeepOnly [gunshot].
 */
@Serializable
data class EditCommand(
    val action: CommandAction = CommandAction.None,
    val targets: List<CommandTarget> = emptyList(),
    /** Take out the video's own sound ("mute it", "remove the background audio"). */
    val muteSource: Boolean = false,
    /** Clean up background noise, even for gameplay ("remove the noise"). */
    val denoise: Boolean = false,
    /** Things asked about that the engine can't see yet ("trees", "auto"). */
    val unknownThings: List<String> = emptyList(),
    /** Seconds to keep around each moment, if the description says so ("1 second before"). */
    val before: Double? = null,
    val after: Double? = null,
    /** "words" (the built-in reader) or "claude". */
    val readBy: String = "words",
    /** "Make 10 Shorts": how many separate videos to make from the best moments (2 or more). */
    val shortsCount: Int? = null,
    /** How long each of those is, in seconds ("of 10 s each"); null: the usual Short length. */
    val shortSeconds: Int? = null,
    /** "Make a montage": short plays cut on the music's beat, slow motion on the best, a build-up. */
    val montage: Boolean = false,
    /** "…best first": the montage opens with its best play instead of ending on it. */
    val montageBestFirst: Boolean = false,
    /** What the montage is made of, when the description says ("kill montage", "funny moments"). */
    val montageStyle: MontageStyle? = null,
    /** "in order", "as it happened": the plays in time order (null: a build-up, or best first). */
    val montageStory: Boolean = false,
) {
    val isEmpty: Boolean get() = action == CommandAction.None && !muteSource && !denoise && shortsCount == null && !montage
    val isSeries: Boolean get() = (shortsCount ?: 0) >= 2

    /** "remove every part with bike", "keep only the gunshots", "mute the video's own sound". */
    fun describe(): List<String> = buildList {
        val things = targets.joinToString(" or ") { t ->
            when (t.kind) {
                TargetKind.Gunshot -> "gunshots"
                TargetKind.Speech -> "where you say \"${t.labels.joinToString(" ")}\""
                TargetKind.Object -> t.said.ifBlank { t.labels.joinToString("/") }
            }
        }
        when (action) {
            CommandAction.Remove -> add("remove every part with $things")
            CommandAction.KeepOnly -> add("keep only the parts with $things")
            CommandAction.None -> Unit
        }
        if (montage) {
            val unit = if (montageStyle == MontageStyle.Kills || montageStyle == MontageStyle.Mix) "kill" else "play"
            add("make a montage" + (montageStyle?.let { " of ${it.label}" } ?: "") + when {
                montageStory -> " in the order they happened"
                montageBestFirst -> " opening with the best $unit"
                else -> " ending on the best $unit"
            })
        }
        shortsCount?.let { n -> add("make $n Shorts" + (shortSeconds?.let { " of $it s each" } ?: "") + " from the best moments") }
        if (muteSource) add("mute the video's own sound")
        if (denoise) add("clean up background noise")
    }
}

/**
 * The built-in reader: English and Hinglish words and phrases, no AI. With an Anthropic API key,
 * Claude reads the description instead (any phrasing), into the same [EditCommand].
 */
object CommandReader {
    /** What people call things → the detector's names. */
    val OBJECTS: Map<String, Set<String>> = buildMap {
        fun put(labels: Set<String>, vararg words: String) = words.forEach { put(it, labels) }
        put(setOf("motorcycle", "bicycle"), "bike", "bikes")
        put(setOf("motorcycle"), "motorbike", "motorbikes", "motorcycle", "motorcycles", "scooter", "scooters", "scooty", "scootie", "two wheeler", "two wheelers", "rider", "riders", "biker", "bikers")
        put(setOf("bicycle"), "cycle", "cycles", "bicycle", "bicycles", "cyclist", "cyclists", "saikil")
        put(setOf("car"), "car", "cars", "gaadi", "gadi", "gaadiyan", "gaadiya", "gadiyan", "taxi", "cab", "cabs", "suv", "suvs", "jeep")
        put(setOf("car", "motorcycle", "bicycle", "bus", "truck"), "vehicle", "vehicles", "traffic")
        put(setOf("truck"), "truck", "trucks", "lorry", "lorries", "tempo", "tractor")
        put(setOf("bus"), "bus", "buses", "busses")
        put(setOf("train"), "train", "trains", "metro")
        put(
            setOf("person"),
            "person", "persons", "people", "man", "men", "woman", "women", "boy", "boys", "girl", "girls", "guy", "guys",
            "kid", "kids", "child", "children", "human", "humans", "pedestrian", "pedestrians", "someone", "somebody",
            "aadmi", "log", "ladka", "ladki", "ladke", "ladkiyan", "insaan", "face", "faces",
        )
        put(setOf("dog"), "dog", "dogs", "kutta", "kutte", "puppy")
        put(setOf("cat"), "cat", "cats", "billi")
        put(setOf("bird"), "bird", "birds", "pigeon", "pigeons", "crow", "crows", "chidiya")
        put(setOf("cow"), "cow", "cows", "gaay", "gai", "buffalo")
        put(setOf("horse"), "horse", "horses", "ghoda")
        put(setOf("cell phone"), "phone", "phones", "mobile", "mobiles", "smartphone")
        put(setOf("laptop"), "laptop", "laptops")
        put(setOf("tv"), "tv", "television")
        put(setOf("traffic light"), "signal", "signals", "traffic light", "traffic lights")
        put(setOf("umbrella"), "umbrella", "umbrellas")
        put(setOf("bottle"), "bottle", "bottles")
        put(setOf("cup"), "cup", "cups", "glass", "mug")
        put(setOf("chair"), "chair", "chairs")
    }

    /** Words for gunfire and explosions (sudden loud sounds the analysis counts). */
    private val GUNSHOT = setOf(
        "shot", "shots", "shoot", "shooting", "gunshot", "gunshots", "gunfire", "firing", "fired", "fire", "gun", "guns",
        "goli", "goliyan", "bullet", "bullets", "spray", "explosion", "explosions", "blast", "blasts", "bang", "grenade",
    )

    /** Things people ask about that the detector doesn't know (yet). */
    private val UNSEEN = setOf(
        "tree", "trees", "ped", "road", "roads", "sky", "sun", "cloud", "clouds", "auto", "autos", "rickshaw", "rickshaws",
        "building", "buildings", "grass", "wall", "walls", "shop", "shops", "sign", "board",
    )

    private val KEEP_ONLY = listOf(
        "only", "sirf", "just", "nothing else", "the rest", "everything else", "extra part", "extra parts", "baaki", "baki",
        "all the extra", "rest of", "keep the part", "keep the parts", "show me the part", "i want the part", "i want the parts",
    )
    private val REMOVE = listOf(
        "remove", "cut", "delete", "erase", "hatao", "hata do", "hatado", "hata", "nikal", "nikalo", "nikaal", "without",
        "dont want", "don t want", "do not want", "dont show", "don t show", "skip", "drop", "get rid", "trim out", "no",
    )

    /** Number words, English and Hindi, for "ten shorts" / "das short". */
    private val NUMBERS = mapOf(
        "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "eleven" to 11, "twelve" to 12, "fifteen" to 15, "twenty" to 20,
        "teen" to 3, "char" to 4, "chaar" to 4, "paanch" to 5, "panch" to 5, "chhe" to 6, "saat" to 7,
        "aath" to 8, "nau" to 9, "das" to 10, "bees" to 20,
    )

    /** Most separate videos one request may make. */
    const val MAX_SHORTS = 20

    /** "make 10 shorts of 10s each", "5 reels", "das short bana do" → (10, 10). */
    fun readSeries(text: String): Pair<Int?, Int?> {
        val count = Regex("\\b(\\d{1,2}|${NUMBERS.keys.joinToString("|")})\\s+(?:different\\s+|separate\\s+|best\\s+)?(?:shorts?|reels?|clips?|videos?|highlights?|tiktoks?)\\b")
            .find(text)?.groupValues?.get(1)?.let { it.toIntOrNull() ?: NUMBERS[it] }
            ?.takeIf { it >= 2 }?.coerceAtMost(MAX_SHORTS)
        if (count == null) return null to null
        val seconds = Regex("\\b(\\d{1,3})\\s*(seconds?|secs?|sec|s|minutes?|mins?|min)\\b").find(text)?.let { m ->
            val n = m.groupValues[1].toInt()
            if (m.groupValues[2].startsWith("m")) n * 60 else n
        }?.coerceIn(3, 180)
        return count to seconds
    }

    fun read(prompt: String): EditCommand {
        val text = " " + prompt.lowercase().replace("'", " ").replace(Regex("[^\\p{L}\\p{N}.]+"), " ").replace(Regex("\\s+"), " ").trim() + " "
        fun has(phrase: String) = " $phrase " in text
        val (shortsCount, shortSeconds) = readSeries(text)

        // Sound: mute or clean up.
        val noise = Regex("\\b(noise|noisy|hiss|hum|wind|disturbance)\\b").containsMatchIn(text) ||
            has("clean the audio") || has("clean audio") || has("clear audio") || has("clean the sound") || has("clear the sound")
        val soundWord = "(audio|sound|sounds|awaaz|aawaz|awaz|voice|voices|volume)"
        val mute = !noise && (
            Regex("\\b(mute|muted|silent|soundless)\\b").containsMatchIn(text) ||
                Regex("\\b(no|without|remove|cut|hatao|hata do|band karo|off)\\s+(the\\s+)?(all\\s+)?(original\\s+|background\\s+|game\\s+|video\\s+s?\\s*|whole\\s+)?$soundWord\\b").containsMatchIn(text) ||
                Regex("\\b$soundWord\\s+(off|hatao|hata do|band|nahi|mat)\\b").containsMatchIn(text)
            )

        // What it's about.
        val targets = mutableListOf<CommandTarget>()
        val unknown = mutableListOf<String>()
        // Two-word names first ("two wheeler", "traffic light").
        val claimed = mutableSetOf<String>()
        for ((word, labels) in OBJECTS.entries.sortedByDescending { it.key.length }) {
            if (has(word) && word.split(' ').none { it in claimed }) {
                claimed += word.split(' ')
                val existing = targets.indexOfFirst { it.kind == TargetKind.Object && it.labels == labels }
                if (existing < 0) targets += CommandTarget(TargetKind.Object, labels, word)
            }
        }
        // Any of the detector's own names works too ("bench", "backpack"), e.g. tapped in the app.
        for (label in com.clipforge.server.engine.vision.YoloxDetector.LABELS.sortedByDescending { it.length }) {
            if (has(label) && label.split(' ').none { it in claimed } && targets.none { label in it.labels }) {
                claimed += label.split(' ')
                targets += CommandTarget(TargetKind.Object, setOf(label), label)
            }
        }
        if (GUNSHOT.any { has(it) }) targets += CommandTarget(TargetKind.Gunshot, setOf("gunshot"), "gunshots")
        UNSEEN.filter { has(it) }.forEach { unknown += it }

        val keepOnly = KEEP_ONLY.any { has(it) }
        val remove = REMOVE.any { has(it) }
        val action = when {
            targets.isEmpty() -> CommandAction.None
            keepOnly -> CommandAction.KeepOnly
            remove -> CommandAction.Remove
            has("i want") || has("keep") || has("show") || has("want") -> CommandAction.KeepOnly
            else -> CommandAction.None
        }
        val before = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:seconds?|secs?|s)\\s+before").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
        val after = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:seconds?|secs?|s)\\s+after").find(text)?.groupValues?.get(1)?.toDoubleOrNull()
        return EditCommand(
            action = action,
            targets = if (action == CommandAction.None) emptyList() else targets,
            muteSource = mute,
            denoise = noise,
            unknownThings = unknown.distinct(),
            before = before?.coerceIn(0.0, 10.0),
            after = after?.coerceIn(0.0, 10.0),
            shortsCount = shortsCount,
            shortSeconds = shortSeconds,
            montage = MONTAGE.any { has(it) },
            montageBestFirst = BEST_FIRST.any { has(it) },
            montageStyle = run {
                val kills = KILL_WORDS.any { has(it) }
                val funny = FUNNY_WORDS.any { has(it) }
                when {
                    MIX_WORDS.any { has(it) } || (kills && funny) -> MontageStyle.Mix
                    kills -> MontageStyle.Kills
                    funny -> MontageStyle.Funny
                    HYPE_WORDS.any { has(it) } -> MontageStyle.Hype
                    else -> null
                }
            },
            montageStory = STORY.any { has(it) },
        )
    }

    /** A kill montage: "kills", "frags", "headshots", "firing moments", "maarne wale". */
    private val KILL_WORDS = listOf(
        "kill", "kills", "killing", "killed", "frag", "frags", "frag movie", "fragmovie", "headshot", "headshots",
        "shot", "shots", "shooting", "firing", "fired", "gunfight", "gunfights", "fights", "eliminations", "ace", "clutch",
        "maarna", "maarne", "maara", "goli",
    )

    /** A funny montage: "funny moments", "fails", "lol moments", "comedy", "mazedaar". */
    private val FUNNY_WORDS = listOf("funny", "fun moments", "laugh", "laughing", "lol", "fails", "fail", "comedy", "meme", "memes", "mazedaar", "mazaak", "hasi")

    /** Both together: "mix", "mixture", "kills and funny". */
    private val MIX_WORDS = listOf("mix", "mixture", "mixed", "both", "dono")

    /** Just the most exciting moments, of any kind. */
    private val HYPE_WORDS = listOf("hype", "exciting", "excitement", "best moments", "highlights")

    /** Plays in the order they happened. */
    private val STORY = listOf("in order", "chronological", "as it happened", "in sequence", "same order", "timeline order")

    /** What a montage is called: "montage", "frag movie", "montage bana do". */
    private val MONTAGE = listOf("montage", "montages", "frag movie", "fragmovie", "frag edit", "kill edit", "kills edit", "kill montage")

    /** "Start with the best": open the montage with its best play. */
    private val BEST_FIRST = listOf("best first", "start with the best", "begin with the best", "best play first", "best at the start", "open with the best", "hook first")
}
