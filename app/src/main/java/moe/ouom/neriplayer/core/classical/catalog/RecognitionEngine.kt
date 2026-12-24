package moe.ouom.neriplayer.core.classical.catalog

/**
 * Evidence, not popularity, determines the identity. The text passed to this component contains no
 * UP name. We mask whole spans before assigning roles; artist/composer are not mutually exclusive
 * IDs.
 */
internal class RecognitionEngine(private val records: Dictionary) {
    private data class UnitSpan(val start: Int, val end: Int, val key: String)

    private data class Field(val text: String, val index: Int)

    private fun matches(field: Field): List<CatalogSpan> {
        val raw = field.text
        val workExclusions = ClassicalTitleText.workExclusions(raw)
        val units =
            pieces
                .findAll(raw)
                .map {
                    UnitSpan(it.range.first, it.range.last + 1, CatalogKeys.normalize(it.value))
                }
                .filter { it.key.isNotEmpty() }
                .take(320)
                .toList()
        val hits = ArrayList<CatalogSpan>()
        for (i in units.indices) {
            val joined = StringBuilder()
            for (j in i until minOf(i + 48, units.size)) {
                if (j > i && !nameGap.matches(raw.substring(units[j - 1].end, units[j].start)))
                    break
                joined.append(units[j].key)
                if (joined.length > 128) break
                if (joined.length < 2) continue
                val key = joined.toString()
                if (records.possible(key)) {
                    val start = units[i].start
                    val end = units[j].end
                    val candidates = records.alias(key).filterNot { ref ->
                        ref.kind == "work" && workExclusions.any { start <= it.last && end > it.first }
                    }
                    if (candidates.isNotEmpty())
                        hits += CatalogSpan(units[i].start, units[j].end, key, candidates, field.index)
                }
            }
        }
        val accepted = mutableListOf<CatalogSpan>()
        val masked = BooleanArray(raw.length)
        for (hit in
            hits.sortedWith(compareByDescending<CatalogSpan> { it.end - it.start }.thenBy { it.start })) {
            if ((hit.start until hit.end).any { masked[it] }) continue
            for (p in hit.start until hit.end) masked[p] = true
            accepted += hit
        }
        return accepted.sortedBy { it.start }
    }

