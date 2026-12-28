package moe.ouom.neriplayer.core.classical.catalog

/**
 * Evidence, not popularity, determines the identity. The text passed to this component contains no
 * UP name. We mask whole spans before assigning roles; artist/composer are not mutually exclusive
 * IDs.
 */
internal class RecognitionEngine(private val records: Dictionary) {
    private data class UnitSpan(val start: Int, val end: Int, val key: String)

    private data class Field(val text: String, val index: Int)

    // Check title aliases before longest-match masking so a rejected ensemble leaves
    // the composer prefix available. Explicit artist tags and credits bypass this test.
    private fun isTitleCredit(
        ref: AliasRef, key: String, text: String, start: Int, end: Int, hits: List<CatalogSpan>,
    ): Boolean {
        val after = text.substring(end)
        if (key == "part" && partNumber.containsMatchIn(after) && text.substring(start, end).equals("part", true)) return false
        if (ref.kind == "composer") {
            if (key.all(Char::isDigit) || (numberWord.matches(key) && countedForm.containsMatchIn(after))) return false
            if (key == "les" && frenchArticleTail.containsMatchIn(after)) return false
            // Short transliterations can be syllables of a longer name (康斯坦丁, 威尔瑟).
            if ((key == "斯坦" || key == "威尔") && after.isNotEmpty() && after.first() in '\u4e00'..'\u9fff') return false
        }
        if (ref.kind == "performer" && chamberForm.containsMatchIn(key)) {
            val prefix = key.replace(chamberForm, "")
            if (hits.none { h -> h.start == start && h.key == prefix && h.refs.any { it.kind == "composer" } }) return true
            if (chamberDetail.containsMatchIn(after) || chamberLead.containsMatchIn(text.substring(0, start))) return false
            // “Végh Quartet – Beethoven Quartet” vs “Végh Quartet & Beethoven Quartet”.
            if (after.isBlank() && hits.any { h ->
                    h.end <= start && chamberForm.containsMatchIn(h.key) &&
                        h.refs.any { it.kind == "performer" && it.id != ref.id } &&
                        ensembleSeparator.matches(text.substring(h.end, start))
                }) return false
        }
        return true
    }

    // Filter whole names after masking, so "Clara Schumann's pupils" cannot
    // expose a shorter "Schumann" match.
    private fun contextualTitleRefs(text: String, hit: CatalogSpan): List<AliasRef> {
        val (start, end, key, refs) = hit
        val before = text.substring(0, start)
        val after = text.substring(end)
        val spoken = text.substring(start, end)
        if ((month.matches(key) && dateDay.containsMatchIn(after)) ||
            (key == "moscow" && (locationBefore.containsMatchIn(before) || locationAfter.containsMatchIn(after)))) return emptyList()
        if (key == "thecollection") return emptyList()
        // The catalog assigns a harpsichord role to film director Jean-Pierre Ponnelle.
        if (key == "jeanpierreponnelle" && !voiceCredit.containsMatchIn(after)) return emptyList()
        fun workOnly() = refs.filter { it.kind == "work" }
        if ((key == "emma" && personPlays.containsMatchIn(after)) ||
            (key == "ninorota" && shortRecital.containsMatchIn(after)) ||
            (key == "kreisler" && kreislerWork.containsMatchIn(after)) ||
            (key == "cl" && spoken.startsWith("c.", true))) return workOnly()
        if (kinship.containsMatchIn(after) || venue.containsMatchIn(after) || biography.containsMatchIn(after) ||
            excludedPerson.containsMatchIn(before) || themeAfter.containsMatchIn(after)) return workOnly()
        if (chineseNamePart.matches(key) &&
            (hanNeighbor.containsMatchIn(before.takeLast(1)) || hanNeighbor.containsMatchIn(after))) return workOnly()
        if ((key == "拉图" && before.endsWith("查") && after.startsWith("斯特拉")) ||
            (key == "特纳" && before.endsWith("福")) || (key == "西班牙" && after.startsWith("花园")) ||
            (key == "阿德莱德" && lisztCatalogue.containsMatchIn(after)) ||
            (key == "tchaikovsky" && before.trimEnd().lowercase().let { it.endsWith("andre") || it.endsWith("andré") })) return workOnly()
        if ((commonWord.matches(spoken)) || key == "tannhauser" ||
            (key == "siegfried" && refs.any { it.kind == "work" }) ||
            (key == "domingo" && before.trimEnd().endsWith("san", true)) ||
            (key == "seven" && after.trimStart().startsWith("veils", true))) return workOnly()
        if (catalogueContributor.containsMatchIn(before) && roleInBrackets.containsMatchIn(before) &&
            ('/' in before || '/' in after || '&' in after || before.contains("BWV", true))) return refs.filterNot { it.kind == "composer" }
        return refs
    }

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
                val preferred = performerAliases[key]
                if (preferred != null || records.possible(key)) {
                    val start = units[i].start
                    val end = units[j].end
                    val refs = records.alias(key)
                    val aliases = if (preferred != null && records.performer(preferred) != null)
                        refs.filterNot { it.kind == "performer" } + AliasRef(preferred, "performer")
                    else refs
                    val candidates = aliases.filter { ref ->
                        if (key == "mozartadagio" && mozartCatalogue.containsMatchIn(raw.substring(end))) false
                        else if (ref.kind == "work") workExclusions.none { start <= it.last && end > it.first }
                        else field.index >= 2 || isTitleCredit(ref, key, raw, start, end, hits)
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
            val refs = if (field.index < 2) contextualTitleRefs(raw, hit) else hit.refs
            if (refs.isNotEmpty()) accepted += hit.copy(refs = refs)
        }
        return accepted.sortedBy { it.start }
    }

