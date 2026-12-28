package moe.ouom.neriplayer.core.classical.catalog

import moe.ouom.neriplayer.core.classical.listening.*
import org.junit.Assert.*
import org.junit.Test

class TitleEvidenceGeneralizationTest {
    private val seed = bootstrapFixture()

    private fun title(part: String, parent: String = "", dict: Dictionary = seed) =
        RecognitionEngine(dict).recognize(PlayableSource("post:part", "post", parent, part,
            uploader = "Toscanini"))

    @Test fun mixedRecordingBoxesKeepSpokenTracksSeparate() {
        val box = "富特文格勒录音集 卷三 从威尔第到舒伯特 访谈与讲话"
        val symphony = title("Beethoven: Symphony No. 5 - 1943 / BPO", box)
        assertEquals(ContentKind.PERFORMANCE, symphony.kind)
        assertTrue(symphony.performers.any { it.id == "local:furtwangler" })
        assertEquals(ContentKind.LECTURE, title("Interview with conductor - 1950", box).kind)
        assertEquals(ContentKind.LECTURE, title("On Weber's opera - 1954", box).kind)
        assertEquals(ContentKind.PERFORMANCE, title("全曲演示", "勃拉姆斯第一交响曲（附讲解）").kind)
        assertEquals(ContentKind.LECTURE, title("第一乐章讲解", "勃拉姆斯第一交响曲（附讲解）").kind)
        assertEquals(ContentKind.LECTURE, title("巴赫音乐理论教程").kind)
        assertEquals(ContentKind.NON_CLASSICAL, title("贝多芬交响曲", "历届动画短片").kind)
    }

    @Test fun composerNamesInCreditsAndInTheScoreAreDifferentRoles() {
        val recital = title("Liszt Hungarian Rhapsody No. 2", "【里赫特】钢琴录音集")
        assertEquals("local:liszt", recital.composer?.id)
        assertFalse(recital.performers.any { it.id == "local:liszt" })
        val study = title("【施纳贝尔得意弟子】Lili Kraus 演奏舒伯特钢琴奏鸣曲")
        assertFalse(study.performers.any { it.name.contains("Schnabel") })
        val theme = title("贝多芬 - 迪亚贝利主题变奏曲 Op. 120")
        assertEquals("wd:Q255", theme.composer?.id)
        val genuine = title("Rachmaninoff plays Chopin Piano Sonata")
        assertTrue(genuine.performers.any { it.id == "local:rachmaninoff" })
    }

    @Test fun aRealParentHelpsButUploaderOrAnUnscopedComposerListDoesNot() {
        assertTrue(title("Symphony No. 3").works.isEmpty())
        val sourced = title("Symphony No. 3", "【Pristine】Furtwangler 富特文格勒指挥勃拉姆斯交响曲集 Brahms Symphony")
        assertEquals("local:brahms-op90", sourced.works.single().id)
        assertEquals(listOf("local:furtwangler"), sourced.performers.map { it.id })
        val many = title("Symphony No.3", "全集：Brahms & Sibelius")
        assertTrue(many.works.isEmpty())
        assertTrue(many.composers.isEmpty())
        assertTrue(title("Brahms & Sibelius, Symphony No.3").works.isEmpty())
        assertTrue(title("Piano Sonata No. 31 in C major, Op. 110").works.isEmpty())
        assertTrue(title("Mozart: BWV1052").works.isEmpty())
    }

