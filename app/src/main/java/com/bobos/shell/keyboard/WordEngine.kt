package com.bobos.shell.keyboard

import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min

/**
 * Word completion, next-word prediction and typo correction for Bob Keyboard.
 *
 * Pure Kotlin with no Android imports, so it runs in unit tests. Two sources:
 *
 * - a built-in dictionary per language, one word per line, most frequent first
 *   (the line number is the frequency rank);
 * - what the user actually types: word counts and "previous word -> word"
 *   counts, kept in a small text file and written on a background thread.
 *
 * All public methods are safe to call from any thread.
 */
class WordEngine(private val userFile: File? = null, private val saveDelayMs: Long = 4000) {

    private class Dict(val words: List<String>) {
        val rank = HashMap<String, Int>(words.size * 2).also { m -> words.forEachIndexed { i, w -> m.putIfAbsent(w, i) } }
    }

    /** A learned word: how it is shown and how often it was typed. */
    private class Learned(var display: String, var count: Int)

    private class Candidate(val key: String, val score: Float, val cost: Float)

    private val dicts = HashMap<Language, Dict>()

    /** Real but less common words: never corrected, never offered. */
    private val valid = HashSet<String>()
    private val userWords = HashMap<String, Learned>()
    private val bigrams = HashMap<String, HashMap<String, Int>>()
    private var bigramTotal = 0

