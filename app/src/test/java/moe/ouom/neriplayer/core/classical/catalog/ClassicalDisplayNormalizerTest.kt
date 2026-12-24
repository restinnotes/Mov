package moe.ouom.neriplayer.core.classical.catalog

import org.junit.Assert.*
import org.junit.Test

class ClassicalDisplayNormalizerTest {
    private fun source(title: String, parent: String = "", index: Int = 1) =
        PlayableSource("bili:test:$index", "bili:test", parent, title, partIndex = index)

    @Test fun recommendationPrefixDoesNotReject32CatalogueIdentifiedParts() {
        val engine = RecognitionEngine(bootstrapFixture())
        val parent = "【版本挑选】巴赫全集 Vol.3 Part.5——键盘作品：奏鸣曲、协奏曲、变奏曲和其他 (BWV963-994)"
        for ((index, bwv) in (963..994).withIndex()) {
            val title = if (bwv == 966) "BWV966 Sonata (S. Richter)" else "BWV$bwv"
            val result = engine.recognize(source(title, parent, index + 1))
            assertEquals(title, ContentKind.PERFORMANCE, result.kind)
            assertEquals(title, "local:bach", result.composer?.id)
            assertEquals(title, title, result.source.partTitle)
        }
        assertEquals(ContentKind.LECTURE, engine.recognize(source("Part1", parent)).kind)
        assertEquals(ContentKind.LECTURE, engine.recognize(source("教学 即兴演奏 勃二钢协片段")).kind)
        assertEquals(ContentKind.LECTURE, engine.recognize(source("BWV966 Sonata", "巴赫作品赏析")).kind)
        assertNotEquals(ContentKind.LECTURE, engine.recognize(source("Bach BWV966", "版本推荐")).kind)
        assertNotEquals(ContentKind.LECTURE, engine.recognize(source("演奏实录：巴赫", "唱片推荐")).kind)
    }

    @Test fun dateAndTempoWordsCannotBecomeWorkAliases() {
        val seed = bootstrapFixture()
        val dict = object : Dictionary by seed {
            override fun possible(key: String) = key in setOf("august", "un") || seed.possible(key)
            override fun alias(key: String) = if (key in setOf("august", "un")) {
                listOf(AliasRef(key, "work"))
            } else seed.alias(key)
            override fun work(id: String) = if (id in setOf("august", "un")) {
                Work(id, id.replaceFirstChar(Char::uppercaseChar), "local:ives")
            } else seed.work(id)
            override fun composer(id: String) = if (id == "local:ives") Composer(id, "Charles Ives") else seed.composer(id)
        }
        val engine = RecognitionEngine(dict)
        assertTrue(engine.recognize(source("August 2, 1949")).works.isEmpty())
        assertTrue(engine.recognize(source("1st mvt. - Un poco sostenuto - Allegro")).works.isEmpty())
        assertEquals("august", engine.recognize(source("Charles Ives: August")).works.single().id)
    }

    @Test fun adjacentMovementsInheritOnlyAContiguousCatalogue() {
        val pages = mapOf(4 to "Beethoven Piano Sonata No. 32, Op. 111 – 1st mvt.",
            5 to "2nd mvt. Arietta", 6 to "III. Allegro")
        assertEquals("Op. 111", biliPartCatalogue(pages.getValue(5), 5) { pages })
        assertEquals("Op. 111", biliPartCatalogue(pages.getValue(6), 6) { pages })
        assertEquals("", biliPartCatalogue(pages.getValue(6), 6) { pages - 5 })
        assertEquals("", biliPartCatalogue("I. New work", 6) { pages })
        assertEquals("", biliPartCatalogue(pages.getValue(6), 6) { pages + (5 to "II. Op. 109") })
        assertEquals("", biliPartCatalogue(pages.getValue(6), 6) { pages + (5 to "第一乐章 Allegro") })
        assertEquals("BWV 966", biliPartCatalogue("第二乐章", 2) { mapOf(1 to "BWV 966 Sonata") })
        assertEquals("", biliPartCatalogue("II.", 2) { mapOf(1 to "Bach BWV963-994") })
        assertEquals("", biliPartCatalogue("II.", 2) { mapOf(1 to "Brahms Op. 116/117/118") })
        assertEquals("", biliPartCatalogue("II.", 2) { mapOf(1 to "Beethoven Op. 111 – II. Arietta") })
        assertEquals("Op. 109", biliPartCatalogue("II. Prestissimo", 7) {
            pages + (6 to "I. Beethoven Op. 109")
        })
        assertEquals("Op. 116 No. 1", biliPartCatalogue("II.", 2) { mapOf(1 to "I. Brahms Op. 116 No. 1") })
    }