    fun recognize(source: PlayableSource): RecordingRecognition {
        val printedPart = source.partTitle.take(512)
        val scopedPart = listOf(source.partCatalogue, printedPart).filter(String::isNotBlank).joinToString(" ")
        val part = listOf(scopedPart, biliPartDescriptionHeading(source.description, source.partIndex))
            .filter { it.isNotBlank() }.distinct().joinToString("\n")
        val parent = source.parentTitle.take(2048).takeUnless { it == printedPart }.orEmpty()
        val headings =
            listOfNotNull(printedPart.ifBlank { null }, parent.ifBlank { null }).joinToString("\n")
        val desc = biliDescriptionCredits(source.description, source.partIndex)
        if (ClassicalTitleText.isLecture(headings, part))
            return RecordingRecognition(ContentKind.LECTURE, source)
        if (nonClassical.containsMatchIn(headings))
            return RecordingRecognition(ContentKind.NON_CLASSICAL, source)
        val fields =
            listOf(part, parent, desc, source.artistCredit.take(384)).mapIndexed { i, s ->
                Field(s, i)
            }
        val byField = fields.map(::matches)
        val partHasUniqueWork = byField[0].any { hit ->
            hit.key !in genericGenres && !TitleWorkResolver.isGenericForm(hit.key) &&
                hit.refs
                    .filter { it.kind == "work" }
                    .mapNotNull { records.work(it.id)?.composerId }
                    .distinct()
                    .size == 1
        }
        val partHasComposer = byField[0].any { hit -> hit.refs.any { it.kind == "composer" } }
        val partHasWork = !part.trim().matches(movement) && ClassicalTitleText.movementOrdinal(part) == null && (
            (catalogNumber.containsMatchIn(part) && (partHasComposer || partHasUniqueWork)) ||
                (workCue.containsMatchIn(part) && (partHasComposer || partHasUniqueWork)) ||
                byField[0].any { hit ->
                    hit.key !in genericGenres && !TitleWorkResolver.isGenericForm(hit.key) &&
                        hit.refs.any { it.kind == "work" } &&
                        (partHasComposer ||
                            hit.refs.filter { it.kind == "work" }
                                .mapNotNull { records.work(it.id)?.composerId }
                                .distinct().size == 1) &&
                        part.substring(hit.start, hit.end).trim().let {
                            it.count(Char::isLetter) >= 10 || it.count { ch -> ch in '\u4e00'..'\u9fff' } >= 4
                        }
                }
            )
        val sharedParent = !partHasWork || collection.containsMatchIn(parent) ||
            (!partHasComposer && catalogNumber.containsMatchIn(part))
        val parentPeople = byField[1].filter { m -> m.refs.any { it.kind == "performer" } }

        // Bilingual/transliterated credits for the SAME performer/ensemble aren't two anthology
        // guests, nor is a conductor + orchestra pair, nor a single homonymous surname awaiting
        // year disambiguation (e.g. "鲁宾斯坦" / "Rubinstein"). Disjoint same-role soloists ARE.
        val ensembleRoles = setOf("orchestra", "ensemble", "institution")
        val distinctParentCastGroups = parentPeople
            .map { m -> m.refs.filter { it.kind == "performer" }.map { it.id }.toSet() }
            .filter { it.isNotEmpty() }
            .fold(mutableListOf<Set<String>>()) { acc, ids ->
                if (acc.none { existing -> existing.any { it in ids } }) acc += ids
                acc
            }
        val parentSoloistGroups = distinctParentCastGroups.filter { ids ->
            ids.mapNotNull(records::performer).any { p -> p.roles.none { it in ensembleRoles } }
        }
        val hasCompetingParentSoloists = parentSoloistGroups
            .flatMap { ids ->
                ids.mapNotNull(records::performer)
                    .filter { p -> p.roles.none { it in ensembleRoles } }
                    .flatMap { it.roles }
                    .distinct()
                    .map { role -> role to ids }
            }
            .groupBy({ it.first }, { it.second })
            .any { (_, groups) -> groups.size > 1 }
        val anthology = part.isNotBlank() && (
            hasCompetingParentSoloists ||
                (collection.containsMatchIn(parent) && distinctParentCastGroups.size > 1 && parentSoloistGroups.size > 1)
            )
        val partHasSoloist = byField[0].any { m ->
            val before = part.substring(0, m.start)
            val prev = byField[0].lastOrNull { it.end <= m.start }
            val isPartArranger =
                (prev != null && prev.refs.any { it.kind == "composer" } &&
                    betweenArranger.matches(part.substring(prev.end, m.start)) &&
                    (m.key in wellKnownArrangers || arrangement.containsMatchIn(part))) ||
                    arrangerPrefix.containsMatchIn(before.takeLast(28)) ||
                    arrangerSuffix.containsMatchIn(part.substring(m.end).take(12))
            !isPartArranger &&
                m.refs.any { r ->
                    r.kind == "performer" &&
                        records.performer(r.id)?.roles?.none { it in ensembleRoles } == true
                } && m.refs.none { r -> r.kind == "composer" }
        }
        val parentHasManyComposers = byField[1].flatMap { m ->
            m.refs.filter { it.kind == "composer" && m.refs.none { a -> a.kind == "performer" } }.map { it.id }
        }.distinct().size > 1
        val canInheritPartComposer = !parentHasManyComposers || part.isBlank()

        val all =
            byField[0] +
                byField[1].filter { hit ->
                    val isParentPerformer = hit in parentPeople
                    val inheritPerformerOnly = !sharedParent && isParentPerformer && !anthology &&
                        (!partHasSoloist || hit.refs.any { r ->
                            r.kind == "performer" && records.performer(r.id)?.roles?.any { it in ensembleRoles } == true
                        })
                    (sharedParent && !(anthology && isParentPerformer) &&
                        (canInheritPartComposer || hit.refs.none { ref -> ref.kind == "composer" })) ||
                        inheritPerformerOnly
                } +
                byField[2] +
                byField[3]
        val evidenceText = fields.joinToString("\n") { it.text }
        val titleEvidence = if (sharedParent || part.isBlank()) headings else part
        val basicCue =
            performanceCue.containsMatchIn(evidenceText) ||
                catalogNumber.containsMatchIn(evidenceText)
        val candidates = linkedSetOf<String>()
        val arrange = linkedSetOf<String>()
        val arrangeHits = mutableSetOf<CatalogSpan>()
        for (hit in all) {
            val field = fields[hit.field].text
            val before = field.substring(0, hit.start)
            val prev = all.lastOrNull { it.field == hit.field && it.end <= hit.start }
            val paired =
                prev != null &&
                    prev.refs.any { it.kind == "composer" } &&
                    betweenArranger.matches(field.substring(prev.end, hit.start)) &&
                    (hit.key in wellKnownArrangers || arrangement.containsMatchIn(field))
            if (
                paired ||
                    arrangerPrefix.containsMatchIn(before.takeLast(28)) ||
                    arrangerSuffix.containsMatchIn(field.substring(hit.end).take(12))
            ) {
                arrangeHits += hit
                arrange +=
                    hit.refs
                        .filter { it.kind == "performer" || it.kind == "composer" }
                        .map { it.id }
            }
        }

        // On a playable track, an exact full, unambiguous performer name (the WHOLE heading)
        // can identify its subject. A surname, channel, mention in prose, or biography cannot.
        val exactCast = all.filter { m ->
            val t = fields[m.field].text.trim()
            m.field < 2 && CatalogKeys.normalize(t) == m.key && m.refs.any { it.kind == "performer" } &&
                m.refs.filter { it.kind == "performer" }.map { it.id }.distinct().size == 1 &&
                ((t.any { it.isWhitespace() } && t.count { it.isLetter() } >= 8) ||
                    (t.any { it == '·' || it == '•' } && t.count { it.isLetter() } >= 4))
        }
        val hasNamedWork = all.any { m -> m.field < 2 && m.key !in genericGenres && m.refs.any { it.kind == "work" } }
        val pureComposers = all.filter {
            it.field < 2 &&
                it !in arrangeHits &&
                it.refs.any { r -> r.kind == "composer" } &&
                it.refs.none { r -> r.kind == "performer" }
        }
        val hasComposerAndPerformer =
            pureComposers.isNotEmpty() &&
                all.any {
                    it.field < 2 &&
                        it !in arrangeHits &&
                        it !in pureComposers &&
                        it.refs.any { r -> r.kind == "performer" }
                }
        val eligible =
            basicCue || exactCast.isNotEmpty() || hasNamedWork || hasComposerAndPerformer ||
                (arrangeHits.isNotEmpty() &&
                    all.any { hit ->
                        hit !in arrangeHits &&
                            hit.refs.any { it.kind == "performer" } &&
                            hit.refs.none { it.kind == "composer" }
                    })
        fun validComposer(m: CatalogSpan): Boolean {
            if (m in arrangeHits || m.field == 3) return false
            if (m.field == 1 && !sharedParent) return false
            if (
                m.field == 1 &&
                    byField[0].any { h ->
                        h.refs.any { it.kind == "composer" } &&
                            h.refs.none { it.kind == "performer" }
                    }
            )
                return false
            if (m.key == "祈马罗萨" && !hasWorkMarker(fields[m.field].text)) {
                candidates += fields[m.field].text.substring(m.start, m.end)
                return false
            }
            val beforeText = fields[m.field].text.substring(0, m.start)
            if (themeReferencePrefix.containsMatchIn(beforeText)) return false
            val afterText = fields[m.field].text.substring(m.end)
            if (possessiveBiographicalAfter.containsMatchIn(afterText)) return false
            return true
        }
        val composerHits =
            all.filter(::validComposer).filter { m -> m.refs.any { it.kind == "composer" } }
        val onlyComposer = composerHits.filter { m -> m.refs.none { it.kind == "performer" } }
        // A dual-role name is a composer only with nearby work evidence, never by default in a
        // recital title.
        val explicitDual =
            composerHits.filter { m -> m.refs.any { it.kind == "performer" } }.filter { m ->
                val text = fields[m.field].text
                val rawTail = text.substring(m.end)
                val sepMatch = composerSeparator.find(rawTail)
                val tail = rawTail.trimStart(' ', ':', '：', '·', '｜', '|', '-', '–', '—')
                val catalog = catalogNumber.find(tail)?.takeIf { it.range.first == 0 }
                val sameFieldWork = byField[m.field].any { h -> h.start >= m.end && text.substring(m.end, h.start).none { it in "，,;；\n" } && h.refs.any { a ->
                    a.kind == "work" && records.work(a.id)?.composerId in m.refs.filter { it.kind == "composer" }.map { it.id }
                } }
                val leadingSeparatedWork =
                    onlyComposer.isEmpty() &&
                        sepMatch != null &&
                        text.substring(0, m.start).trim().isEmpty() &&
                        !performanceRole.containsMatchIn(tail.take(20)) &&
                        (hasWorkMarker(tail) || sameFieldWork)
                tail.startsWith("作曲") ||
                    leadingSeparatedWork ||
                    (onlyComposer.isEmpty() && !performanceRole.containsMatchIn(tail.take(20)) && sameFieldWork) ||
                    explicitComposer.containsMatchIn(text.substring(0, m.start).takeLast(24)) ||
                    (catalog != null &&
                        m.refs
                            .filter { it.kind == "composer" }
                            .any { ref ->
                                val key =
                                    CatalogKeys.normalize(
                                        ref.id +
                                            "|" +
                                            catalog.groupValues[1].replace("作品", "Op") +
                                            catalog.groupValues[2]
                                    )
                                records.possible(key) &&
                                    records.alias(key).any { it.kind == "work" }
                            })
            }
        fun chosen(hit: CatalogSpan): List<String> =
            hit.refs.filter { it.kind == "composer" }.map { it.id }
        val selected = (onlyComposer + explicitDual).distinct().filter { h ->
            val unique = chosen(h).distinct().size == 1
            if (!unique) candidates += fields[h.field].text.substring(h.start,h.end)
            unique
        }
        val selectedSet = selected.toSet()
        val resolved = TitleWorkResolver(records).resolve(fields.map { it.text }, all, selected,
            sharedParent && !partHasWork, candidates)
        val works = resolved.associateByTo(linkedMapOf()) { it.id }
        val compIds = (selected.flatMap(::chosen) + resolved.map { it.composerId }).distinct()
        val confirmedComposers = compIds.mapNotNull(records::composer)
        val composer = confirmedComposers.singleOrNull()
        val performers = linkedMapOf<String, Performer>()
        val preliminaryYears = years(evidenceText, null)
        val recYear =
            preliminaryYears
                .filter { it.kind == YearKind.RECORDING }
                .map { it.year }
                .distinct()
                .singleOrNull()
        for (m in all.filterNot { it in arrangeHits || it in selectedSet }) {
            val spoken = fields[m.field].text.substring(m.start, m.end)
            if (m.key in genericOrchestraAliases) {
                candidates += spoken
                continue
            }
            val fieldText = fields[m.field].text
            if (isSingleLatinWordInUnmatchedPersonName(fieldText, m.start, m.end, spoken, byField[m.field])) {
                candidates += spoken
                continue
            }
            val possibles =
                m.refs
                    .filter { it.kind == "performer" && it.id !in compIds && it.id !in arrange }
                    .mapNotNull { records.performer(it.id) }
                    .filterNot { "institution" in it.roles }
            if (possibles.any { it.creditOnly }) {
                candidates += spoken
                continue
            }
            if (possibles.isEmpty()) continue
            val castCue = eligible || m.field == 3 || collection.containsMatchIn(titleEvidence)
            if (!castCue) {
                candidates += spoken
                continue
            }
            if (
                m.key == "奥特" &&
                    !(concerto.containsMatchIn(evidenceText) &&
                        (all.any { other ->
                            other.key in setOf("萨洛宁", "salonen", "esapekkasalonen")
                        } ||
                            Regex("钢琴家|pianist", RegexOption.IGNORE_CASE)
                                .containsMatchIn(evidenceText)))
            ) {
                candidates += spoken
                continue
            }
            val solo = works.values.singleOrNull()?.soloRole
            val field = fields[m.field].text
            val parenthesized = field.take(m.start).trimEnd().lastOrNull() in listOf('(', '（') &&
                field.drop(m.end).trimStart().firstOrNull() in listOf(')', '）')
            val surviving =
                when {
                    possibles.size == 1 -> possibles
                    solo != null && parenthesized && !ensembleCue.containsMatchIn(evidenceText) ->
                        possibles.filter { solo in it.roles || solo == "pianist" && "harpsichordist" in it.roles }
                    recYear != null ->
                        possibles.filter {
                            (it.birth == null || it.birth <= recYear) &&
                                (it.death == null || (it.death >= 1898 && it.death >= recYear))
                        }
                    else -> emptyList()
                }
            if (surviving.size == 1) performers[surviving.single().id] = surviving.single()
            else candidates += spoken
        }
        val evidenceYears =
            years(evidenceText, performers.values.mapNotNull { it.death }.maxOrNull())
        val kind =
            if ((confirmedComposers.isNotEmpty() || works.isNotEmpty() || performers.isNotEmpty()) && eligible)
                ContentKind.PERFORMANCE
            else ContentKind.UNKNOWN
        if (kind != ContentKind.PERFORMANCE)
            return RecordingRecognition(
                kind,
                source,
                candidates = candidates.toList(),
                years = evidenceYears,
            )
        val recorded =
            evidenceYears
                .filter { it.kind == YearKind.RECORDING }
                .map { it.year }
                .distinct()
                .singleOrNull()
        val cluster =
            works.values.singleOrNull()?.takeIf { confirmedComposers.size == 1 && !it.id.startsWith("title:") }?.let {
                identifyPerformance(source, it, performers.keys, recorded, evidenceText)
            }
        val unknownOrch =
            (orchestral.containsMatchIn(titleEvidence) ||
                works.values.any { it.genre in setOf("concerto", "symphony") }) &&
                performers.values.none { "orchestra" in it.roles || "ensemble" in it.roles } &&
                !orchestraCredit.containsMatchIn(evidenceText)
        val arrangers =
            arrange.mapNotNull {
                records.performer(it)
                    ?: records.composer(it)?.let { c -> Performer(c.id, c.name, setOf("arranger")) }
            }
        val labeledWorks =
            works.values.map { w ->
                if (w.period == null) w.copy(period = records.composer(w.composerId)?.period) else w
            }
        return RecordingRecognition(
            kind,
            source,
            composer,
            labeledWorks,
            performers.values.toList(),
            cluster,
            unknownOrch,
            candidates.toList(),
            arrangers,
            evidenceYears,
            programComposers = confirmedComposers.takeIf { it.size > 1 }.orEmpty(),
        )
    }