    private val saver by lazy {
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "bob-words").apply { isDaemon = true } }
    }
    private var pendingSave: ScheduledFuture<*>? = null

    /** Guards the file itself. Taken before the engine lock, never after it. */
    private val fileLock = Any()

    /** Goes up on [forget], so a save or load that started earlier cannot bring old words back. */
    private var epoch = 0

    // ------------------------------------------------------------- loading

    /** Reads a dictionary: one word per line, most frequent first. Closes the stream. */
    fun load(language: Language, stream: InputStream) {
        val words = stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.map { key(it.trim()) }.filter { it.isNotEmpty() }.toList()
        }
        synchronized(this) { dicts[language] = Dict(words) }
    }

    /**
     * Reads extra words that are real but not common enough to rank (short words,
     * names, places, technical terms). They are left alone by [correction] and are
     * never offered. Closes the stream.
     */
    fun loadValid(stream: InputStream) {
        val words = stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.map { key(it.trim()) }.filter { it.isNotEmpty() }.toList()
        }
        synchronized(this) { valid.addAll(words) }
    }

    /** Reads the learned words written by an earlier run. Missing or damaged files are ignored. */
    fun loadUser() {
        val file = userFile ?: return
        val started = synchronized(this) { epoch }
        synchronized(fileLock) { applyUserLines(file, started) }
    }

    private fun applyUserLines(file: File, started: Int) {
        val lines = runCatching { if (file.exists()) file.readLines(Charsets.UTF_8) else emptyList() }.getOrDefault(emptyList())
        synchronized(this) {
            if (epoch != started) return
            for (line in lines) {
                val p = line.split('\t')
                when {
                    p.size == 3 && p[0] == "w" -> {
                        val n = p[2].toIntOrNull() ?: continue
                        if (n > 0 && learnable(p[1])) userWords[key(p[1])] = Learned(p[1], n)
                    }
                    p.size == 4 && p[0] == "b" -> {
                        val n = p[3].toIntOrNull() ?: continue
                        if (n > 0 && p[1].isNotEmpty() && p[2].isNotEmpty()) {
                            if (bigrams.getOrPut(p[1]) { HashMap() }.put(p[2], n) == null) bigramTotal++
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ learning

    /**
     * Counts a word the user committed, and the pair (previous word, word).
     * Words with digits or symbols are never learned. [sentenceStart] says the
     * capital letter came from the start of a sentence, not from the user.
     */
    @Synchronized
    fun learn(word: String, previous: String? = null, sentenceStart: Boolean = false) {
        if (!learnable(word)) return
        val k = key(word)
        bump(k, word, sentenceStart, 1)
        val prev = previous?.let { key(it) }
        if (prev != null && previous != null && learnable(previous) && scriptOf(prev) == scriptOf(k)) {
            val next = bigrams.getOrPut(prev) { HashMap() }
            val old = next[k]
            next[k] = (old ?: 0) + 1
            if (old == null) bigramTotal++
        }
        prune()
        scheduleSave()
    }

    /** The user insisted on this word (undid a correction or picked it as typed): treat it as known from now on. */
    @Synchronized
    fun keep(word: String) {
        if (!learnable(word)) return
        bump(key(word), word, false, KNOWN_COUNT)
        prune()
        scheduleSave()
    }

    /** Takes back one [learn], for a correction the user undid. */
    @Synchronized
    fun unlearn(word: String, previous: String? = null) {
        val k = key(word)
        userWords[k]?.let { if (--it.count <= 0) userWords.remove(k) }
        val prev = previous?.let { key(it) } ?: return scheduleSave()
        bigrams[prev]?.let { next ->
            val n = next[k] ?: return@let
            if (n <= 1) {
                next.remove(k)
                bigramTotal--
                if (next.isEmpty()) bigrams.remove(prev)
            } else next[k] = n - 1
        }
        scheduleSave()
    }

    /** Forgets everything learned and removes the file. */
    fun forget() {
        synchronized(this) {
            userWords.clear()
            bigrams.clear()
            bigramTotal = 0
            epoch++
            pendingSave?.cancel(false)
            pendingSave = null
        }
        val file = userFile ?: return
        synchronized(fileLock) {
            runCatching { file.delete() }
            runCatching { File(file.parentFile, file.name + ".tmp").delete() }
        }
    }

    private fun bump(k: String, word: String, sentenceStart: Boolean, by: Int) {
        val shown = canonical(k, word, sentenceStart)
        val e = userWords[k]
        if (e == null) userWords[k] = Learned(shown, by)
        else {
            e.count = min(e.count + by, MAX_COUNT)
            // A deliberate capital (a name) wins over an earlier lowercase form.
            if (shown != k) e.display = shown
        }
    }

    /** How a learned word is stored: lowercase unless the capitals look deliberate. */
    private fun canonical(k: String, word: String, sentenceStart: Boolean): String {
        val w = word.replace('’', '\'')
        if (w == k || isInDictionary(k) || scriptOf(k) == Language.ARABIC) return k
        val firstOnly = w.length > 1 && w[0].isUpperCase() && w.substring(1) == w.substring(1).lowercase(Locale.ROOT)
        return if (sentenceStart && (firstOnly || w.length == 1)) k else w
    }

    private fun prune() {
        if (userWords.size > MAX_WORDS) {
            val drop = userWords.entries.sortedBy { it.value.count }.take(userWords.size - MAX_WORDS * 9 / 10).map { it.key }
            drop.forEach { userWords.remove(it) }
        }
        if (bigramTotal > MAX_BIGRAMS) {
            val all = ArrayList<Triple<String, String, Int>>(bigramTotal)
            bigrams.forEach { (p, next) -> next.forEach { (w, n) -> all += Triple(p, w, n) } }
            all.sortBy { it.third }
            all.take(bigramTotal - MAX_BIGRAMS * 9 / 10).forEach { (p, w, _) ->
                bigrams[p]?.let { next ->
                    next.remove(w)
                    if (next.isEmpty()) bigrams.remove(p)
                }
                bigramTotal--
            }
        }
    }

    // --------------------------------------------------------- persistence

    private fun scheduleSave() {
        if (userFile == null) return
        pendingSave?.cancel(false)
        pendingSave = saver.schedule({ save() }, saveDelayMs, TimeUnit.MILLISECONDS)
    }

    /** Writes pending changes now. Blocks briefly; call when the keyboard is going away. */
    fun flush() {
        val pending = synchronized(this) {
            val p = pendingSave
            pendingSave = null
            p != null && p.cancel(false)
        }
        if (pending) save()
    }

    private fun save() {
        val file = userFile ?: return
        var started = 0
        val text = synchronized(this) {
            started = epoch
            val sb = StringBuilder()
            userWords.forEach { (_, e) -> sb.append("w\t").append(e.display).append('\t').append(e.count).append('\n') }
            bigrams.forEach { (p, next) -> next.forEach { (w, n) -> sb.append("b\t").append(p).append('\t').append(w).append('\t').append(n).append('\n') } }
            sb.toString()
        }
        synchronized(fileLock) {
            if (synchronized(this) { epoch } != started) return
            writeFile(file, text)
        }
    }

    private fun writeFile(file: File, text: String) {
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    // -------------------------------------------------------------- lookup

    /** True for dictionary words, extra valid words, and words the user has typed three times or kept. */
    @Synchronized
    fun isKnown(word: String): Boolean = known(key(word))

    private fun isInDictionary(k: String) = dicts.values.any { it.rank.containsKey(k) }

    private fun known(k: String) =
        k.isNotEmpty() && (isInDictionary(k) || k in valid || (userWords[k]?.count ?: 0) >= KNOWN_COUNT)

    /**
     * Up to [limit] words, best first. With a [prefix]: completions, ranked by how
     * often the user types them, how often they follow [previous], and dictionary
     * rank; if there is room, near misses for a misspelled prefix. With an empty
     * prefix: words that usually follow [previous]. The capitals of [prefix] carry
     * over (Hel gives Hello, HEL gives HELLO).
     */
    @Synchronized
    fun suggest(prefix: String, previous: String?, language: Language, limit: Int = 3): List<String> {
        if (limit <= 0) return emptyList()
        val prev = previous?.let { key(it) }?.takeIf { it.isNotEmpty() }
        if (prefix.isEmpty()) return predict(prev, language, limit)
        val p = key(prefix)
        if (p.isEmpty()) return emptyList()
        val dict = dicts[language]
        val size = dict?.words?.size ?: 0
        val follows = prev?.let { bigrams[it] }
        val builtin = prev?.let { builtinBigrams(language)[it] }
        val scored = HashMap<String, Float>()

        fun score(k: String, rank: Int?): Float {
            val typedCount = userWords[k]?.count ?: 0
            var s = typedCount.toFloat()
            s += (follows?.get(k) ?: 0) * BIGRAM_WEIGHT
            if (builtin != null && k in builtin) s += BUILTIN_BIGRAM_WEIGHT
            if (rank != null) s += DICT_WEIGHT * (1f - rankPenalty(rank, size))
            return s
        }
        dict?.words?.forEachIndexed { i, w ->
            if (w.length > p.length && w.startsWith(p) && w !in scored && w !in neverSuggest) scored[w] = score(w, i)
        }
        for ((k, e) in userWords) {
            if (e.count < KNOWN_COUNT || k in scored || k.length <= p.length || !k.startsWith(p)) continue
            if (scriptOf(k) != language || k in neverSuggest) continue
            scored[k] = score(k, null)
        }
        val out = ArrayList<String>(limit)
        scored.entries.sortedWith(compareByDescending<Map.Entry<String, Float>> { it.value }.thenBy { it.key })
            .take(limit).forEach { out += shown(it.key, prefix) }
        if (out.size < limit && learnable(prefix) && !known(p) && !plausible(p, language)) {
            for (c in candidates(p, prev, language)) {
                if (out.size >= limit) break
                val s = shown(c.key, prefix)
                if (s !in out && c.key !in neverSuggest) out += s
            }
        }
        return out
    }

    private fun predict(prev: String?, language: Language, limit: Int): List<String> {
        if (prev == null) return emptyList()
        val out = ArrayList<String>(limit)
        bigrams[prev]?.entries
            ?.filter { scriptOf(it.key) == language && it.key !in neverSuggest }
            ?.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            ?.forEach { if (out.size < limit) out += display(it.key) }
        builtinBigrams(language)[prev]?.forEach { w -> if (out.size < limit && display(w) !in out) out += display(w) }
        return out
    }

    /**
     * The word [typed] was most likely meant to be, or null. Only answers when
     * [typed] is not a known word, is at least three letters long (two for a
     * missing apostrophe, as in im), and one known word at one edit (a neighbouring
     * key, two swapped letters, one missing or one extra letter) clearly beats
     * the others.
     */
    @Synchronized
    fun correction(typed: String, previous: String?, language: Language): String? {
        val t = key(typed)
        if (t.isEmpty() || !learnable(typed)) return null
        if (known(t)) {
            // A known word typed in lowercase that is always written with a capital: i, i'm, monday.
            val d = display(t)
            return if (language == Language.ENGLISH && typed == t && d != t) d else null
        }
        if (t.length < 2) return null
        val regular = plausible(t, language)
        if (language == Language.ARABIC && (regular || t.length < 3)) return null
        val prev = previous?.let { key(it) }?.takeIf { it.isNotEmpty() }
        var list = candidates(t, prev, language)
        // A regular form of a known word (tables, thats) is only touched for a missing
        // apostrophe or a missing double letter. Two letters: a missing apostrophe only.
        if (t.length == 2) list = list.filter { it.cost <= MISSING_APOSTROPHE }
        else if (regular) list = list.filter { it.cost <= MISSING_DOUBLE }
        val best = list.firstOrNull() ?: return null
        val margin = list.getOrNull(1)?.let { it.score - best.score } ?: Float.MAX_VALUE
        val sure = when (language) {
            // Short words have many near neighbours, so they need a stronger case.
            Language.ENGLISH -> margin >= MARGIN && when {
                t.length <= 3 -> best.cost <= SWAP_OR_NEIGHBOUR && best.score <= MAX_SCORE_SHORT
                t.length == 4 -> best.score <= MAX_SCORE_SHORT
                t.length >= 7 -> best.score <= MAX_SCORE_LONG
                else -> best.score <= MAX_SCORE
            }
            // The Arabic list is small and Arabic words take many forms, so only fix near-certain slips.
            Language.ARABIC -> best.score <= MAX_SCORE && margin >= MARGIN_ARABIC &&
                (best.cost <= EQUIVALENT + FIRST_LETTER || (t.length >= 4 && best.cost <= SWAP_OR_NEIGHBOUR))
        }
        return if (sure) shown(best.key, typed) else null
    }

    /** Known words one edit away from [t], best first. */
    private fun candidates(t: String, prev: String?, language: Language): List<Candidate> {
        val dict = dicts[language]
        val size = dict?.words?.size ?: 0
        val follows = prev?.let { bigrams[it] }
        val builtin = prev?.let { builtinBigrams(language)[it] }
        val keys = keyPositions(language)
        val out = ArrayList<Candidate>()

        fun consider(w: String, rank: Int?) {
            if (abs(w.length - t.length) > 1) return
            val cost = editCost(t, w, keys)
            if (cost < 0f) return
            var s = cost + RANK_WEIGHT * (if (rank != null) rankPenalty(rank, size) else 0.5f)
            s -= min(userWords[w]?.count ?: 0, 10) * 0.02f
            if ((follows?.get(w) ?: 0) > 0) s -= 0.25f else if (builtin != null && w in builtin) s -= 0.15f
            out += Candidate(w, s, cost)
        }
        dict?.words?.forEachIndexed { i, w -> if (dict.rank[w] == i) consider(w, i) }
        for ((k, e) in userWords) {
            if (e.count >= KNOWN_COUNT && scriptOf(k) == language && dict?.rank?.containsKey(k) != true) consider(k, null)
        }
        out.sortWith(compareBy<Candidate> { it.score }.thenBy { it.key })
        return out
    }

    /**
     * Cost of turning the typed [t] into the word [w] with one edit, or -1 when
     * they are further apart. Slips that fingers really make are cheaper.
     */
    private fun editCost(t: String, w: String, keys: Map<Char, FloatArray>): Float {
        val n = t.length
        val m = w.length
        if (n == m) {
            var first = -1
            var count = 0
            for (i in 0 until n) if (t[i] != w[i]) {
                if (first < 0) first = i
                if (++count > 2) return -1f
            }
            return when (count) {
                1 -> {
                    val a = t[first]
                    val b = w[first]
                    val base = when {
                        equivalent(a, b) -> EQUIVALENT
                        neighbours(a, b, keys) -> SWAP_OR_NEIGHBOUR
                        else -> 1.0f
                    }
                    base + if (first == 0) FIRST_LETTER else 0f
                }
                2 -> {
                    val swapped = first + 1 < n && t[first] == w[first + 1] && t[first + 1] == w[first]
                    if (!swapped) -1f else if (first == 0) 0.7f else 0.6f
                }
                else -> -1f
            }
        }
        val shorter = if (n < m) t else w
        val longer = if (n < m) w else t
        var i = 0
        while (i < shorter.length && shorter[i] == longer[i]) i++
        // longer[i] is the odd letter; everything after it must line up.
        for (j in i until shorter.length) if (shorter[j] != longer[j + 1]) return -1f
        val odd = longer[i]
        val doubled = (i > 0 && longer[i - 1] == odd) || (i + 1 < longer.length && longer[i + 1] == odd)
        val base = if (n < m) {
            // A letter is missing from what was typed.
            when {
                odd == '\'' -> MISSING_APOSTROPHE
                doubled -> MISSING_DOUBLE
                else -> 0.8f
            }
        } else {
            // What was typed has one letter too many.
            val fat = (i > 0 && neighbours(longer[i - 1], odd, keys)) || (i + 1 < longer.length && neighbours(longer[i + 1], odd, keys))
            when {
                doubled -> 0.5f
                fat -> 0.72f
                else -> 0.8f
            }
        }
        // A wrong first letter is rare; a missing or extra one is rarer still.
        return base + if (i == 0) 2 * FIRST_LETTER else 0f
    }

    private fun rankPenalty(rank: Int, size: Int): Float =
        (ln(rank + 2.0) / ln(size + 2.0)).toFloat().coerceIn(0f, 1f)

    /** True when [k] looks like a regular form of a known word, so it should be left alone. */
    private fun plausible(k: String, language: Language): Boolean = when (language) {
        Language.ENGLISH -> plausibleEnglish(k)
        Language.ARABIC -> plausibleArabic(k)
    }

    private fun plausibleEnglish(k: String): Boolean {
        fun stem(suffix: String, vararg put: String): Boolean {
            if (!k.endsWith(suffix) || k.length - suffix.length < 2) return false
            val s = k.substring(0, k.length - suffix.length)
            if (put.any { known(s + it) }) return true
            // stopped -> stop, bigger -> big
            return s.length >= 3 && s[s.length - 1] == s[s.length - 2] && known(s.substring(0, s.length - 1))
        }
        return stem("'s", "") || stem("s'", "", "s") || stem("s", "") || stem("es", "", "e") || stem("ies", "y") ||
            stem("ed", "", "e") || stem("ied", "y") || stem("ing", "", "e") || stem("ly", "", "le") || stem("ily", "y") ||
            stem("er", "", "e") || stem("ers", "", "e") || stem("est", "", "e") || stem("ier", "y") || stem("iest", "y") ||
            stem("ness", "") || stem("ment", "") || stem("ments", "") || stem("ful", "") || stem("less", "") ||
            stem("able", "", "e") || stem("ion", "", "e") || stem("ions", "", "e") ||
            arrayOf("un", "re", "non", "over", "under").any { k.startsWith(it) && k.length - it.length >= 4 && isInDictionary(k.substring(it.length)) }
    }

    private fun plausibleArabic(k: String): Boolean {
        for (p in arabicPrefixes) {
            if (!k.startsWith(p)) continue
            for (s in arabicSuffixes) {
                if (p.isEmpty() && s.isEmpty()) continue
                if (k.length - p.length - s.length < 2 || !k.endsWith(s)) continue
                if (known(k.substring(p.length, k.length - s.length))) return true
            }
        }
        return false
    }

    // -------------------------------------------------------------- display

    /** The word as it should be written with no hint from the user. */
    private fun display(k: String): String = properCase[k] ?: userWords[k]?.display ?: k

    /** [display], with the capitals of what the user typed carried over. */
    private fun shown(k: String, typed: String): String {
        val d = display(k)
        val letters = typed.filter { it.isLetter() }
        if (letters.isEmpty() || letters.none { it.isUpperCase() }) return d
        return when {
            letters.length >= 2 && letters.all { it.isUpperCase() } -> d.uppercase(Locale.ROOT)
            typed[0].isUpperCase() -> d.replaceFirstChar { it.titlecase(Locale.ROOT) }
            else -> d
        }
    }

    companion object {
        const val MAX_WORDS = 5000
        const val MAX_BIGRAMS = 10000

        /** Typed this often (or kept once), a new word counts as known. */
        private const val KNOWN_COUNT = 3
        private const val MAX_COUNT = 100000

        /** Completion ranking: a word that followed the previous word counts as this many uses. */
        private const val BIGRAM_WEIGHT = 3f
        private const val BUILTIN_BIGRAM_WEIGHT = 4f
        /** The most frequent dictionary word starts as if it had been typed this many times. */
        private const val DICT_WEIGHT = 6f

        private const val RANK_WEIGHT = 0.6f
        private const val MAX_SCORE = 1.55f
        private const val MAX_SCORE_SHORT = 1.25f
        private const val MAX_SCORE_LONG = 1.7f
        private const val MISSING_APOSTROPHE = 0.25f
        private const val MISSING_DOUBLE = 0.45f
        private const val MARGIN = 0.15f
        private const val MARGIN_ARABIC = 0.25f
        private const val SWAP_OR_NEIGHBOUR = 0.7f
        private const val EQUIVALENT = 0.3f
        private const val FIRST_LETTER = 0.25f

        private val arabicMarks = '\u064B'..'\u0652'

        /** Lookup form of a word: lowercase, straight apostrophe, no Arabic vowel marks. */
        fun key(word: String): String {
            val sb = StringBuilder(word.length)
            for (c in word) {
                when {
                    c == '’' -> sb.append('\'')
                    c in arabicMarks || c == '\u0640' -> Unit
                    else -> sb.append(c)
                }
            }
            return sb.toString().lowercase(Locale.ROOT)
        }

        /** Letters and apostrophes only, a sensible length, at least one letter. Never digits. */
        fun learnable(word: String): Boolean {
            if (word.length !in 1..32) return false
            var letters = 0
            for (c in word) {
                when {
                    c.isLetter() -> letters++
                    c == '\'' || c == '’' || c in arabicMarks -> Unit
                    else -> return false
                }
            }
            return letters > 0
        }

        fun scriptOf(word: String): Language =
            if (word.any { it in '\u0600'..'\u06FF' }) Language.ARABIC else Language.ENGLISH

        /** Arabic letters people swap all the time: hamza forms, final ha and ta marbuta, final ya. */
        private val equivalents = listOf("اأإآ", "هة", "يىئ", "وؤ")

        private fun equivalent(a: Char, b: Char) = equivalents.any { a in it && b in it }

        private val positions = HashMap<Language, Map<Char, FloatArray>>()

        /** Where each letter sits on the keyboard, in key widths, taken from the layout rows. */
        private fun keyPositions(language: Language): Map<Char, FloatArray> = synchronized(positions) {
            positions.getOrPut(language) {
                val map = HashMap<Char, FloatArray>()
                listOf("qwertyuiop[]" to 0f, "asdfghjkl;'" to 0.3f, "zxcvbnm,./" to 0.8f).forEachIndexed { row, (keys, offset) ->
                    keys.forEachIndexed { i, base ->
                        val out = language.output(base, false) ?: return@forEachIndexed
                        if (out.length == 1 && out[0].isLetter()) map[out[0]] = floatArrayOf(i + offset, row.toFloat())
                    }
                }
                map
            }
        }

        private fun neighbours(a: Char, b: Char, keys: Map<Char, FloatArray>): Boolean {
            val p = keys[a] ?: return false
            val q = keys[b] ?: return false
            val dx = p[0] - q[0]
            val dy = p[1] - q[1]
            return dx * dx + dy * dy < 1.3f * 1.3f
        }

        /** Known but never offered. */
        private val neverSuggest = setOf("shit", "fucking", "damn", "sexy", "suck")

        /** English words that are always written with capitals. */
        private val properCase: Map<String, String> = (
            listOf(
                "I", "I'm", "I'll", "I've", "I'd",
                "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday",
                "January", "February", "April", "June", "July", "August", "September", "October", "November", "December",
                "English", "Arabic", "Arab", "Egypt", "Egyptian", "Cairo", "America", "American", "Europe", "European",
                "Africa", "Asia", "China", "India", "France", "Germany", "London", "Paris", "Dubai", "Saudi",
                "Islam", "Muslim", "Christian", "Ramadan", "Eid", "Allah", "Google", "Facebook", "Twitter", "YouTube",
                "Instagram", "WhatsApp", "iPhone", "Android", "Mr", "Mrs", "Ms", "Dr", "TV", "PDF",
            )
            ).associateBy { it.lowercase(Locale.ROOT) }

        private val arabicPrefixes = listOf(
            "", "وال", "بال", "فال", "كال", "لل", "ال", "و", "ف", "ب", "ل", "ك", "س",
            "بي", "بت", "بن", "با", "هي", "هت", "هن", "ها", "ما", "ي", "ت", "ن", "أ", "ا", "ه",
        )
        private val arabicSuffixes = listOf(
            "", "ها", "هم", "هن", "كم", "نا", "ني", "ات", "ين", "ون", "وا", "ان", "ية", "ش", "ه", "ك", "ي", "ة", "ت", "ا",
        )

        /** A few very common word pairs, so prediction is useful before anything is learned. */
        private val builtinEnglish: Map<String, List<String>> = parsePairs(
            "i:am,have,think|i'm:not,going,so|i'll:be,have,get|i've:been,got,never|you:are,can,have|we:are,can,have|they:are,have,were|" +
                "he:is,was,has|she:is,was,has|it:is,was,will|it's:a,not,the|that's:a,the,what|this:is,one,time|that:is,was,the|" +
                "the:same,first,best|a:lot,few,good|an:hour,idea,email|to:be,the,get|of:the,my,course|in:the,a,my|on:the,my,a|" +
                "at:the,home,least|for:the,a,me|with:the,you,me|and:the,then,i|is:a,the,not|are:you,not,we|was:a,the,not|" +
                "have:a,to,been|has:been,a,to|will:be,do,have|would:be,like,you|can:you,i,be|could:you,be,have|should:be,i,we|" +
                "don't:know,think,want|can't:wait,believe,do|do:you,not,it|did:you,not,it|what:is,do,are|how:are,is,much|" +
                "thank:you,god|thanks:for,a,so|see:you,the,if|let:me,us,you|let's:go,see,do|good:morning,night,luck|" +
                "happy:birthday,to,new|looking:forward,for,at|want:to,a,you|need:to,a,you|going:to,on,out|have:a,to,been|" +
                "be:there,a,able|not:sure,a,the|so:much,i,that|very:much,good,well|as:well,a,soon|no:problem,one,idea|" +
                "my:name,phone,friend|your:email,phone,time|if:you,i,it|when:you,i,the|but:i,it,the|please:let,call,send|" +
                "hope:you,to,it|by:the,my,now|from:the,my,now|about:the,it,this|there:is,are,was|here:is,are,and",
        )
        private val builtinArabic: Map<String, List<String>> = parsePairs(
            "إن:شاء|ان:شاء|شاء:الله|الحمد:لله|صباح:الخير,النور|مساء:الخير,النور|السلام:عليكم|وعليكم:السلام|" +
                "مع:السلامة,بعض|كل:سنة,حاجة,يوم|من:فضلك,غير,زمان|لو:سمحت|عامل:ايه|ما:شاء|شكرا:جزيلا,ليك|" +
                "يا:رب,باشا,جماعة|في:البيت,الشغل,انتظار|على:طول,فكرة,الله|ألف:مبروك,شكر|تصبح:على|بسم:الله|" +
                "ربنا:يخليك,معاك,يسهل|أنا:مش,في,كمان|انا:مش,في,كمان|مش:عارف,كده,ممكن",
        )

        private fun parsePairs(text: String): Map<String, List<String>> =
            text.split('|').associate { e -> e.substringBefore(':') to e.substringAfter(':').split(',') }

        private fun builtinBigrams(language: Language) = when (language) {
            Language.ENGLISH -> builtinEnglish
            Language.ARABIC -> builtinArabic
        }
    }
}