    @Test fun fischerRetainsDistinctDatesAndUncertaintyAndTrustsMatchingVerifiedCredit() {
        val may = "Piano Sonata No. 32 in C minor, Op. 111 1954.5.18-20"
        val july = "Piano Sonata No. 32 In C Minor, Op. 111 1954.7.28"
        val paper = "纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?)"
        val a = ClassicalDisplayNormalizer.normalize(may)
        val b = ClassicalDisplayNormalizer.normalize(july)
        assertEquals("Op. 111", a.catalogue)
        assertEquals("1954.5.18-20", a.recordingDate)
        assertEquals("1954.7.28", b.recordingDate)
        assertNotEquals(a, b)
        assertEquals("1923(1909?)", ClassicalDisplayNormalizer.normalize(paper).recordingDate)
        assertEquals("1931-1939", ClassicalDisplayNormalizer.normalize("Historical Recording 1931-1939").recordingDate)
        assertNull(a.performer)
        assertEquals(may, a.rawTitle)
        val foreign = RecordingRecognition(ContentKind.PERFORMANCE, source(july),
            performers = listOf(Performer("p", "Edwin Fischer", emptySet())))
        assertNull(ClassicalDisplayNormalizer.normalize(may, foreign).performer)
        val parent = foreign.copy(source = source(may, "Edwin Fischer 1948"))
        assertEquals("Edwin Fischer", ClassicalDisplayNormalizer.normalize(may, parent).performer)
        val printed = "$may (Edwin Fischer)"
        assertEquals("Edwin Fischer", ClassicalDisplayNormalizer.normalize(
            printed, foreign.copy(source = source(printed)),
        ).performer)
    }

    @Test fun filenamesAndFallbackRetainRawTextWithoutMadeUpMetadata() {
        val file = "4th mvt. - Allegro con brio.wav"
        val result = ClassicalDisplayNormalizer.normalize(file)
        assertEquals(file, result.rawTitle)
        assertEquals("4th mvt. - Allegro con brio", result.headline)
        assertEquals(result.headline, result.movementNote)
        assertEquals(ClassicalDisplayLevel.TITLE, result.level)

        for (label in listOf("cd35", "Part1", "视频", "rec0924_1407.m4a", "教学 即兴演奏 勃二钢协片段",
            "Carl Friedberg 演奏选集 20:04", "Carl Friedberg 演奏选集 34:28")) {
            val fields = ClassicalDisplayNormalizer.normalize(label)
            assertEquals(label, fields.rawTitle)
            assertNull(label, fields.catalogue)
            assertEquals(label, "Carl Friedberg".takeIf { label.startsWith(it) }, fields.performer)
            assertNull(label, fields.recordingDate)
            assertEquals(label.removeSuffix(".m4a"), fields.headline)
        }
        assertNotEquals(
            ClassicalDisplayNormalizer.normalize("Carl Friedberg 演奏选集 20:04"),
            ClassicalDisplayNormalizer.normalize("Carl Friedberg 演奏选集 34:28"),
        )
        assertNull(ClassicalDisplayNormalizer.normalize("Piano Sonata, Op. 110 remastered 2024").recordingDate)
    }