    @Test fun composerAndFormMustNotMaskTheWorkOrInventAnEnsemble() {
        // The full dictionary adds ensemble aliases absent from the bootstrap fixture.
        val expanded = object : Dictionary by seed {
            private val names = setOf("贝多芬弦乐四重奏", "贝多芬四重奏", "beethovenquartet", "beethovenstringquartet")
            override fun possible(key: String) = key in names || seed.possible(key)
            override fun alias(key: String) =
                if (key in names) listOf(AliasRef("ensemble", "performer")) else seed.alias(key)
            override fun performer(id: String) =
                if (id == "ensemble") Performer(id, "Beethoven Quartet", setOf("ensemble")) else seed.performer(id)
        }
        val part = "No.14 in C-sharp Minor, Op.131"
        for (result in listOf(
            title(part, "【维格四重奏 | Valois 1973-74】贝多芬弦乐四重奏全集 - Beethoven String Quartets - Quatuor Végh", expanded),
            title(part, "【维格四重奏】貝多芬弦樂四重奏全集", expanded),
            title("Végh Quartet – Beethoven String Quartet No. 14, Op. 131", dict = expanded),
            title("维格四重奏演奏贝多芬四重奏", dict = expanded),
            title("Végh Quartet – Beethoven Quartet", dict = expanded),
        )) {
            assertEquals("wd:Q255", result.composer?.id)
            assertEquals(listOf("local:vegh-quartet"), result.performers.map { it.id })
        }
        val real = title("Beethoven Quartet plays Shostakovich String Quartet No. 8", dict = expanded)
        assertEquals(listOf("ensemble"), real.performers.map { it.id })
        val credited = RecognitionEngine(expanded).recognize(
            PlayableSource("1", "1", "", "Beethoven String Quartet No. 14", artistCredit = "Beethoven Quartet")
        )
        assertEquals(listOf("ensemble"), credited.performers.map { it.id })
    }

    @Test fun multipleWorksCanAgreeOnComposerWithoutChoosingAnEdition() {
        val expanded = object : Dictionary by seed {
            override fun possible(key: String) = key == "fixturecollection" || seed.possible(key)
            override fun alias(key: String) = if (key == "fixturecollection")
                listOf(AliasRef("edition1", "work"), AliasRef("edition2", "work")) else seed.alias(key)
            override fun work(id: String) = if (id.startsWith("edition"))
                Work(id, "Fixture Collection", "local:bach", "keyboard") else seed.work(id)
        }
        val recognized = title("Fixture Collection", dict = expanded)
        assertEquals("local:bach", recognized.composer?.id)
        assertTrue(recognized.works.isEmpty())
    }

    @Test fun creditRolesFollowThePrintedWorkAndPerformanceContext() {
        val liszt = title("李斯特｜旅行岁月 · 瑞士 S. 160｜1923", "【曲谱同步】科尔托全集 德奥作曲家")
        assertEquals("local:liszt", liszt.composer?.id)
        assertEquals(listOf("local:cortot"), liszt.performers.map { it.id })
        val bach = title("Willem Mengelberg- BWV244")
        assertEquals("local:bach", bach.composer?.id)
        assertEquals(listOf("local:mengelberg"), bach.performers.map { it.id })
        assertEquals("local:haydn", title("Haydn Sonata No.50 [Scriabin Museum Live]").composer?.id)
        assertTrue(title("梅纽因的老师 指挥巴赫 b小调弥撒").performers.isEmpty())
        assertEquals(listOf("local:gieseking"), title("瓦尔特・吉泽金 演奏 斯克里亚宾前奏曲").performers.map { it.id })
        assertTrue(title("贝多芬第九交响曲 未注明城市爱乐乐团").performers.isEmpty())
    }

    @Test fun cataloguesKeepSubdivisionsAndUncertainty() {
        assertEquals("local:beethoven-op21", title("Beethoven Op.21").works.single().id)
        for (text in listOf("Beethoven Op.2 / 1", "Beethoven Op. 2 No. 1")) {
            assertEquals(text, "local:beethoven-op2sub1", title(text).works.single().id)
        }
        assertTrue(title("Beethoven Op.18").works.isEmpty())
        val onlyOne = object : Dictionary by seed {
            override fun alias(key: String): List<AliasRef> =
                if (key == CatalogKeys.normalize("wd:Q255|Op2")) seed.alias(key).take(1) else seed.alias(key)
        }
        assertTrue(title("Beethoven Op.2", dict = onlyOne).works.isEmpty())
        assertTrue(title("Op.110").works.isEmpty())
    }