    private fun identifyPerformance(
        source: PlayableSource,
        work: Work,
        cast: Set<String>,
        year: Int?,
        text: String,
    ): PerformanceCluster? {
        val refs = records.recordings(work.id)
        val verified =
            refs.filter { ref ->
                if (ref.workId != work.id || (ref.year != null && year != null && ref.year != year))
                    return@filter false
                if (
                    source.id in ref.sourceIds ||
                        source.groupId in ref.sourceIds ||
                        (ref.id.startsWith("mb:") &&
                            text.contains(
                                "musicbrainz.org/recording/" + ref.id.removePrefix("mb:"),
                                ignoreCase = true,
                            ))
                )
                    return@filter true
                // A discography catalogue number identifies a take only within its own catalogue
                // and work.
                if (cast.isEmpty() || !ref.performerIds.containsAll(cast)) return@filter false
                val catalogue =
                    ref.referenceCodes.any { code ->
                        Regex(
                                "(?<![A-Za-z0-9])" + Regex.escape(code) + "(?![A-Za-z0-9])",
                                RegexOption.IGNORE_CASE,
                            )
                            .containsMatchIn(text)
                    }
                val date = ref.begin
                val datedCast =
                    date != null &&
                        date == ref.end &&
                        date.length == 10 &&
                        date in text &&
                        year == ref.year &&
                        cast.intersect(ref.performerIds).size >= 2
                catalogue || datedCast
            }
        if (verified.size == 1) return PerformanceCluster("ref:" + verified.single().id)
        // Source IDs/take matrices and explicit recording references can cross providers; a concert
        // title/year cannot.
        val labels =
            creditId.findAll(text).map { it.groupValues[1].lowercase() }.distinct().toList()
        if (cast.isEmpty() || labels.size != 1) return null
        val tag = labels.single()
        return PerformanceCluster(
            "take:" +
                CatalogKeys.sha256(
                    (work.id +
                            "|" +
                            cast.sorted().joinToString("|") +
                            "|" +
                            tag +
                            "|" +
                            (year ?: ""))
                        .toByteArray()
                )
        )
    }