    @Test fun realTitlesProjectEveryDisplayFieldWithoutReplacingRawText() {
        data class Case(
            val raw: String,
            val headline: String,
            val composer: String? = null,
            val catalogue: String? = null,
            val performer: String? = null,
            val date: String? = null,
            val note: String? = null,
        )
        val cases = listOf(
            Case("Ferdinand Grossmann指挥莫扎特《安魂曲》 (1957)", "安魂曲", "莫扎特",
                performer = "Ferdinand Grossmann 指挥", date = "1957"),
            Case("【汉斯·施密特-伊塞尔施泰特/NDR】巴赫：B小调弥撒 | 1950 tahra", "B小调弥撒", "巴赫",
                performer = "汉斯·施密特-伊塞尔施泰特/NDR", date = "1950", note = "tahra"),
            Case("Busch Quartet, Serkin--Brahms Chamber Works(op.25,26,34,115,40,51-1,67,78,100)",
                "Chamber Works", "Brahms", "Op. 25, 26, 34, 115, 40, 51-1, 67, 78, 100", "Busch Quartet, Serkin"),
            Case("【企鹅三星带花#041】贝多芬: 弦乐四重奏 等 布施四重奏 Busch Quartet 演奏 舒伯特...",
                "弦乐四重奏 等", "贝多芬", performer = "布施四重奏 / Busch Quartet", note = "企鹅三星带花 #041"),
            Case("【勃一/神演】从黑暗与阵痛中爆发——Furtwängler, NWDR Sinfonie Orchester...",
                "从黑暗与阵痛中爆发", performer = "Furtwängler, NWDR Sinfonie Orchester", note = "【勃一】"),
            Case("Piano Sonata No. 32 in C minor, Op. 111 1954.5.18-20", "Piano Sonata No. 32 in C minor",
                catalogue = "Op. 111", date = "1954.5.18-20"),
            Case("纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?)", "Sonate Nr. 31 As-Dur",
                catalogue = "Op. 110", date = "1923(1909?)", note = "纸带"),
            Case("4th mvt. - Adagio - Allegro non troppo, ma con brio.wav",
                "4th mvt. - Adagio - Allegro non troppo, ma con brio"),
            Case("星河鹭起，画图难足 Carl Friedberg 演奏选集", "星河鹭起，画图难足 Carl Friedberg 演奏选集",
                performer = "Carl Friedberg"),
            Case("【版本挑选】[中字] 巴赫：【高音质】奏鸣曲 BWV966 【CD 自抓】",
                "奏鸣曲", "巴赫", "BWV 966", note = "CD 自抓"),
            Case("【1920s-40s历史录音】Brahms: Piano Sonata Op. 5 1931–1939",
                "Piano Sonata", "Brahms", "Op. 5", date = "1931–1939", note = "1920s-40s 历史录音"),
        )
        for (case in cases) {
            val actual = ClassicalDisplayNormalizer.normalize(case.raw)
            assertEquals(case.raw, case.raw, actual.rawTitle)
            assertEquals(case.raw, case.headline, actual.headline)
            assertEquals(case.raw, case.composer, actual.composer)
            assertEquals(case.raw, case.catalogue, actual.catalogue)
            assertEquals(case.raw, case.performer, actual.performer)
            assertEquals(case.raw, case.date, actual.recordingDate)
            assertEquals(case.raw, case.note, actual.note)
            assertTrue(case.raw, actual.isNormalized)
        }
    }

    @Test fun trustedAliasCreditsAndCanonicalWorkBeatPrintedSpellingButNotRawTitle() {
        val original = "BWV966 Sonata (S. Richter)"
        val performance = RecordingRecognition(
            ContentKind.PERFORMANCE,
            source(original),
            composer = Composer("bach", "Johann Sebastian Bach"),
            works = listOf(Work("bwv966", "Sonata in C major, BWV 966", "bach")),
            performers = listOf(
                Performer("richter", "Sviatoslav Richter", setOf("piano")),
                Performer("label", "Record label", emptySet(), creditOnly = true),
            ),
        )
        val result = ClassicalDisplayNormalizer.normalize(original, performance)
        assertEquals(original, result.rawTitle)
        assertEquals("Johann Sebastian Bach", result.composer)
        assertEquals("Sonata in C major", result.headline)
        assertEquals("BWV 966", result.catalogue)
        assertEquals("Sviatoslav Richter", result.performer)
        assertEquals("Johann Sebastian Bach · Sonata in C major", result.listTitle)
        assertEquals("Sviatoslav Richter · BWV 966", result.secondaryLine("sviatoslav richter"))
        assertNull(ClassicalDisplayNormalizer.normalize("another song", performance).performer)
        assertEquals("Sviatoslav Richter", ClassicalDisplayNormalizer.normalizeMatchingSource(
            "BWV 966 Sonata", performance,
        ).performer)

        val placeholder = performance.copy(works = listOf(Work("title:placeholder", "Synthetic", "bach")))
        assertEquals("Sonata", ClassicalDisplayNormalizer.normalize(original, placeholder).headline)
    }