    @Test fun previouslyUnknownWorksDependOnPrintedComposerAndNumberRatherThanPresetTitles() {
        val id = "fixture:composer"
        val key = "fixturecomposer"
        val injected = object : Dictionary by seed {
            override fun possible(key: String) = key == "fixturecomposer" || seed.possible(key)
            override fun alias(key: String) = if (key == "fixturecomposer") listOf(AliasRef(id,"composer")) else seed.alias(key)
            override fun composer(id: String) = if (id == "fixture:composer") Composer(id, "Fixture Composer") else seed.composer(id)
        }
        fun w(s: String) = title(s, dict = injected).works
        val en = w("Fixture Composer Symphony n. 6").single()
        assertEquals(id, en.composerId)
        assertTrue(en.id.startsWith("title:"))
        assertEquals(en.id, w("Fixture Composer 第六交響曲").single().id)
        assertEquals("Op. 57 No. 2", w("Fixture Composer Op.57 No.2").single().catalogue)
        assertTrue(w("Fixture Composer 交響曲").isEmpty())
        assertTrue(w("Symphony No. 6").isEmpty())
        assertFalse(seed.possible(key) && seed.alias(key).isNotEmpty())
    }

    @Test fun corroboratedCollectionAndExplicitlyNamedSoloPerformerAreNotUniversalShortcuts() {
        assertEquals(4, title("夜曲十首（Op. 9/15/27/55）").works.size)
        assertTrue(title("夜曲八首（Op. 9/15/27/55）").works.isEmpty())
        assertTrue(title("夜曲四首 Op.9").works.isEmpty())
        assertTrue(title("夜曲十首（Op. 9/15/27/55）Beethoven").composers.none { it.id == "wd:Q1268" })
        assertTrue(title("BWV806 English Suite No.1 (A. Vedernikov)").performers.any { it.id == "local:vedernikov" })
        val nonSolo = title("Bach Brandenburg Concerto No. 5 (A. Vedernikov) BWV1050")
        assertFalse(nonSolo.performers.any { "vedernikov" in it.id })
        assertFalse(title("Bach BWV 806, conductor A. Vedernikov").performers.any { "vedernikov" in it.id })
    }

    @Test fun homonymousComposerAliasIsNotTwoConfirmedComposers() {
        val collision = object : Dictionary by seed {
            override fun possible(key: String) = key == "samecomposer" || seed.possible(key)
            override fun alias(key: String) = if (key == "samecomposer")
                listOf(AliasRef("wd:Q255", "composer"), AliasRef("local:sibelius", "composer")) else seed.alias(key)
        }
        val r = title("Same Composer Symphony No. 3", dict = collision)
        assertTrue(r.composers.isEmpty())
        assertTrue(r.works.isEmpty())
    }

    @Test fun multiComposerProgramPersistsWithoutDoublingMeasuredTime() {
        val r = title("【萨洛宁】西贝柳斯：第五交响曲，格里格：钢琴协奏曲（奥特）【巴伐利亚广播交响乐团】2015")
        assertEquals(setOf("local:sibelius","local:grieg"),r.composers.map { it.id }.toSet())
        assertNull(r.composer)
        val backing = mutableMapOf<Pair<String,String>,ByteArray>()
        val kv = object : BytesKv {
            override fun read(namespace: String, key: String) = backing[namespace to key]
            override fun write(namespace: String, key: String, value: ByteArray) { backing[namespace to key] = value }
        }
        RecognitionIndex(kv).put(r,"v")
        val cached = requireNotNull(RecognitionIndex(kv).find(r.source,"v"))
        assertEquals(r,cached)
        val src = listOf(SourceMeasure(r.source.id,r.source.partTitle,60_000,2))
        val rows = classicalListeningRows(src, mapOf(r.source.id to cached), ListeningDimension.COMPOSER)
        assertEquals(60_000L, rows.sumOf { it.ms })
        assertEquals(2L, rows.sumOf { it.plays })
        assertTrue(rows.single().label!!.contains(" / "))
        val works = classicalListeningRows(src, mapOf(r.source.id to cached), ListeningDimension.WORK)
        assertEquals(Unlabelled.MULTIPLE_WORKS,works.single().unlabelled)
        assertEquals(60_000L,works.single().ms)
    }