    private fun titleRoles(hit: CatalogSpan, spans: List<CatalogSpan>, text: String, parentCast: Set<String>): CatalogSpan {
        val (start, end, _, refs) = hit
        val before = text.substring(0, start)
        val after = text.substring(end)
        val cast = refs.filter { it.kind == "performer" }
        val composers = refs.filter { it.kind == "composer" }
        // The RCA album collection identifies Arthur. A bare surname remains ambiguous.
        if (rcaSet.containsMatchIn(text) && cast.any { it.id == "local:arthur-rubinstein" } &&
            (hit.key == "rubinstein" || hit.key == "鲁宾斯坦")) {
            return hit.copy(refs = cast.filter { it.id == "local:arthur-rubinstein" })
        }
        if (cast.isEmpty() || composers.isEmpty()) return hit
        fun castOnly() = hit.copy(refs = refs.filterNot { it.kind == "composer" })
        fun composerOnly() = hit.copy(refs = refs.filterNot { it.kind == "performer" })
        if (voiceCredit.containsMatchIn(after) || recordedCollection.containsMatchIn(after) ||
            (bracketStart.containsMatchIn(before) && bracketCredit.containsMatchIn(after) && !pieceLead.containsMatchIn(after.trim().drop(1))) ||
            (parentCast.size == 1 && cast.any { it.id in parentCast } &&
                before.isBlank() && composerSeparator.containsMatchIn(after) && !workCue.containsMatchIn(after))) return castOnly()
        if (composers.size != 1 || accompany.containsMatchIn(before)) return hit
        val id = composers.single().id
        // Disambiguate before counting competing soloists in an archive.
        val otherCast = parentCast.size == 1 && id !in parentCast
        val paired = spans.any { s -> s.end <= start && s.refs.any { it.kind == "composer" } &&
            nameSeparator.matches(text.substring(s.end, start)) }
        if (id == "local:liszt" || id == "local:anton-rubinstein" ||
            (paired && (recitalList.containsMatchIn(before) || otherCast)) ||
            (discProgram.containsMatchIn(before) && (pieceLead.containsMatchIn(after) || after.trimStart().startsWith('&'))) ||
            (pieceLead.containsMatchIn(after) && (before.isBlank() || otherCast || bracketCredit.containsMatchIn(before.trim().takeLast(1)))) ||
            (otherCast && (id == "local:rachmaninoff" || id == "local:busoni") &&
                (archiveDual.containsMatchIn(after) || recitalList.containsMatchIn(before) || before.trimEnd().endsWith("of", true))) ||
            (otherCast && archiveDual.containsMatchIn(after) && fourDigit.containsMatchIn(before) &&
                (after.contains("Op.") || after.trimStart().startsWith("From ", true))) ||
            (before.trimEnd().endsWith('(') && after.trimStart().startsWith(')') && otherCast && spans.any { s -> s.end < start && s.refs.any { it.id in parentCast } })) {
            return composerOnly()
        }
        return hit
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
        if (nonClassical.containsMatchIn(headings))
            return RecordingRecognition(ContentKind.NON_CLASSICAL, source)
        if (ClassicalTitleText.isLecture(headings, part))
            return RecordingRecognition(ContentKind.LECTURE, source)
        val fields =
            listOf(part, parent, desc, source.artistCredit.take(384)).mapIndexed { i, s ->
                Field(s, i)
            }
        val byField = fields.map(::matches).toMutableList()
        byField[1] = byField[1].map { titleRoles(it, byField[1], parent, emptySet()) }
        val parentCast = byField[1].flatMap { h -> h.refs.filter { it.kind == "performer" }.map { it.id } }.toSet()
        byField[0] = byField[0].map { titleRoles(it, byField[0], part, parentCast) }
        // A lone movement heading (e.g. “Burial”) can collide with a mononymous artist.
        // Only defer to a parent naming both a work and its catalogue's composer.
        if (byField[0].singleOrNull()?.refs?.all { it.kind == "composer" } == true && latinHeading.matches(part.trim())) {
            val mark = catalogNumber.findAll(parent).singleOrNull()
            val owner = mark?.let { TitleWorkResolver.owner(TitleWorkResolver.canonicalTag(it.groupValues[1])) }
            if (owner != null && byField[1].any { h -> h.refs.any { it.kind == "composer" && it.id == owner } } &&
                byField[1].any { h -> h.refs.any { it.kind == "work" && records.work(it.id)?.composerId == owner } }) {
                byField[0] = emptyList()
            }
        }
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
            archive.containsMatchIn(evidenceText) || performanceCue.containsMatchIn(evidenceText) ||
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
                    (arrangerPrefix.containsMatchIn(before.takeLast(28)) &&
                        !(prev != null && arrangerLead.containsMatchIn(field.substring(prev.end, hit.start)))) ||
                    arrangementRole.containsMatchIn(field.substring(hit.end)) ||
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
                val composerIds = m.refs.filter { it.kind == "composer" }.map { it.id }
                val owner = catalog?.let { TitleWorkResolver.owner(TitleWorkResolver.canonicalTag(it.groupValues[1])) }
                if (owner != null && owner !in composerIds) return@filter false
                val sameFieldWork = byField[m.field].any { h -> h.start >= m.end && text.substring(m.end, h.start).none { it in "，,;；\n" } && h.refs.any { a ->
                    a.kind == "work" && records.work(a.id)?.composerId in composerIds
                } }
                val inComposerList =
                    onlyComposer.any { it.field == m.field && it.end < m.start && composerListSeparator.matches(text.substring(it.end, m.start)) } &&
                        onlyComposer.any { it.field == m.field && it.start > m.end && composerListSeparator.matches(text.substring(m.end, it.start)) }
                val leadingSeparatedWork =
                    onlyComposer.isEmpty() &&
                        sepMatch != null &&
                        text.substring(0, m.start).trim().isEmpty() &&
                        !performanceRole.containsMatchIn(tail.take(20)) &&
                        (hasWorkMarker(tail) || sameFieldWork)
                tail.startsWith("作曲") ||
                    inComposerList ||
                    playsComposer.containsMatchIn(text.substring(0, m.start)) ||
                    dualWorkTitle.containsMatchIn(tail) ||
                    ("local:liszt" in composerIds && lisztCatalogue.containsMatchIn(tail)) ||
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
        val (resolved, composerHint) = TitleWorkResolver(records).resolve(fields.map { it.text }, all, selected,
            sharedParent && !partHasWork, candidates)
        val works = resolved.associateByTo(linkedMapOf()) { it.id }
        val compIds = (selected.flatMap(::chosen) + resolved.map { it.composerId }).distinct()
            .ifEmpty { listOfNotNull(composerHint) }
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
        val directorName = directorNote.find(source.description)?.groupValues?.get(1)
        for (m in all.filterNot { it in arrangeHits || it in selectedSet }) {
            if (m.field < 2 && m.refs.any { it.kind == "work" && it.id in works }) continue
            val spoken = fields[m.field].text.substring(m.start, m.end)
            if (m.key in genericOrchestraAliases && !(
                m.key.startsWith("爱乐") && fields[m.field].text.substring(0, m.start).trimEnd().takeLast(2) in setOf("指挥", "指揮") &&
                    performers.values.any { "conductor" in it.roles }
            )) {
                candidates += spoken
                continue
            }
            val fieldText = fields[m.field].text
            if (isSingleLatinWordInUnmatchedPersonName(fieldText, m.start, m.end, spoken, byField[m.field])) {
                candidates += spoken
                continue
            }
            val independentCredit = m.field == 3 || (m.field == 1 && archive.containsMatchIn(parent)) ||
                bracketStart.containsMatchIn(fieldText.substring(0, m.start)) && bracketCredit.containsMatchIn(fieldText.substring(m.end)) ||
                voiceCredit.containsMatchIn(fieldText.substring(m.end))
            if (m.field < 3 && (director.containsMatchIn(fieldText.substring(0, m.start)) ||
                    (directorName != null && CatalogKeys.normalize(directorName) == m.key))) continue
            val possibles =
                m.refs
                    .filter { it.kind == "performer" && (independentCredit || (it.id !in compIds && it.id !in arrange)) }
                    .mapNotNull { records.performer(it.id) }
                    .filterNot { p -> "institution" in p.roles ||
                        (!independentCredit && confirmedComposers.any { it.name == p.name }) }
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
        private val chamberForm = Regex("""(?:string|piano)?(?:trio|quartett?|quintet)$|(?:弦乐|钢琴)?[三四五]重奏$""", RegexOption.IGNORE_CASE)
        private val chamberDetail = Regex("""^[\s,，:：]*(?:全集|全套|全[0-9一二三四五六七八九十]+首|第[0-9一二三四五六七八九十]+|(?:[降升]?[a-g][大小][调調])|(?:nos?|nr|op(?:us)?|d|k[v]?)\.?\s*\d|in\s+[a-g]\b)""", RegexOption.IGNORE_CASE)
        private val ensembleSeparator = Regex("""[\s】\])）:：\-–—]*""")
        private val latinHeading = Regex("[a-zA-Z]+")
        private val chamberLead = Regex("""(?:演奏|演绎|演繹|\bplays?|\bcomplete)\s*$""", RegexOption.IGNORE_CASE)
        private val partNumber = Regex("""^[\s._-]*(?:\d+|[ivxl]+)(?!\p{L})""", RegexOption.IGNORE_CASE)
        private val month = Regex("""^(?:january|february|march|april|may|june|july|august|september|october|november|december)$""", RegexOption.IGNORE_CASE)
        private val dateDay = Regex("""^[\s._-]+\d{1,4}(?!\d)""", RegexOption.IGNORE_CASE)
        private val locationBefore = Regex("""\b(?:in|at|from|live in)\s+$""", RegexOption.IGNORE_CASE)
        private val locationAfter = Regex("""^\s*(?:recital|radio|conservatory|philharmonic hall)\b""", RegexOption.IGNORE_CASE)
        private val themeAfter = Regex("""^\s*(?:的)?主[题題][变變]奏""", RegexOption.IGNORE_CASE)
        private val hanNeighbor = Regex("""^[·•・\p{IsHan}]""", RegexOption.IGNORE_CASE)
        private val biography = Regex("""^在[^，。|]{1,20}的[^，。|]{0,5}年|^家的影像""", RegexOption.IGNORE_CASE)
        private val excludedPerson = Regex("""(?:除了?|不含|不包括|except|excluding)\s*$""", RegexOption.IGNORE_CASE)
        private val commonWord = Regex("""^(?:les|her|mia|schon|cher|cl)$""", RegexOption.IGNORE_CASE)
        private val roleInBrackets = Regex("""[【\[(（][^】\]）)]*$""", RegexOption.IGNORE_CASE)
        private val catalogueContributor = Regex("""(?:\bBWV\s*\d+|指[挥揮][：:])""", RegexOption.IGNORE_CASE)
        // Prefer complete credits over ambiguous surname fragments in the catalog.
        private val performerAliases = mapOf(
            "滕斯泰特" to "local:tennstedt", "格里戈利柯岗" to "wd:Q4225982",
            "josefhofmann" to "wd:Q505921", "约瑟夫霍夫曼" to "wd:Q505921",
            "ernstvondohnanyi" to "wd:Q78532", "andretchaikovsky" to "wd:Q522997",
            "jaschaspivakovsky" to "wd:Q4431188", "雅沙斯皮瓦科夫斯基" to "wd:Q4431188",
            "萨缪尔费因伯格" to "wd:Q1971227", "君特旺德" to "wd:Q62692",
            "莫伊塞维奇" to "wd:Q817970", "科瓦塞维奇" to "wd:Q1503615",
            "雅科夫菲利尔" to "wd:Q931515", "奥拉夫森" to "wd:Q27916341",
        )
        private val chineseNamePart = Regex("""^(?:科夫|维奇|拉夫|约翰|雅沙|莫里斯|罗恩|弗朗西斯)$""", RegexOption.IGNORE_CASE)
        private val pieceLead = Regex("""^[\s_.:：—–-]*(?:[升降]?[a-g][大小][调調]|(?:小提琴|大提琴|钢琴)?奏[鸣鳴]曲|第[一二三四五六七八九十0-9]+|前奏曲|钢琴协奏曲|[钢鋼][协協]|(?:\d+\s+)?(?:piano\s+)?(?:concertos?|preludes?|[ée]tudes?|sonatina|rhapsody|fantasia|elegy|serenade|sonata|symphony|variations)\b)""", RegexOption.IGNORE_CASE)
        private val arrangementRole = Regex("""^\s+(?:transcription|edition(?!\s+(?:CD|Vol|Disc)))\b""", RegexOption.IGNORE_CASE)
        private val transcriptionPair = Regex("""^\s*(?:_|[-–—/]|[(（])\s*$""", RegexOption.IGNORE_CASE)
        private val recitalList = Regex("""(?:\brecital\b|[独獨]奏[会會]|[现現][场場][录錄]音|[演弹彈]奏|[现現][场場])""", RegexOption.IGNORE_CASE)
        private val bracketCredit = Regex("""^\s*[\]】）)]""", RegexOption.IGNORE_CASE)
        private val recordedCollection = Regex("""^[\s:：]*(?:[录錄]音集|[录錄]音合[辑輯]|演奏[选選]集|[遗遺][产產]保全[录錄]|自奏)""", RegexOption.IGNORE_CASE)
        private val archive = Regex("""[遗遺][产產]保全[录錄]|[录錄]音集|\b(?:recordings?|collection)\b""", RegexOption.IGNORE_CASE)
        private val archiveDual = Regex("""^[\s_.:：\-–—]*(?:[A-ZÀ-Ž][\p{L}’\x27]+|[一二三四五六七八九十\d]+首|[《“])""", RegexOption.IGNORE_CASE)
        private val bracketStart = Regex("""[【\[]\s*$""", RegexOption.IGNORE_CASE)
        private val voiceCredit = Regex("""^\s*(?:自奏|演奏|演[绎繹]|[弹彈]奏|指[挥揮]|plays?\b|conducts?\b)""", RegexOption.IGNORE_CASE)
        private val nameSeparator = Regex("""^\s*(?:,|、|，|和|[与與]|&|and)\s*$""", RegexOption.IGNORE_CASE)
        private val personPlays = Regex("""^\s+\p{Lu}[\p{L}\-]+\s*(?:演奏|指[挥揮]|plays?\b)""", RegexOption.IGNORE_CASE)
        private val accompany = Regex("""(?:[+]|with|伴奏|合作)\s*$""", RegexOption.IGNORE_CASE)
        private val arrangerLead = Regex("""(?:改[编編]|[编編]曲)\s*$""", RegexOption.IGNORE_CASE)
        private val shortRecital = Regex("""^\s+recital\b""", RegexOption.IGNORE_CASE)
        private val discProgram = Regex("""(?:\b(?:CD|disc)\s*\d+|\b(?:19|20)\d{2}s?(?:\.\d+){0,2})\s*$""", RegexOption.IGNORE_CASE)
        private val director = Regex("""(?:[导導]演|directed by|director)\s*[:：]?\s*$""", RegexOption.IGNORE_CASE)
        private val directorNote = Regex("""(?:[导導]演|directed by|director)\s*[:：]?\s*([^\n，,;；]+)""", RegexOption.IGNORE_CASE)
        private val mozartCatalogue = Regex("""\bK(?:V)?\.?\s*\d""", RegexOption.IGNORE_CASE)
        private val rcaSet = Regex("""\bRCA(?:\b|[专專][辑輯]).{0,48}(?:全集|\bcollection\b)""", RegexOption.IGNORE_CASE)
        private val venue = Regex("""^\s*(?:博物[馆館]|纪念馆|紀念館|音[乐樂][学學]院|音[乐樂][厅廳]|(?:museum|memorial hall|academy of music|conservatory|hall|musikfest|festival)\b)""", RegexOption.IGNORE_CASE)
        private val frenchArticleTail = Regex("""^\s+\p{Ll}""")
        private val composerListSeparator = Regex("""\s*[,，、]\s*""")
        private val kreislerWork = Regex("""^\s+(?:Sch[oö]n|La |Allegretto|Andantino|Caprice|Praeludium|Preghiera|Sicilienne)""", RegexOption.IGNORE_CASE)
        private val kinship = Regex("""^\s*(?:的(?:老[师師]|恩[师師]|[师師][兄弟姐妹]|[导導][师師])|的?(?:得意|女|男|[亲親][传傳]|[一二三四五六七八九十几數数0-9]+位)?(?:弟子|[门門]生|[学學]生)|['’]s\s+(?:pupil|student|disciple|teacher|mentor)\b)""", RegexOption.IGNORE_CASE)
        private val countedForm = Regex("""^\s+(?:piano\s+|orchestral\s+|string\s+)?(?:pieces|quartets|trios|songs|dances|sonatas|symphonies|variations|preludes|etudes)\b""", RegexOption.IGNORE_CASE)
        private val numberWord = Regex("""^(?:two|three|four|five|six|seven|eight|nine|ten|eleven|twelve)$""", RegexOption.IGNORE_CASE)
        private val playsComposer = Regex("""(?:演奏|演绎|演繹|\bplays?|\bperforms?)\s*$""", RegexOption.IGNORE_CASE)
        private val lisztCatalogue = Regex("""^[^,，;；\n]{0,48}?\bS\.\s*\d{1,3}(?!\d)""", RegexOption.IGNORE_CASE)
        private val dualWorkTitle = Regex("""^(?:交[响響][诗詩]|(?:[练練][习習]曲|狂想曲|奏[鸣鳴]曲)[第《]|\b(?:[ée]tude|rhapsody|sonata)\b)""", RegexOption.IGNORE_CASE)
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
        private val nameGap = Regex("[\\s_.·•・’‘'‐–—-]*")
        private val nonClassical =
            Regex("[动動][画畫]短片|[广廣]告[：:]|[编編]程|微[积積]分|字幕制作|加字幕教程|装机|裝機|读书会|讀書會|政剧|政劇|v圈|虚拟主播|虛擬主播|游戏实况|遊戲實況|开箱|開箱", RegexOption.IGNORE_CASE)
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
            setOf("李斯特", "liszt", "franzliszt", "霍洛维茨", "horowitz", "vladimirhorowitz", "godowsky", "戈多夫斯基", "busoni", "ferrucciobusoni", "布索尼", "barshai", "巴尔沙伊", "巴爾沙伊", "rudolfbarshai")
        private val betweenArranger = transcriptionPair
        private val arrangement =
            Regex("改[编編]|編曲|编曲|\\b(?:arr\\.|arrang\\w*|transcri\\w*)", RegexOption.IGNORE_CASE)
        private val arrangerPrefix =
            Regex(
                "(?:改[编編]|[编編]曲|(?:orchestrated|arr(?:\\.|anged)|transcr(?:\\.|ibed))(?:\\s+for\\s+[\\p{L}\\s]{1,24})?(?:\\s+by)?)\\s*(?::|：)?\\s*$",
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