    @Test fun preservesAmbiguityAndOmitsRepeatedComposerCatalogueAndUploader() {
        val fields = ClassicalDisplayFields(
            headline = "Bach Sonate BWV 966",
            rawTitle = "original",
            composer = "Bach",
            performer = "Sviatoslav Richter",
            catalogue = "BWV966",
            recordingDate = "1954.5.18–20",
            note = "纸带 · 纸带",
        )
        assertEquals("Bach Sonate BWV 966", fields.listTitle)
        assertEquals("Sviatoslav Richter · 1954.5.18–20 · 纸带", fields.secondaryLine("Sviatoslav Richter"))
        assertEquals("Sviatoslav Richter · 1954.5.18–20 · 纸带 · zedmid",
            fields.secondaryLine("zedmid", includeCatalogue = false))
        val mixed = "巴赫 BWV963-994"
        assertEquals(mixed, ClassicalDisplayNormalizer.normalize(mixed).rawTitle)
        assertNull(ClassicalDisplayNormalizer.normalize(mixed).catalogue)
        val counterexamples = listOf("cd35", "Part1", "视频", "rec0924_1407.m4a", "教学 即兴演奏 勃二钢协片段")
        for (title in counterexamples) {
            val value = ClassicalDisplayNormalizer.normalize(title)
            assertEquals(title, value.rawTitle)
            assertEquals(title.removeSuffix(".m4a"), value.headline)
            assertEquals("", value.secondaryLine())
            assertNull(value.composer)
            assertNull(value.note)
        }
    }
    @Test fun review04DisambiguatesCreationLifetimesAndReissuesFromRecordingDates() {
        val negatives = listOf(
            "贝多芬 - 第一钢琴奏鸣曲 Op. 2 No. 1（1795）",
            "贝多芬 - 第三十二钢琴奏鸣曲 Op. 111（1821-1822）",
            "肖邦 · 升F大调船歌 （1845-46） · Alfred Hoehn · Op. 60 · 1845",
            "珍稀录音 Frieder Weissmann（1893-1984）晚年指挥贝多芬第九交响曲 · 1893-1984",
            "斯克里亚宾 - 第九钢琴奏鸣曲（黑弥撒） Op. 68（1912-1913）",
            "斯克里亚宾 - 2首乐曲 Op. 57（1908）",
            "Bach: Capriccio BWV 992 (1704)",
            "Mozart: Piano Sonata K. 332 (1783)",
            "Schubert: Symphony No. 8 D. 759 (1822)",
            "瓦尔特：录音集（2019 Remastered）",
            "Piano Sonata Op. 110 remastered 2024",
            "Bach: BWV 1055 (2000-1954)",
        )
        for (raw in negatives) {
            val result = ClassicalDisplayNormalizer.normalize(raw)
            assertNull(raw, result.recordingDate)
            assertEquals(raw, result.rawTitle)
        }
        val positives = mapOf(
            "Piano Concerto No. 3 in C Minor, Op. 37 1954.5" to "1954.5",
            "Piano Sonata No. 23 In F Minor, Op. 57 1935.2.11/6.3" to "1935.2.11/6.3",
            "Kathleen Ferrier - Brahms & Mahler - Tuxen & Barbirolli - 1949, 1952" to "1949, 1952",
            "纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?)" to "1923(1909?)",
            "Keyboard Concerto BWV1055 1948.10.25" to "1948.10.25",
            "Bach: BWV 1055 (1948.10.25)" to "1948.10.25",
            "Bach: BWV 1055 recorded (1948)" to "1948",
            "Bach: Keyboard Concerto BWV 1055 (1948)" to "1948",
            "珍贵錄音 Alfred Cortot plays Chopin- 24 Préludes, Op.28 (1955)" to "1955",
            "Historical Recording 1931-1939" to "1931-1939",
            "Ferdinand Grossmann指挥莫扎特《安魂曲》 (1957)" to "1957",
        )
        for ((raw, date) in positives) {
            val result = ClassicalDisplayNormalizer.normalize(raw)
            assertEquals(raw, date, result.recordingDate)
            assertEquals(raw, result.rawTitle)
        }
        val supported = RecognitionEngine.years("Op. 68（1912-1913）", 1915)
        assertEquals(listOf(YearEvidence(1912, YearKind.COMPOSITION), YearEvidence(1913, YearKind.COMPOSITION)), supported)
    }