    @Test fun realDeviceGapsRecognizePerformersWorksUnderscoresAndLectures() {
        val klempererRequiem = title("【Hi-Res 24bit/96kHz】传世经典：奥托·克伦佩勒指挥《勃拉姆斯：德意志安魂曲》(1961首发/2023纪念大师逝世50周年重制发行)")
        assertEquals("wd:Q7294", klempererRequiem.composer?.id)
        assertEquals(listOf("local:brahms-op45"), klempererRequiem.works.map { it.id })
        assertTrue(klempererRequiem.performers.any { it.id == "local:klemperer" })

        val chaconne = title("Bach_Chaconne_Gerhard_Taschner_1943")
        assertEquals("local:bach", chaconne.composer?.id)
        assertEquals(listOf("local:bach-bwv1004"), chaconne.works.map { it.id })
        assertTrue(chaconne.performers.any { it.id == "local:taschner" })

        val cutner = title("cutner brahms piano concerto 1")
        assertEquals("wd:Q7294", cutner.composer?.id)
        assertEquals(listOf("local:brahms-op15"), cutner.works.map { it.id })
        assertTrue(cutner.performers.any { it.id == "local:solomon" })

        val sonata30 = title("Beethoven Sonatas n.30 1952.6.18")
        assertEquals("wd:Q255", sonata30.composer?.id)
        assertEquals(listOf("local:beethoven-op109"), sonata30.works.map { it.id })

        val sonata23 = title("08 Beethoven Piano Sonata 23 - 3rd Mvt. - Allegro Ma Non Troppo - Presto")
        assertEquals(listOf("local:beethoven-op57"), sonata23.works.map { it.id })

        val sym1 = title("no.1(Brahms)- II. Andante Sostenuto -Sym no.1(Brahms,Concertgebouw,1940.10.13)")
        assertEquals("wd:Q7294", sym1.composer?.id)
        assertEquals(listOf("local:brahms-op68"), sym1.works.map { it.id })
        assertTrue(sym1.performers.any { it.id == "local:concertgebouw" })

        val dieskau = title("Dietrich Fischer-Dieskau sings Schubert 'Schwanengesang'")
        assertEquals("local:schubert", dieskau.composer?.id)
        assertEquals(listOf("local:schubert-d957"), dieskau.works.map { it.id })
        assertTrue(dieskau.performers.any { it.id == "local:fischer-dieskau" })

        val meng = title("【Willem Mengelberg】马勒 - 旅行者之歌")
        assertEquals("local:mahler", meng.composer?.id)
        assertEquals(listOf("local:mahler-fahrenden"), meng.works.map { it.id })
        assertTrue(meng.performers.any { it.id == "local:mengelberg" })

        val busch = title("【Fritz Busch】理查·施特劳斯 最后四首歌")
        assertEquals("local:strauss-r", busch.composer?.id)
        assertEquals(listOf("local:strauss-r-four-last-songs"), busch.works.map { it.id })
        assertTrue(busch.performers.any { it.id == "local:fritz-busch" })

        val wagner = title("黄昏Artur Bodanzky Götterdämmerung(R.11-01-1936live)")
        assertEquals("local:wagner", wagner.composer?.id)
        assertEquals(listOf("local:wagner-gotterdammerung"), wagner.works.map { it.id })
        assertTrue(wagner.performers.any { it.id == "local:bodanzky" })

        val vegh = title("【神】维格四重奏 莫扎特弦乐四重奏K.387 421 458")
        assertTrue(vegh.performers.any { it.id == "local:vegh-quartet" })

        val maazel = title("Lorin Maazel指挥西贝柳斯第五交响曲，贝多芬，巴托克和拉威尔（1971）")
        assertTrue(maazel.performers.any { it.id == "local:lorin-maazel" })

        val bei9 = title("【贝九200版】克伦佩勒指挥爱乐乐团（1957.11.15现场）")
        assertEquals("wd:Q255", bei9.composer?.id)
        assertEquals(listOf("local:beethoven-op125"), bei9.works.map { it.id })
        assertTrue(bei9.performers.any { it.id == "local:klemperer" })
        assertTrue(bei9.performers.any { it.id == "local:philharmonia" })

        val bwv1043WithOtherParent = title(
            "Concerto for Two Violins in D Minor Double Concerto, BWV 1043",
            parent = "Oistrakh plays Vivaldi & Mozart",
        )
        assertEquals(listOf("local:bach-bwv1043"), bwv1043WithOtherParent.works.map { it.id })

        assertEquals(ContentKind.LECTURE, title("希蒙·哥德堡 小提琴大师课 Open Lesson with Szymon Goldberg").kind)
        assertEquals(ContentKind.LECTURE, title("【版本推荐】马勒全交响曲最佳版本之选！（看简介喵）").kind)
    }
}