    private fun isSingleLatinWordInUnmatchedPersonName(
        text: String,
        start: Int,
        end: Int,
        spoken: String,
        fieldSpans: List<CatalogSpan>,
    ): Boolean {
        if (!singleLatinWord.matches(spoken)) return false
        val after = text.substring(end)
        val nextWord = adjacentFollowingWord.find(after)
        if (nextWord != null) {
            val word = nextWord.groupValues[1]
            val wordStart = end + nextWord.range.first + nextWord.value.indexOf(word)
            val wordEnd = wordStart + word.length
            val alreadyMatched = fieldSpans.any { it.start < wordEnd && it.end > wordStart }
            if (!alreadyMatched && word.lowercase() !in nonNameAdjacentWords) return true
        }
        val before = text.substring(0, start)
        val prevWord = adjacentPrecedingWord.find(before)
        if (prevWord != null) {
            val word = prevWord.groupValues[1]
            val wordStart = prevWord.range.first
            val wordEnd = wordStart + word.length
            val alreadyMatched = fieldSpans.any { it.start < wordEnd && it.end > wordStart }
            if (!alreadyMatched && word.lowercase() !in nonNameAdjacentWords) return true
        }
        return false
    }

    companion object {
        private val genericOrchestraAliases = setOf("爱乐乐团", "爱乐管弦乐团", "交响乐团", "管弦乐团")
        private val singleLatinWord = Regex("""^[\p{Lu}][\p{L}\p{M}'’\-]{2,}$""")
        private val adjacentFollowingWord = Regex("""^[ \t]+([\p{Lu}][\p{L}\p{M}'’\-]{2,})(?!\s*\.)""")
        private val adjacentPrecedingWord = Regex("""(?<![\p{L}\d.])([\p{Lu}][\p{L}\p{M}'’\-]{2,})[ \t]+$""")
        private val nonNameAdjacentWords = setOf(
            "plays", "play", "playing", "conducts", "conducted", "conducting", "conductor",
            "live", "in", "at", "on", "with", "and", "the", "from", "for", "by", "of",
            "piano", "pianist", "violin", "violinist", "cello", "cellist", "viola", "organ",
            "harpsichord", "soprano", "alto", "contralto", "tenor", "baritone", "bass",
            "orchestra", "orchester", "orchestre", "philharmonic", "philharmoniker", "symphony",
            "symphonie", "quartet", "quartett", "trio", "quintet", "ensemble", "choir", "chorus",
            "sonata", "sonatas", "sonate", "concerto", "concertos", "concert", "preludes", "prelude",
            "mass", "requiem", "variations", "ballade", "ballades", "nocturne", "nocturnes",
            "fantasia", "fantasias", "fantasy", "intermezzo", "rhapsody", "capriccio", "scherzo",
            "suite", "suites", "partita", "partitas", "etude", "etudes", "études", "waltz",
            "impromptu", "impromptus", "lieder", "songs", "works", "complete", "recordings",
            "recording", "recital", "archive", "archival", "edition", "vol", "cd", "disc", "part",
            "remastered", "reissue", "mono", "stereo", "broadcast", "studio", "sessions",
            "festival", "hall", "radio", "records", "historic", "historical", "early", "late",
            "book", "op", "opus", "bwv", "kv", "woo", "wab", "hob", "no", "nr",
        )
        private val explicitComposer = Regex("(?i)(?:作曲(?:者)?|composed by|composer)\\s*(?::|：)?\\s*$")
        private val themeReferencePrefix =
            Regex("(?i)(?:(?:variations?\\s+)?on\\s+a\\s+theme\\s+(?:of|by)|theme\\s+(?:of|by)|hommage\\s+[àa]|homage\\s+to|in\\s+memoriam|über\\s+ein\\s+thema\\s+von)\\s+$")
        private val possessiveBiographicalAfter = Regex(
            """^(?:['’]s\s+(?:concertmaster|konzertmeister|violinist|pianist|cellist|violist|organist|soprano|alto|tenor|baritone|bass|singer|conductor|pupil|student|disciple|friend|assistant|successor|mentor|teacher|biographer|patron|wife|widow|husband|daughter|son|brother|sister|family|circle|era|world|vienna|protege|protégé|collaborator|colleague|interpreter|specialist|champion)\b|的(?:首席|小提琴手|钢琴家|大提琴家|指挥|弟子|学生|學生|挚友|摯友|好友|时代|時代|传人|傳人|妻子|遗孀|遺孀|女儿|女兒|儿子|兒子))""",
            RegexOption.IGNORE_CASE,
        )
        private val composerSeparator = Regex("^\\s*[:：｜|‐–—-]\\s*")
        private val genericGenres =
            setOf(
                "钢琴协奏曲",
                "钢琴奏鸣曲",
                "交响曲",
                "奏鸣曲",
                "协奏曲",
                "symphony",
                "concerto",
                "sonata",
                "pianoconcerto",
                "pianosonata",
            )
        private val pieces = Regex("[\\p{IsHan}]|[\\p{L}\\p{M}&&[^\\p{IsHan}]]+(?=(?:1[89]|20)\\d{2}(?!\\d))|[\\p{L}\\p{M}\\p{N}&&[^\\p{IsHan}]]+")
        private val nameGap = Regex("[\\s_.·•’‘'‐–—-]*")
        private val nonClassical =
            Regex("装机|裝機|读书会|讀書會|政剧|政劇|v圈|虚拟主播|虛擬主播|游戏实况|遊戲實況|开箱|開箱", RegexOption.IGNORE_CASE)
        private val catalogNumber = TitleWorkResolver.catalogNumber
        private val performanceRole = Regex("^(?:指[挥揮]|[弹彈]奏|演[奏唱]|plays?\\b|conducts?\\b)", RegexOption.IGNORE_CASE)
        private val performanceCue =
            Regex(
                "演奏|演出|指挥|指揮|[录錄]音|作品|[选選]集|全集|現場|现场|音乐会|音樂會|独[奏唱]|獨[奏唱]|[钢鋼]琴|[协協]奏|交[响響]|[乐樂]章|奏[鸣鳴]|主[题題][变變]奏|安魂曲|受[难難]曲|[组組]曲|夜曲|[叙敘]事曲|[间間]奏曲|弥撒|彌撒|弥散|赋格|賦格|幻想曲|前奏曲|帕[蒂提]塔|歌[剧劇]|[声聲][乐樂]|[艺藝][术術]歌曲|歌曲|套曲|小提琴|大提琴|管弦|[爱愛][乐樂]|重奏|[练練][习習]曲|[圆圓]舞曲|即[兴興]曲|狂想曲|[诙詼][谐諧]曲|恰空|序曲|康塔塔|平均律|清唱[剧劇]|之歌|首歌|[钢鋼][协協]|小[协協]|大[协協]|[钢鋼]奏|\\b(?:symphon\\w*|sym\\.?|concert\\w*|sonat\\w*|quartet|quintet|trio|piano|clavier|harpsichord|violin|cello|orchestr\\w*|philharmonic|recital|conduct\\w*|plays?|sings?|live|record\\w*|variations|chaconne|fugue|fantasi[ae]|prelud\\w*|partita|suite|mass|requiem|passion|lieder?|ges[äa]ng\\w*|cantata|overture|waltz|mazurka|polonaise|impromptu|rhapsody|scherzo|intermezzo|opera|arr\\.)\\b",
                RegexOption.IGNORE_CASE,
            )
        private val collection =
            Regex(
                "全集|合集|[曲選选]集|合[辑輯]|[选選]集|全[录錄]音|演奏集|\\b(?:collection|edition|complete|recordings|plays?)\\b",
                RegexOption.IGNORE_CASE,
            )
        private val movement = Regex(
            """(?i)\s*(?:(?:(?:CD|Disc|Track|Part|分?P)\s*)?\d{1,4}[.、]?|[IVX]+[.、]?|(?:(?:P\d+\s*)?(?:[IVX]+|\d+)?[\s.:\-：]*(?:第.{1,4}[乐樂]章|allegro|largo|adagio|andante|scherzo|presto|finale).*))\s*"""
        )
        private val workCue =
            Regex(
                "奏[鸣鳴]|交[响響]|[协協]奏|四重奏|序曲|[变變]奏|\\b(?:symphony|concerto|sonata|quartet|overture|variations)\\b",
                RegexOption.IGNORE_CASE,
            )

        private fun hasWorkMarker(s: String) =
            workCue.containsMatchIn(s) || catalogNumber.containsMatchIn(s)

        private val ensembleCue = Regex("(?i)指[挥揮]|[乐樂][团團]|改[编編]|合奏|orchestr|conduct|arrang|transcri")
        private val concerto = Regex("协奏|協奏|concerto", RegexOption.IGNORE_CASE)
        private val orchestral =
            Regex("协奏|協奏|交响|交響|\\b(?:concerto|symphony)\\b", RegexOption.IGNORE_CASE)
        private val orchestraCredit =
            Regex(
                "(?:[\\p{IsHan}]{2,}(?:爱乐|愛樂|交响|交響)[乐樂][团團])|(?:(?:Berlin|Vienna|London|New York|Philharmonia|Concertgebouw)[\\w ]* (?:Philharmonic|Symphony|Orchestra))",
                RegexOption.IGNORE_CASE,
            )
        private val wellKnownArrangers =
            setOf("李斯特", "liszt", "franzliszt", "霍洛维茨", "horowitz", "vladimirhorowitz", "busoni", "ferrucciobusoni", "布索尼", "barshai", "巴尔沙伊", "巴爾沙伊", "rudolfbarshai")
        private val betweenArranger = Regex("\\s*[-–—/]\\s*")
        private val arrangement =
            Regex("改[编編]|編曲|编曲|\\b(?:arr\\.|arrang\\w*|transcri\\w*)", RegexOption.IGNORE_CASE)
        private val arrangerPrefix =
            Regex(
                "(?:改[编編]|[编編]曲|(?:arr(?:\\.|anged)|transcr(?:\\.|ibed))(?:\\s+for\\s+[\\p{L}\\s]{1,24})?(?:\\s+by)?)\\s*(?::|：)?\\s*$",
                RegexOption.IGNORE_CASE,
            )
        private val arrangerSuffix = Regex("^\\s*(?:改[编編]|[编編]曲)")
        private val creditId =
            Regex(
                "(?i)(?:matrix|take\\s*id|recording\\s*id|录音编号|錄音編號|矩阵号|矩陣號)\\s*(?::|：|#)?\\s*([A-Z0-9]+(?:[-./]|:)[A-Z0-9.-]+)"
            )
        private val fourDigit = Regex("(?<!\\d)(1[5-9]\\d{2}|20\\d{2})(?!\\d)")
        private val datedRecording =
            Regex(
                "(?i)(?:\\brec(?:orded|ordings?)?(?:\\s|\\.|:)*|\\bR\\.|\\blive(?:\\s+in\\s+\\w+)?(?:\\s|\\.|:|\\[|\\()*|录音[于]?(?::|：)?|錄音[於]?(?::|：)?|现场(?:录音)?(?::|：)?|現場(?:錄音)?(?::|：)?)(?:\\d{1,2}[-./]){0,2}\\s*$"
            )
        private val datedRecordingAfter =
            Regex(
                "(?i)^(?:\\.\\d{1,2}\\.\\d{1,2}(?!\\d)|\\s*[\\]）)]?\\s*[\\[(（]?\\s*(?:live\\b|现场|現場|实况|實況|录音|錄音))"
            )
        private val datedComposition = Regex("(?i)(?:创作|創作|作曲于|composed|written)\\s*(?::|：)?\\s*$")
        private val datedIssue =
            Regex("(?i)(?:再版|重制|重製|remaster(?:ed)?|reissue(?:d)?|published)\\s*(?::|：)?\\s*$")
        private val datedIssueAfter =
            Regex("(?i)^\\s*(?:再版|重制|重製|remaster(?:ed)?|reissue(?:d)?)")
        internal fun years(raw: String, latestDeath: Int?): List<YearEvidence> {
            val compositionSpans = raw.lineSequence().runningFold(0 to emptyList<IntRange>()) { (offset, _), line ->
                offset + line.length + 1 to ClassicalTitleText.compositionYearSpans(line).map {
                    (it.first + offset)..(it.last + offset)
                }
            }.flatMap { it.second }.toList()
            return fourDigit
                .findAll(raw)
                .map { m ->
                    val y = m.value.toInt()
                    val before = raw.substring(0, m.range.first).takeLast(38)
                    val after = raw.substring(m.range.last + 1).take(24)
                    val k =
                        when {
                            datedComposition.containsMatchIn(before) ||
                                compositionSpans.any { m.range.first in it } -> YearKind.COMPOSITION
                            datedIssue.containsMatchIn(before) ||
                                datedIssueAfter.containsMatchIn(after) ||
                                latestDeath != null && y > latestDeath -> YearKind.REISSUE
                            datedRecording.containsMatchIn(before) ||
                                (y in 1890..2099 && datedRecordingAfter.containsMatchIn(after)) ->
                                if (latestDeath != null && y > latestDeath) YearKind.REISSUE
                                else YearKind.RECORDING
                            else -> YearKind.UNRESOLVED
                        }
                    YearEvidence(y, k)
                }
                .distinct()
                .toList()
        }
    }
}