    @Test fun review04DropsOnlyKnownNoiseAndRetainsMaterialAndArrangement() {
        val noise = "【搬运】[自制]【音频】【高音质】【无损】[中字]【双语字幕】【待重制】【整轨】【爆演】【神演】【珍贵录音】【珍稀录音】[mqms]"
        val kept = listOf("【CD 9/9】", "【拜罗伊特音乐节】", "【Pristine修复】", "【弦乐四重奏】")
        val raw = noise + kept.joinToString("") + "贝多芬《悲怆》弦乐四重奏版"
        val recognized = RecognitionEngine(bootstrapFixture()).recognize(source(raw))
        val display = ClassicalDisplayNormalizer.normalize(raw, recognized)
        assertEquals(raw, display.rawTitle)
        assertTrue(display.headline, display.headline.contains("弦乐四重奏版"))
        val visible = display.headline + " " + display.note
        kept.forEach { assertTrue(visible, visible.contains(it)) }
        listOf("搬运", "无损", "爆演", "神演", "mqms").forEach { assertFalse(visible, visible.contains(it)) }
        val variedTitle = "纸带 Beethoven: Piano Sonata No. 8, Op. 13 1st mvt.（上） Broadcast"
        val varied = ClassicalDisplayNormalizer.normalize(variedTitle, RecognitionEngine(bootstrapFixture()).recognize(source(variedTitle)))
        assertTrue(varied.headline, varied.headline.contains("1st mvt."))
        assertTrue(varied.headline, varied.headline.contains("（上）"))
        assertTrue(varied.note, varied.note.orEmpty().contains("Broadcast"))
        assertTrue(varied.note, varied.note.orEmpty().contains("纸带"))
        val anthology = ClassicalDisplayNormalizer.normalize("【搬运】[mp3] 贝多芬钢琴奏鸣曲全集")
        assertTrue(anthology.headline, anthology.headline.contains("钢琴奏鸣曲全集"))
        assertFalse(anthology.headline, anthology.headline.contains("搬运"))
        assertNull(ClassicalDisplayNormalizer.normalize("巴赫全集赏析 BWV966").catalogue)
    }

