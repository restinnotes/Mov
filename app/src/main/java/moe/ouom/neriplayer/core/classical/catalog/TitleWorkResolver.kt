package moe.ouom.neriplayer.core.classical.catalog

/** A span in a credited field; field 0 is the actual track, 1 is the parent. Never the uploader. */
internal data class CatalogSpan(
    val start: Int, val end: Int, val key: String, val refs: List<AliasRef>, val field: Int,
)

/**
 * Read the two headings like a track list, not a bag of names. Each title/catalogue number belongs
 * to the composer in its clause. Do not infer a composer just because the tiny offline dictionary
 * happens to contain only one work with an opus number, genre, key or ordinal.
 */
internal class TitleWorkResolver(private val dict: Dictionary) {
    private data class Ordinal(val range: IntRange, val name: String, val genre: String, val number: Int)
    private data class Mark(val range: IntRange, val tag: String, val number: String)

    data class Resolution(val works: List<Work>, val composerHint: String?)

    fun resolve(
        texts: List<String>,
        named: List<CatalogSpan>,
        composers: List<CatalogSpan>,
        includeParentWorks: Boolean,
        candidates: MutableSet<String>,
    ): Resolution {
        val out = linkedMapOf<String, Work>()
        // Multiple dictionary entries can establish authorship without identifying one work.
        val composerHints = mutableSetOf<String>()
        fun ids(hit: CatalogSpan) = hit.refs.filter { it.kind == "composer" }.map { it.id }.distinct()
        val global = composers.flatMap(::ids).distinct()
        fun broadScope(field: Int, p: Int): String? {
            if (global.size == 1) return global.single()
            val text = texts[field]
            // A following clause or a list of composers is NOT evidence for this particular piece.
            val start = (text.take(p).indexOfLast { it in "，,;；\n" } + 1)
            val last = composers.filter { it.field == field && it.end <= p && it.start >= start }
                .distinctBy { ids(it) }.lastOrNull()
            if (last != null) {
                val before = composers.lastOrNull { it.field == field && it.end <= last.start && it.start >= start }
                if (before != null && joinedPeople.matches(text.substring(before.end, last.start))) return null
                return ids(last).singleOrNull()
            }
            val prior = composers.lastOrNull { it.field == field && it.end <= p } ?: return null
            // "Brahms: Symphony No.4, Op.98" is one work; a new clause with only an unrelated
            // name before another generic work is not.
            if (text.substring(prior.end,p).any { it in ";；\n" }) return null
            val previous = composers.lastOrNull { it.field == field && it.end <= prior.start }
            if (previous != null && joinedPeople.matches(text.substring(previous.end, prior.start))) return null
            return ids(prior).singleOrNull()
        }
        fun lookup(key: String) = if (dict.possible(key)) dict.alias(key).filter { it.kind == "work" }.distinct() else emptyList()
        fun forNum(cid: String, tag: String, n: String) = lookup(CatalogKeys.normalize(cid + "|" + tag + n))
        fun canonical(hit: AliasRef) = dict.work(hit.id)

        for (field in 0..1) {
            val text = texts[field]
            if (text.isEmpty()) continue
            if (field == 1 && (!includeParentWorks || out.isNotEmpty() ||
                    (numberedPiece.containsMatchIn(texts[0]) && marks(text).size > 1))) continue
            val heads = ordinals(text)
            val marks = marks(text)
            val usedPositions = mutableListOf<IntRange>()
            val contradictions = mutableListOf<IntRange>()
            fun record(w: Work, range: IntRange) { out[w.id] = w; usedPositions += range }

            // Explicit total + at least 3 independent, fully catalogued sets of the same genre.
            // This is not a generic Op.9 → Chopin lookup. Never invent an order or track timings.
            val setTitle = countedSet.find(text)
            if (setTitle != null && marks.size >= 3 && marks.all { it.tag == "op" } &&
                marks.map { it.number }.distinct().size == marks.size) {
                val total = chineseNumber(setTitle.groupValues[1].ifBlank { setTitle.groupValues[2] })
                if (total != null) {
                    val options = marks.map { dict.publishedSets("nocturne", it.tag + it.number) }
                    val declared = options.first().map { it.work.composerId }.distinct().mapNotNull { id ->
                        val sets = options.map { group -> group.singleOrNull { it.work.composerId == id } }
                        if (sets.any { it == null } || global.isNotEmpty() && id !in global) null
                        else sets.filterNotNull().takeIf { items -> items.sumOf { it.count } == total }
                    }.singleOrNull()
                    if (declared != null) { declared.forEach { out[it.work.id] = it.work }; continue }
                }
            }
            for (mark in marks) {
                val (range, tag, number) = mark
                val scoped = broadScope(field, range.first)
                val prefixOwner = owner(tag)
                val sameFieldScoped = composers.any { it.field == field && it.end <= range.first }
                val owner = when {
                    prefixOwner != null && (scoped == null || (!sameFieldScoped && field == 0)) -> prefixOwner
                    else -> scoped ?: prefixOwner
                }
                if (owner != null && prefixOwner != null && prefixOwner != owner) {
                    contradictions += range
                    continue
                }
                val near = heads.filter { sameClause(text, it.range, range) }.singleOrNull()
                fun fromCatalog(cid: String): List<Work> {
                    val refs = forNum(cid, tag, number)
                    val all = refs.mapNotNull(::canonical).filter { it.composerId == cid }
                    if (all.size != refs.size) return emptyList()
                    val suffix = catalogNumber.find(text, range.first)?.takeIf { it.range == range }
                        ?.let { catalogueChild(text, it)?.number }
                    fun subOf(w: Work): String? {
                        val normalized = CatalogKeys.normalize((w.catalogue ?: w.name).replace(subSlash, "no"))
                        return Regex(Regex.escape(tag + number) + "(?:no|nr|number|之)([0-9]+)").find(normalized)?.groupValues?.get(1)
                    }
                    if (suffix != null) {
                        all.singleOrNull { subOf(it) == suffix }?.let { return listOf(it) }
                        // No reconstructed parent need be present to look up an explicitly named child.
                        val detail = forNum(cid, tag, number + "no" + suffix)
                        if (detail.size == 1) canonical(detail.single())?.takeIf { it.composerId == cid }?.let { return listOf(it) }
                        // A catalogued set is a valid grouping for its numbered pieces when the
                        // dictionary carries only the publication, never a different child.
                        if (detail.isEmpty()) {
                            return all.filter { it.catalogue?.let(CatalogKeys::normalize) == tag + number }
                                .takeIf { all.size == 1 }.orEmpty()
                        }
                        return emptyList()
                    }
                    // A sole cached/seeded member is still a member, not the whole opus.
                    if (refs.size <= 1) return all.filter { subOf(it) == null }
                    if (field == 0 && prefixOwner == cid && all.size > 1) composerHints += cid
                    candidates += tag + "." + number
                    return emptyList()
                }
                if (owner != null) {
                    val known = fromCatalog(owner).singleOrNull()
                    if (known != null) {
                        if (near != null && lookup(CatalogKeys.normalize(near.name + "No" + near.number))
                                .mapNotNull(::canonical).filter { it.composerId == owner }.let { it.isNotEmpty() && it.none { w -> w.id == known.id } }) {
                            contradictions += range
                            continue
                        }
                        // Do not resolve an unspecified member of an opus set as one numbered member.
                        val title = if (isGenericSongSet(known.name)) {
                            catalogNumber.find(text, range.first)?.takeIf { it.range == range }
                                ?.let { printedSongChild(text, it) }
                        } else null
                        record(title?.let { (label, child) ->
                            known.copy(
                                id = "title:$owner:${tag}${number}no${child.number}",
                                name = label,
                                catalogue = "${prettyTag(tag)} $number No. ${child.number}",
                            )
                        } ?: known, range)
                        continue
                    }
                    // Unknown catalogue row: retain what the track actually prints, not invented
                    // authority data. A bare opus is a publication-level label, not a claimed member
                    // or a verified take. Ambiguous cached members never become a unique work.
                    val family = forNum(owner, tag, number)
                    val suffix = catalogNumber.find(text, range.first)?.takeIf { it.range == range }
                        ?.let { catalogueChild(text, it)?.number }
                    val fullSetOnly = family.singleOrNull()?.let(::canonical)?.let { it.catalogue != null &&
                        CatalogKeys.normalize(it.catalogue) == tag + number } == true
                    if ((scoped != null || prefixOwner != null) && preferredFamily(owner, tag) && dict.composer(owner) != null &&
                        (family.isEmpty() || suffix != null && fullSetOnly)) {
                        val code = prettyTag(tag) + " " + number + (suffix?.let { " No. " + it } ?: "")
                        val printedChild = catalogNumber.find(text, range.first)?.takeIf { it.range == range }
                            ?.let { printedSongChild(text, it) }
                        val label = near?.let { it.name + " No. " + it.number + ", " + code }
                            ?: printedChild?.first ?: code
                        val claimId = "$tag$number" + (suffix?.let { "no" + it } ?: "")
                        record(Work("title:$owner:$claimId" + (near?.let { ":" + CatalogKeys.normalize(it.name) + it.number } ?: ""),
                            label, owner, near?.genre ?: "catalogue", catalogue = code), range)
                        if (near != null) usedPositions += near.range
                    }
                } else if (global.isEmpty() && near != null && tonalKey(text) != null && prefixOwner == null) {
                    // No composer label. The exact catalogue, independently numbered genre
                    // and key must identify the same indexed work (including German Sonate).
                    val forms = if (near.name == "Sonata") listOf("Sonata", "Piano Sonata", "Violin Sonata", "Cello Sonata")
                        else listOf(near.name)
                    val candidatesByTitle = forms.flatMap { lookup(CatalogKeys.normalize(it + "No" + near.number)) }.distinct()
                    val loaded = candidatesByTitle.mapNotNull(::canonical)
                    if (loaded.size != candidatesByTitle.size) continue
                    val matches = loaded.filter { w ->
                        fromCatalog(w.composerId).singleOrNull()?.id == w.id && tonalKey(w.name) == tonalKey(text)
                    }.distinctBy { it.id }
                    if (matches.size == 1) record(matches.single(), range)
                } else if (global.isEmpty() && near == null && tonalKey(text) != null && prefixOwner == null) {
                    // Unnumbered standard form + tonal key + opus (e.g. "String Quartet in C-Sharp Minor, Op. 131").
                    // Probe both numbered and unnumbered aliases so cross-composer collisions are rejected.
                    val bareForm = bareFormInClause(text, range) ?: continue
                    val targetKey = tonalKey(text) ?: continue
                    val keyWord = tonalKeyAliasPhrase(targetKey)
                    val candidatesByTitle = buildList {
                        for (n in 1..40) addAll(lookup(CatalogKeys.normalize(bareForm + "No" + n)))
                        addAll(lookup(CatalogKeys.normalize(bareForm + "in" + keyWord + tag + number)))
                    }.distinct()
                    val loaded = candidatesByTitle.mapNotNull(::canonical)
                    if (loaded.size != candidatesByTitle.size) continue
                    val matches = loaded.filter { w ->
                        fromCatalog(w.composerId).singleOrNull()?.id == w.id && tonalKey(w.name) == targetKey
                    }.distinctBy { it.id }
                    if (matches.size == 1) record(matches.single(), range)
                }
            }

            // Exact named work, including single titles, but never transfer a work merely because
            // it is on another track in the parent collection.
            // In an aria heading, use the named source, not fragments of the lyrics.
            val excerpt = excerptSource.find(text)
            val sourceKey = excerpt?.let { CatalogKeys.normalize(it.groupValues[1]) }
            if (excerpt != null && sourceKey != null && global.isEmpty() && out.isEmpty()) {
                val key = stageTitles[sourceKey] ?: sourceKey
                val stage = lookup(key).mapNotNull(::canonical).filter {
                    it.genre.equals("stage", true) || it.genre.equals("opera", true)
                }
                if (stage.size == 1) record(stage.single(), excerpt.range)
                else stage.forEach { composerHints += it.composerId }
            }
            for (h in named.filter { it.field == field }) {
                if (excerpt != null && (h.start < excerpt.range.first || h.key != sourceKey)) continue
                if (contradictions.any { sameClause(text, it, h.start until h.end) }) continue
                val scope = broadScope(field, h.start) ?: out.values.map { it.composerId }.distinct().singleOrNull()
                    ?.takeIf { global.isEmpty() }
                if (scope == null) {
                    if (global.isEmpty() && h.key !in genericGenres && h.key !in ambiguousSoloWorkAliases &&
                        h.refs.none { it.kind == "composer" || it.kind == "performer" } &&
                        !genericNumberedAlias.matches(h.key) && !isGenericForm(h.key)) {
                        val unique = h.refs.filter { it.kind == "work" }.mapNotNull(::canonical).distinctBy { it.id }
                        if (excerpt != null && unique.singleOrNull()?.genre.equals("vocal", ignoreCase = true)) continue
                        if (unique.size == 1 && !unique.single().id.startsWith("title:")) {
                            record(unique.single(), h.start until h.end)
                        }
                        if (field == 0 && unique.size > 1 && unique.size == h.refs.size && h.key.length >= 10) {
                            composerHints += unique.map { it.composerId }
                        }
                    }
                    continue
                }
                val alias = if (h.key in genericGenres)
                    lookup(CatalogKeys.normalize(scope + "|title|" + h.key))
                else h.refs.filter { it.kind == "work" }
                val fits = alias.mapNotNull(::canonical).filter { it.composerId == scope }.distinctBy { it.id }
                if (fits.size == 1) record(fits.single(), h.start until h.end)
            }

            for (head in heads) {
                if (contradictions.any { sameClause(text, it, head.range) }) continue
                if (usedPositions.any { it.first <= head.range.last && it.last >= head.range.first }) continue
                val scoped = broadScope(field, head.range.first) ?: continue
                if (dict.composer(scoped) == null) continue
                val ref = lookup(CatalogKeys.normalize(head.name + " No. " + head.number))
                val confirmed = ref.mapNotNull(::canonical).filter { it.composerId == scoped }.distinctBy { it.id }
                if (confirmed.size == 1) {
                    record(confirmed.single(), head.range); continue
                }
                if (head.name == "Sonata") {
                    val instrumentFits = listOf("Piano Sonata", "Violin Sonata", "Cello Sonata").flatMap { inst ->
                        lookup(CatalogKeys.normalize(inst + " No. " + head.number))
                            .mapNotNull(::canonical)
                            .filter { it.composerId == scoped }
                    }.distinctBy { it.id }
                    if (instrumentFits.size == 1) {
                        record(instrumentFits.single(), head.range); continue
                    }
                }
                if (ref.any { canonical(it) == null } || confirmed.isNotEmpty() ||
                    marks.any { sameClause(text, it.range, head.range) }) continue
                // Distinct only within the explicitly attributed composer. "Symphony No.3" alone
                // cannot reach this path. No catalogue number, date, performer or take is invented.
                if (global.size == 1 || composers.any { it.field == field && it.end <= head.range.first }) {
                    val key = "title:$scoped:" + head.genre + ":" + CatalogKeys.normalize(head.name) + ":" + head.number
                    record(Work(key, head.name + " No. " + head.number, scoped, head.genre), head.range)
                }
            }
        }
        return Resolution(out.values.toList(), composerHints.singleOrNull())
    }