    @Test fun review04PrintsParenthesizedSurnamesWithoutInventingPeople() {
        val bach = "【版本挑选】巴赫全集 Vol.3 Part.5——键盘作品：奏鸣曲、协奏曲、变奏曲和其他 (BWV963-994)"
        val fischer = "埃德温·费雪演奏贝多芬 Edwin Fischer plays Beethoven"
        val engine = RecognitionEngine(bootstrapFixture())
        val cases = mapOf(
            "BWV965 Sonata (Sokolov)" to "Sokolov",
            "BWV968 Adagio (Tureck)" to "Tureck",
            "BWV980 Concerto No.9 (Katsaris)" to "Katsaris",
            "BWV989 Aria variata (Feinberg)" to "Feinberg",
            "BWV992 Capriccio (Solchany)" to "Solchany",
            "Piano Concerto No. 4 (Fistoulari)" to "Fistoulari",
            "Piano Concerto No. 4 In G, Op. 58 (Fistoulari) 1949.2.23" to "Fistoulari",
        )
        for ((raw, surname) in cases) {
            val result = engine.recognize(source(raw, if (raw.startsWith("BWV")) bach else fischer))
            val display = ClassicalDisplayNormalizer.normalize(raw, result)
            assertTrue(raw, display.performer.orEmpty().contains(surname))
            assertFalse(display.headline, display.headline.contains("($surname)"))
            assertEquals(raw, display.rawTitle)
            assertTrue(result.performers.none { it.id.startsWith("title:") })
        }
        assertNull(ClassicalDisplayNormalizer.normalize("BWV965 Sonata (Live)").performer)
        assertNull(ClassicalDisplayNormalizer.normalize("Unrelated upload (Feinberg)").performer)
    }

    @Test fun review04ResolvesGermanSubOpusAndKeepsIndividualLieder() {
        val engine = RecognitionEngine(bootstrapFixture())
        val parent = "埃德温·费雪演奏贝多芬 Edwin Fischer plays Beethoven"
        val oldTitle = "纸带 Sonate Nr. 7 D-Dur op. 10, 3 1923(1909?)"
        for (scope in listOf(parent, "")) {
            val result = engine.recognize(source(oldTitle, scope))
            val display = ClassicalDisplayNormalizer.normalize(oldTitle, result)
            assertEquals("local:beethoven-op10sub3", result.works.single().id)
            assertTrue(display.headline, display.headline.contains("Sonata no. 7", true))
            assertEquals("Op. 10 No. 3", display.catalogue)
            assertEquals("1923(1909?)", display.recordingDate)
        }
        val songs = listOf(
            Triple("Neue Liebe, neues Leben Op. 75-2 1954.2.11", "Neue Liebe, neues Leben", "Op. 75 No. 2"),
            Triple("Mit einem gemalten Band, op. 83-3 1954.2.11", "Mit einem gemalten Band", "Op. 83 No. 3"),
        )
        for ((title, name, catalogue) in songs) {
            val result = engine.recognize(source(title, parent))
            assertEquals(name, result.works.single().name)
            val display = ClassicalDisplayNormalizer.normalize(title, result)
            assertEquals(name, display.headline)
            assertEquals(catalogue, display.catalogue)
            assertEquals("1954.2.11", display.recordingDate)
        }
        val commaList = "Brahms Chamber Works (Op. 25, 26, 34)"
        assertEquals("Op. 25, 26, 34", ClassicalDisplayNormalizer.normalize(commaList).catalogue)
    }

    @Test fun doesNotMiscreditWalterLudwigOrGenericPhilharmonicAsBrunoWalterOrPhilharmonia() {
        val engine = RecognitionEngine(bootstrapFixture())
        val mass = PlayableSource(
            id = "bili:mass",
            groupId = "bili:mass",
            partTitle = "【汉斯·施密特-伊塞尔施泰特/NDR】巴赫：B小调弥撒 | 1950 tahra",
            parentTitle = "",
            description = "指挥：Hans Schmidt-Isserstedt\n乐团：北德广播爱乐乐团\nTenor: Walter Ludwig\nBass: Josef Greindl",
        )
        val result = engine.recognize(mass)
        val performerNames = result.performers.map { it.name }
        assertFalse("Unexpected Bruno Walter in $performerNames", performerNames.any { it.contains("Bruno Walter") })
        assertFalse("Unexpected Philharmonia in $performerNames", performerNames.any { it.contains("Philharmonia") })
    }

    @Test fun preservesIndividualPiecesInBrahmsOp116To119Sets() {
        val engine = RecognitionEngine(bootstrapFixture())
        val parent = "【威廉·肯普夫】勃拉姆斯：晚期钢琴小品集 - Brahms: Late Piano Pieces, Op.116-119 - Wilhelm Kempff"
        val cases = listOf(
            Triple("Four Piano Pieces, Op. 119 No. 1, Intermezzo in B Minor", "", "Intermezzo in B Minor" to "Op. 119 No. 1"),
            Triple("No. 2, Intermezzo in E Minor", "Op. 119", "Intermezzo in E Minor" to "Op. 119 No. 2"),
            Triple("No. 4, Rhapsody in E-Flat Major", "Op. 119", "Rhapsody in E-Flat Major" to "Op. 119 No. 4"),
            Triple("Fantasias (Seven Piano Pieces), Op. 116 No. 1, Capriccio in D Minor", "", "Capriccio in D Minor" to "Op. 116 No. 1"),
            Triple("No. 2, Intermezzo in A Minor", "Op. 116", "Intermezzo in A Minor" to "Op. 116 No. 2"),
        )
        for ((partTitle, partCat, expected) in cases) {
            val src = PlayableSource("bili:$partTitle", groupId = "bili:kempff", partTitle = partTitle, parentTitle = parent, partCatalogue = partCat)
            val rec = engine.recognize(src)
            val display = ClassicalDisplayNormalizer.normalize(partTitle, rec)
            assertEquals(partTitle, expected.first, display.headline)
            assertEquals(partTitle, expected.second, display.catalogue)
            assertEquals(partTitle, "Johannes Brahms", display.composer)
        }
    }

    @Test fun doesNotReplaceWorkTitleWithParentheticalArrangementOrCreditArrangerAsPerformer() {
        val engine = RecognitionEngine(bootstrapFixture())
        val handel = PlayableSource(
            id = "yt:hwv434",
            groupId = "yt:hwv434",
            partTitle = "Menuet in G Minor, HWV 434 No. 4 (Arr. Kempff for Piano)",
            parentTitle = "",
        )
        val handelRec = engine.recognize(handel)
        val handelDisplay = ClassicalDisplayNormalizer.normalize(handel.partTitle, handelRec)
        assertTrue(handelDisplay.headline, handelDisplay.headline.contains("Menuet", ignoreCase = true) || handelDisplay.headline.contains("Suite", ignoreCase = true))
        assertFalse(handelDisplay.headline, handelDisplay.headline.startsWith("(Arr."))

        val bach = PlayableSource(
            id = "yt:bwv1031",
            groupId = "yt:bwv1031",
            partTitle = "Flute Sonata no. 2 in E flat major Arr. for Piano by Kempff, BWV 1031",
            parentTitle = "",
        )
        val bachRec = engine.recognize(bach)
        assertFalse(
            "Arranger Kempff should not be credited as performer: ${bachRec.performers}",
            bachRec.performers.any { it.name.contains("Kempff", ignoreCase = true) },
        )
    }

    @Test fun preservesSongCycleTrackTitlesAfterCatalogueNumber() {
        val engine = RecognitionEngine(bootstrapFixture())
        val lied = PlayableSource(
            id = "bili:d957:1",
            groupId = "bili:d957",
            partTitle = "Schwanengesang, D. 957 - 1. Liebesbotschaft",
            parentTitle = "Schubert: Schwanengesang, D. 957 - Dietrich Fischer-Dieskau, Gerald Moore",
        )
        val rec = engine.recognize(lied)
        val display = ClassicalDisplayNormalizer.normalize(lied.partTitle, rec)
        assertEquals("1. Liebesbotschaft", display.headline)
        assertEquals("D. 957", display.catalogue)

        val liedPartOnly = PlayableSource(
            id = "bili:d957:2",
            groupId = "bili:d957",
            partTitle = "Dietrich Fischer-Dieskau - 2. Kriegers Ahnung",
            parentTitle = "Schubert: Schwanengesang, D. 957 - Dietrich Fischer-Dieskau, Gerald Moore",
        )
        val rec2 = engine.recognize(liedPartOnly)
        val display2 = ClassicalDisplayNormalizer.normalize(liedPartOnly.partTitle, rec2)
        assertEquals("2. Kriegers Ahnung", display2.headline)
        assertEquals("D. 957", display2.catalogue)
    }
}