    companion object {
        private val genericGenres = setOf("钢琴协奏曲", "钢琴奏鸣曲", "交响曲", "奏鸣曲", "协奏曲",
            "symphony", "concerto", "sonata", "pianoconcerto", "pianosonata")
        private val stageTitles = mapOf(
            "lohengrin" to "lohengrinwwv75", "tannhauser" to "tannhauserwwv70", "oberon" to "oberonj306",
        )
        private val excerptSource = Regex("""[(（]\s*from\s+([^()（）\n]+)[)）]""", RegexOption.IGNORE_CASE)
        private val ambiguousSoloWorkAliases = setOf(
            "requiem", "安魂曲", "chaconne", "恰空", "恰空舞曲", "热情", "悲怆", "小星星",
            "ballade", "叙事曲", "nocturne", "夜曲", "intermezzo", "间奏曲", "scherzo", "诙谐曲",
            "impromptu", "即兴曲", "overture", "序曲", "fantasia", "幻想曲", "prelude", "前奏曲",
            "partita", "帕蒂塔", "suite", "组曲", "mass", "弥撒", "cantata", "康塔塔",
            "movement", "lied", "standchen", "arioso", "hoffnung", "fantaisie", "fantasy", "dances", "hungarian", "chanson", "concert", "legend", "carnaval", "狂欢节", "彩叶", "siegfried", "齐格弗里德", "parsifal", "帕西法尔",
            "adieu", "paris", "chantant", "skizze", "menuetto", "minuetto", "menuett", "trio", "finale", "rondo", "rondeau", "arietta", "cavatina", "cadenza",
            "allegretto", "andantino", "larghetto", "moderato", "prestissimo", "grave", "maestoso", "cantabile",
            "pastorale", "romanza", "serenata", "marcia", "march", "marche", "interlude", "postlude", "prologue", "epilogue", "entracte",
        )
        private val genericNumberedAlias = Regex(
            "^(?:symphony|concerto|pianoconcerto|violinconcerto|celloconcerto|keyboardconcerto|harpsichordconcerto|sonata|pianosonata|violinsonata|cellosonata|stringquartet|partita|suite|cellosuite|englishsuite|frenchsuite|brandenburgconcerto|nocturne|ballade|第[0-9一二三四五六七八九十百]+).*"
        )
        // Generic standalone musical forms/movements (with or without key, number, Italian ordinal,
        // or instrument) must never invent a composer when no composer is in scope.
        internal fun isGenericForm(key: String) = genericFormAlias.matches(key)
        private val genericFormAlias = Regex(
            "^(?:\\d{1,2})?(?:fuga|fugue|capricci[oi]?|toccata|toccate|canzona|canzonas|corrente|correntes|courante|sarabande|allemande|gigue|minuet|minuetto|menuet|menuett|menuetto|gavotte|bourree|aria|arie|arietta|cavatina|balletto|ricercar[e]?|passacaglia|ciaccona|gagliarda|galliard|pavan|pavane|siciliana|sicilienne|rigaudon|musette|passepied|forlane|loure|badinerie|tambourin|preludio|praeludium|prelude|postlude|interlude|prologue|epilogue|entracte|introduction|introduzione|cadenza|coda|finale|trio|scherzo|scherzi|scherzando|rondo|rondeau|adagio|allegro|allegretto|andante|andantino|largo|larghetto|lento|presto|prestissimo|vivace|moderato|grave|maestoso|cantabile|rhapsody|rhapsodie|romanze|romanza|romance|etude|etudes|waltz|waltzes|valse|valsette|mazurka|polonaise|tarantella|barcarola|barcarolle|elegie|elegia|elegy|berceuse|humoresque|humoreske|arabesque|novelette|burlesque|bagatelle|variation|variations|fantasia|fantasias|fantasien|fantasie|klavierstucke|intermezzo|intermezzi|intermezzos|sonatina|sonatine|triosonata|sinfonia|serenade|serenata|pastorale|canzonetta|marcia|march|marche|divertimento|cassation|notturno|messa|choral|chorale|cantique|motet|madrigali?|pezzo|piece|pieces)(?:(?:in[a-g](?:flat|sharp)?(?:major|minor)?)|(?:nos?\\d+(?:\\d+)?)|(?:book\\d+)|(?:prima|seconda|terza|quarta|quinta|sesta|settima|ottava|nona|decima|undecima|primo|secondo|terzo|quarto)|(?:for.+|per.+))?$"
        )
        private val joinedPeople = Regex("(?i)\\s*(?:[/、&]|and|和|与|與)\\s*")
        internal val catalogNumber = Regex(
            "(?<![a-z])(op(?:us)?|kv?|bwv|hob(?:[.\\s]*[ivxlcdm]+(?=\\s*(?:\\.|:|：)))?|woo|wab|hwv|rv|d|作品)\\s*(?:\\.|:|：)?\\s*(\\d{1,4}[a-z]?)(?![a-z0-9])",
            RegexOption.IGNORE_CASE,
        )
        private val subSlash = Regex("(?<=\\d)\\s*/\\s*(?=\\d)")
        internal data class CatalogueChild(val number: String, val length: Int)
        private val explicitChild = Regex("""(?i)^\s*[,，]?\s*(?:(?:no|nr|number)\.?\s*|/\s*)(\d{1,3})(?![\d./])""")
        private val commaChild = Regex("""^\s*[,，]\s*(\d{1,3})(?![\d./]|\s*[,，、&])""")
        private val dashChild = Regex("""^\s*[-–]\s*(\d{1,3})(?![\d./]|\s*[-–,，/])""")
        // A named child, e.g. "Neue Liebe, neues Leben Op. 75-2": there is a lexical
        // title, not an opus range. Do not rewrite "Brahms Nocturnes Op. 9-12".
        private val namedChildLead = Regex("""[\p{L}\p{M}]+(?:[\s,'’\-]+[\p{L}\p{M}]+){2,12}""")
        private val genericChildTitle = Regex(
            """(?i)\b(?:works?|sonatas?|sonate|concerto\w*|intermezz\w*|nocturne\w*|waltz\w*|quartets?|trios?|symphon\w*|suites?|variations?|ballades?)\b"""
        )
        private fun explicitNameBefore(text: String, m: MatchResult): String? =
            text.substring(0, m.range.first).trim().trimEnd(',', '，', '·').trim()
                .takeIf { namedChildLead.matches(it) && !genericChildTitle.containsMatchIn(it) }

        internal fun catalogueChild(text: String, mark: MatchResult): CatalogueChild? {
            val tail = text.substring(mark.range.last + 1)
            explicitChild.find(tail)?.let { return CatalogueChild(it.groupValues[1], it.value.length) }
            if (canonicalTag(mark.groupValues[1]) != "op") return null
            // An explicit numbered sonata just before 'op. 10, 3' makes the comma a
            // piece number. Without that form, comma-separated catalogue lists stay lists.
            val comma = commaChild.find(tail)
            if (comma != null && ordinals(text.substring(0, mark.range.first)).lastOrNull()?.let {
                    it.genre == "sonata" && mark.range.first - it.range.last < 35
                } == true) return CatalogueChild(comma.groupValues[1], comma.value.length)
            val dash = dashChild.find(tail) ?: return null
            val opus = mark.groupValues[2].toIntOrNull() ?: return null
            return dash.takeIf { it.groupValues[1].toInt() < opus && explicitNameBefore(text, mark) != null }
                ?.let { CatalogueChild(it.groupValues[1], it.value.length) }
        }

        private fun printedSongChild(text: String, mark: MatchResult): Pair<String, CatalogueChild>? {
            val name = explicitNameBefore(text, mark) ?: return null
            val child = catalogueChild(text, mark) ?: return null
            return name to child
        }

        internal fun isGenericSongSet(title: String): Boolean =
            Regex("""(?i)^\s*(?:(?:\d+)\s+)?(?:songs?|lieder|歌曲)(?:[\s,(]+(?:op\b|opus\b|for\b).*)?\s*$""").matches(title)
        private val numberedPiece = Regex("""(?i)^\s*(?:no|nr)\.?\s*\d+\b""")
        private val opusRange = Regex("^\\s*[-–—~]\\s*(\\d{1,4})(?![a-zA-Z0-9])")
        private val continued = Regex("^(?:(?:\\s*[,&、;或和]\\s*|\\s+)\\d{1,4}(?![a-zA-Z0-9]))+")
        private val slashSet = Regex("^(?:\\s*/\\s*\\d{1,3}){2,}(?!\\d)")
        private val digits = Regex("\\d+")
        private val pitch = Regex("(?i)\\b([A-G])(?:\\s*[- ]?\\s*(flat|sharp|[#♭♯b]))?\\s+(major|minor)\\b")
        private val germanPitch = Regex("""(?i)\b([a-h])([ie]s|is|s)?\s*-\s*(dur|moll)\b""")
        private fun tonalKey(text: String): String? {
            val m = pitch.find(text)
            if (m == null) {
                val german = germanPitch.find(text) ?: return null
                val n = german.groupValues[1].uppercase()
                val accidental = german.groupValues[2].lowercase()
                return (if (n == "H") "B" else n) +
                    (if (n == "B" || accidental in setOf("es", "s")) "b" else if (accidental == "is") "#" else "") +
                    (if (german.groupValues[3].equals("dur", true)) "major" else "minor")
            }
            val acc = when (m.groupValues[2].lowercase()) {
                "flat", "♭", "b" -> "b"
                "sharp", "♯", "#" -> "#"
                else -> ""
            }
            return m.groupValues[1].uppercase() + acc + m.groupValues[3].lowercase()
        }
        internal fun canonicalTag(raw: String) = when (val s = CatalogKeys.normalize(raw)) {
            "op", "作品", "opus" -> "op"
            "k", "kv" -> "k"
            else -> s
        }
        private fun prettyTag(tag: String) = when {
            tag == "op" -> "Op."
            tag.startsWith("hob") -> "Hob." + tag.removePrefix("hob").uppercase().let { if (it.isEmpty()) "" else " $it:" }
            else -> tag.uppercase()
        }
        // Only unambiguous inventoried catalogues; a bare K number covers Mozart AND Scarlatti.
        internal fun owner(tag: String) = when {
            tag == "bwv" -> "local:bach"
            tag.startsWith("hob") -> "local:haydn"
            tag == "wab" -> "local:bruckner"
            tag == "rv" -> "local:vivaldi"
            tag == "hwv" -> "local:handel"
            else -> null
        }
        private fun preferredFamily(cid: String, tag: String) =
            owner(tag) == cid || cid == "local:schubert" && tag == "d" || cid == "wd:Q254" && tag == "k" ||
                tag == "op" && cid !in setOf("wd:Q254", "local:bach", "local:haydn", "local:scarlatti", "local:mahler")
        private val bareStandardForm = Regex(
            "(?i)\\b(string\\s+quartet|piano\\s+sonata|violin\\s+sonata|cello\\s+sonata|piano\\s+concerto|violin\\s+concerto|cello\\s+concerto|symphony)\\b|弦乐四重奏|钢琴奏鸣曲|小提琴奏鸣曲|大提琴奏鸣曲|钢琴协奏曲|小提琴协奏曲|大提琴协奏曲|交响曲"
        )
        private fun bareFormInClause(text: String, markRange: IntRange): String? {
            val hits = bareStandardForm.findAll(text)
                .filter { sameClause(text, it.range, markRange) }
                .mapNotNull { m -> forms[m.value.replace(spaces, " ").lowercase()]?.first }
                .distinct()
                .toList()
            return hits.singleOrNull()
        }
        private fun tonalKeyAliasPhrase(key: String): String {
            val letter = key.first().lowercaseChar()
            val rest = key.drop(1)
            val acc = when {
                rest.startsWith("#") -> "sharp"
                rest.startsWith("b") -> "flat"
                else -> ""
            }
            val mode = rest.trimStart('#', 'b')
            return "$letter$acc$mode"
        }
        private fun marks(t: String): List<Mark> = buildList {
            for (m in catalogNumber.findAll(t)) {
                val tag = canonicalTag(m.groupValues[1])
                val startNumStr = m.groupValues[2].lowercase()
                add(Mark(m.range, tag, startNumStr))
                val tail = t.substring(m.range.last + 1)
                if (catalogueChild(t, m) != null) continue
                val rangeMatch = if (tag == "op") opusRange.find(tail) else null
                val startInt = startNumStr.toIntOrNull()
                val endInt = rangeMatch?.groupValues?.get(1)?.toIntOrNull()
                if (rangeMatch != null && startInt != null && endInt != null &&
                    endInt > startInt && endInt - startInt <= 6 && endInt !in 1500..2100) {
                    val st = m.range.last + 1 + rangeMatch.range.first
                    val en = m.range.last + 1 + rangeMatch.range.last
                    for (num in (startInt + 1)..endInt) {
                        add(Mark(st..en, tag, num.toString()))
                    }
                    continue
                }
                val cont = slashSet.find(tail) ?: continued.find(tail) ?: continue
                for (n in digits.findAll(cont.value)) {
                    if (n.value.toInt() in 1500..2100) break
                    val st = m.range.last + 1 + n.range.first
                    add(Mark(st until st + n.value.length, tag, n.value))
                }
            }
        }
        private val forms = linkedMapOf(
            "piano sonatas" to ("Piano Sonata" to "sonata"), "piano sonata" to ("Piano Sonata" to "sonata"), "钢琴奏鸣曲" to ("Piano Sonata" to "sonata"),
            "violin sonatas" to ("Violin Sonata" to "sonata"), "violin sonata" to ("Violin Sonata" to "sonata"), "小提琴奏鸣曲" to ("Violin Sonata" to "sonata"),
            "sonatas" to ("Sonata" to "sonata"), "sonata" to ("Sonata" to "sonata"),
            "sonate" to ("Sonata" to "sonata"), "klaviersonate" to ("Piano Sonata" to "sonata"),
            "string quartets" to ("String Quartet" to "chamber"), "string quartet" to ("String Quartet" to "chamber"), "弦乐四重奏" to ("String Quartet" to "chamber"),
            "keyboard concertos" to ("Keyboard Concerto" to "concerto"), "keyboard concerto" to ("Keyboard Concerto" to "concerto"),
            "piano concertos" to ("Piano Concerto" to "concerto"), "piano concerto" to ("Piano Concerto" to "concerto"),
            "钢琴协奏曲" to ("Piano Concerto" to "concerto"), "violin concertos" to ("Violin Concerto" to "concerto"), "violin concerto" to ("Violin Concerto" to "concerto"),
            "小提琴协奏曲" to ("Violin Concerto" to "concerto"), "cello concertos" to ("Cello Concerto" to "concerto"), "cello concerto" to ("Cello Concerto" to "concerto"),
            "大提琴协奏曲" to ("Cello Concerto" to "concerto"), "symphony" to ("Symphony" to "symphony"), "sym" to ("Symphony" to "symphony"),
            "交响曲" to ("Symphony" to "symphony"), "ballades" to ("Ballade" to "piano"), "ballade" to ("Ballade" to "piano"), "叙事曲" to ("Ballade" to "piano"),
            "nocturnes" to ("Nocturne" to "piano"), "nocturne" to ("Nocturne" to "piano"), "夜曲" to ("Nocturne" to "piano"),
        )
        private val spaces = Regex("\\s+")
        private val en = Regex(
            "(?i)\\b(" + forms.keys.filter { it.first() < '\u0080' }
                .joinToString("|") { it.replace(" ", "\\s+") } +
                ")(?:\\.?\\s*(?:No|Nr|N°|n\\.)\\.?\\s*(\\d{1,3})|\\s+(\\d{1,2}))(?![\\d]|\\.\\d|\\s*(?:st|nd|rd|th)\\b)"
        )
        private val cnForm = forms.keys.filter { it.first() >= '\u0080' }.joinToString("|")
        private const val n = "([0-9一二两三四五六七八九十百零〇]{1,5})"
        private val countedSet = Regex("(?i)(?:夜曲\\s*$n\\s*首|(?:^|\\b)$n\\s*nocturnes\\b)")
        private val cnBefore = Regex("第\\s*$n\\s*(?:号|首|部)?\\s*($cnForm)")
        private val cnAfter = Regex("($cnForm)\\s*第\\s*$n\\s*(?:号|首|部)?")
        private fun chineseNumber(s: String): Int? {
            s.toIntOrNull()?.let { return it.takeIf { n -> n in 1..999 } }
            var acc = 0
            var pending = 0
            for (ch in s) when (ch) {
                '百', '十' -> { acc += (if (pending == 0) 1 else pending) * if (ch == '百') 100 else 10; pending = 0 }
                '两' -> pending = 2
                '零', '〇' -> pending = 0
                in "一二三四五六七八九" -> pending = "一二三四五六七八九".indexOf(ch) + 1
                else -> return null
            }
            return (acc + pending).takeIf { it in 1..999 }
        }
        private fun ordinals(t: String): List<Ordinal> {
            // Only substitutions of one UTF-16 code unit; spans still address the ORIGINAL field.
            val folded = t.map { CatalogFold.convert(it.code).toChar() }.joinToString("")
            return buildList {
                fun addOne(m: MatchResult, k: String, number: Int?) {
                    val hit = forms[k.replace(spaces, " ").lowercase()] ?: return
                    if (number != null && number in 1..999) add(Ordinal(m.range, hit.first, hit.second, number))
                }
                en.findAll(t).forEach {
                    val rawNum = it.groupValues[2].ifEmpty { it.groupValues[3] }
                    addOne(it, it.groupValues[1], rawNum.toIntOrNull())
                }
                cnBefore.findAll(folded).forEach { addOne(it, it.groupValues[2], chineseNumber(it.groupValues[1])) }
                cnAfter.findAll(folded).forEach { addOne(it, it.groupValues[1], chineseNumber(it.groupValues[2])) }
            }
        }
        private fun sameClause(s: String, a: IntRange, b: IntRange): Boolean {
            val from = minOf(a.last, b.last) + 1
            val to = maxOf(a.first, b.first)
            return to <= from || to - from <= 96 && s.substring(from, to).none { it in ";；\n" }
        }
    }
}
