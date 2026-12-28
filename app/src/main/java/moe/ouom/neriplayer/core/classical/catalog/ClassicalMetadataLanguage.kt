package moe.ouom.neriplayer.core.classical.catalog

/** A display preference, independent of system/app locale and source metadata. */
enum class ClassicalMetadataLanguage(val storageValue: String) {
    ENGLISH("en"),
    CHINESE("zh");

    companion object {
        fun fromStorage(value: String?): ClassicalMetadataLanguage =
            entries.firstOrNull { it.storageValue == value } ?: ENGLISH
    }
}

internal object ClassicalMetadataTranslation {
    private fun key(text: String) = CatalogKeys.normalize(text)
    private data class Name(val en: String, val zh: String) {
        fun inLanguage(language: ClassicalMetadataLanguage) =
            if (language == ClassicalMetadataLanguage.CHINESE) zh else en
    }

    private val composers by lazy {
        people + index("""
            Johann Sebastian Bach|约翰·塞巴斯蒂安·巴赫|Bach|J. S. Bach|巴赫
            Ludwig van Beethoven|路德维希·范·贝多芬|Beethoven|贝多芬
            Johannes Brahms|约翰内斯·勃拉姆斯|Brahms|勃拉姆斯|布拉姆斯
            Wolfgang Amadeus Mozart|沃尔夫冈·阿马德乌斯·莫扎特|Mozart|莫扎特|莫札特
            Franz Schubert|弗朗茨·舒伯特|Schubert|舒伯特
            Robert Schumann|罗伯特·舒曼|Schumann|舒曼
            Frédéric Chopin|弗雷德里克·肖邦|Chopin|肖邦
            Joseph Haydn|约瑟夫·海顿|Haydn|海顿|約瑟夫·海頓
            Michael Haydn|米夏埃尔·海顿|J. M. Haydn|J.M.海顿|迈克尔·海顿
            George Frideric Handel|乔治·弗里德里希·亨德尔|Handel|Händel|亨德尔
            Franz Liszt|弗朗茨·李斯特|Liszt|李斯特
            Richard Wagner|理查德·瓦格纳|Wagner|瓦格纳|華格納|理查·華格納
            Gustav Mahler|古斯塔夫·马勒|Mahler|马勒|古斯塔夫·馬勒
            Claude Debussy|克洛德·德彪西|Debussy|德彪西
            Maurice Ravel|莫里斯·拉威尔|Ravel|拉威尔|莫里斯·拉威爾
            Pyotr Ilyich Tchaikovsky|彼得·伊里奇·柴可夫斯基|Tchaikovsky|柴可夫斯基
            Sergei Rachmaninoff|谢尔盖·拉赫玛尼诺夫|Rachmaninoff|Rachmaninov|拉赫玛尼诺夫
            Jean Sibelius|让·西贝柳斯|Sibelius|西贝柳斯
            Antonio Vivaldi|安东尼奥·维瓦尔第|Vivaldi|维瓦尔第
            Anton Bruckner|安东·布鲁克纳|Bruckner|布鲁克纳
            Antonín Dvořák|安东宁·德沃夏克|Dvořák|德沃夏克
            Edvard Grieg|爱德华·格里格|Grieg|格里格|愛德華·葛利格
            Sergei Prokofiev|谢尔盖·普罗科菲耶夫|Prokofiev|普罗科菲耶夫
            Dmitri Shostakovich|德米特里·肖斯塔科维奇|Shostakovich|肖斯塔科维奇
            Percy Grainger|帕西·格兰杰|Grainger|珀西·格兰杰|格兰杰|帕西葛人杰
        """.trimIndent())
    }

    private val people by lazy { index(classicalMetadataPeople) }

    private fun index(table: String): Map<String, Name> {
        val candidates = mutableMapOf<String, MutableSet<Name>>()
        table.lineSequence().filter(String::isNotBlank).forEach { line ->
            val names = line.split('|')
            val display = Name(names[0], names[1])
            names.forEach { candidates.getOrPut(key(it)) { mutableSetOf() } += display }
        }
        // Shared aliases are never translated without a unique identity.
        return candidates.mapNotNull { (id, names) -> names.singleOrNull()?.let { id to it } }.toMap()
    }

    private val numberedTitle = Regex(
        """(?i)^(Piano Sonata|Violin Sonata|Cello Sonata|Keyboard Concerto|Piano Concerto|Violin Concerto|Cello Concerto|Symphonic Piano Concerto|Solo Concerto|Symphony|String Quartet|Piano Trio|Brandenburg Concerto|English Suite|French Suite|Prelude and Fugue|Prelude & Fugue|Toccata and Fugue|Toccata & Fugue|Fantasia and Fugue|Fantasia & Fugue|French Overture|Partita|Sonata|Suite|Concerto|Ballade|Scherzo|Impromptu|Nocturne|Waltz|Mazurka|Polonaise|Etude|Rhapsody|Intermezzo|Capriccio|Fantasia|Toccata|Prelude|Fugue|Overture|Allemande)(?:\s+no\.?\s*(\d{1,3}))?(?:\s+for\s+Solo\s+(Violin|Cello|Piano|Keyboard))?(?:\s+in\s+([A-G])(?:\s*[- ]\s*(flat|sharp))?\s+(major|minor))?(?:\s+["“]([^"”]+)["”])?$"""
    )
    private val chineseNumberedTitle = Regex(
        """^(?:(升|降)?([A-Ga-g])\s*([大小])调\s*)?(?:第\s*([0-9一二三四五六七八九十百零〇]{1,5})\s*(?:号|首)?)?(钢琴奏鸣曲|小提琴奏鸣曲|大提琴奏鸣曲|键盘协奏曲|钢琴协奏曲|小提琴协奏曲|大提琴协奏曲|交响钢琴协奏曲|独奏协奏曲|交响曲|弦乐四重奏|钢琴三重奏|勃兰登堡协奏曲|英国组曲|法国组曲|前奏曲与赋格|托卡塔与赋格|幻想曲与赋格|法国序曲|帕蒂塔|奏鸣曲|组曲|协奏曲|叙事曲|谐谑曲|即兴曲|夜曲|圆舞曲|玛祖卡|波兰舞曲|练习曲|狂想曲|间奏曲|随想曲|幻想曲|托卡塔|前奏曲|赋格|序曲|阿勒曼德舞曲)(?:\s*[「《“]([^」》”]+)[」》”])?$"""
    )
    private val genres = listOf(
        Name("Piano Sonata", "钢琴奏鸣曲"), Name("Violin Sonata", "小提琴奏鸣曲"),
        Name("Cello Sonata", "大提琴奏鸣曲"), Name("Keyboard Concerto", "键盘协奏曲"),
        Name("Piano Concerto", "钢琴协奏曲"), Name("Violin Concerto", "小提琴协奏曲"),
        Name("Cello Concerto", "大提琴协奏曲"), Name("Symphonic Piano Concerto", "交响钢琴协奏曲"),
        Name("Solo Concerto", "独奏协奏曲"), Name("Symphony", "交响曲"),
        Name("String Quartet", "弦乐四重奏"), Name("Piano Trio", "钢琴三重奏"),
        Name("Brandenburg Concerto", "勃兰登堡协奏曲"), Name("English Suite", "英国组曲"),
        Name("French Suite", "法国组曲"), Name("Prelude and Fugue", "前奏曲与赋格"),
        Name("Prelude & Fugue", "前奏曲与赋格"), Name("Toccata and Fugue", "托卡塔与赋格"),
        Name("Toccata & Fugue", "托卡塔与赋格"), Name("Fantasia and Fugue", "幻想曲与赋格"),
        Name("Fantasia & Fugue", "幻想曲与赋格"), Name("French Overture", "法国序曲"),
        Name("Partita", "帕蒂塔"), Name("Sonata", "奏鸣曲"), Name("Suite", "组曲"),
        Name("Concerto", "协奏曲"), Name("Ballade", "叙事曲"), Name("Scherzo", "谐谑曲"),
        Name("Impromptu", "即兴曲"), Name("Nocturne", "夜曲"), Name("Waltz", "圆舞曲"),
        Name("Mazurka", "玛祖卡"), Name("Polonaise", "波兰舞曲"), Name("Etude", "练习曲"),
        Name("Rhapsody", "狂想曲"), Name("Intermezzo", "间奏曲"), Name("Capriccio", "随想曲"),
        Name("Fantasia", "幻想曲"), Name("Toccata", "托卡塔"), Name("Prelude", "前奏曲"),
        Name("Fugue", "赋格"), Name("Overture", "序曲"), Name("Allemande", "阿勒曼德舞曲"),
    )
    private val nicknames = listOf(
        Name("Choral", "合唱"), Name("Unfinished", "未完成"),
        Name("Pathétique", "悲怆"), Name("Moonlight", "月光"), Name("Appassionata", "热情"),
        Name("Waldstein", "华尔斯坦"), Name("Hammerklavier", "槌子键琴"),
        Name("Quasi una fantasia", "犹如幻想曲"), Name("Dorian", "多利亚"),
        Name("Great", "大"), Name("St. Anne's", "圣安妮"), Name("St. Anne", "圣安妮"),
        Name("Wedge", "楔形"), Name("Cathedral", "大教堂"), Name("Emperor", "皇帝"),
        Name("Eroica", "英雄"), Name("Pastoral", "田园"), Name("Fate", "命运"),
        Name("New World", "自新大陆"), Name("Italian", "意大利"), Name("Scottish", "苏格兰"),
        Name("Trout", "鳟鱼"), Name("Death and the Maiden", "死神与少女"),
        Name("Spring", "春天"), Name("Kreutzer", "克罗采"), Name("Tempest", "暴风雨"),
        Name("Les Adieux", "告别"), Name("Funeral March", "葬礼进行曲"),
    )
    private val standardTitles = listOf(
        Name("Requiem", "安魂曲"), Name("Requiem in D minor", "D 小调安魂曲"),
        Name("Ein deutsches Requiem", "德意志安魂曲"), Name("A German Requiem", "德意志安魂曲"),
        Name("Mass in B minor", "B 小调弥撒"), Name("Missa Solemnis", "庄严弥撒"),
        Name("St Matthew Passion", "马太受难曲"), Name("Passion According to St. Matthew", "马太受难曲"),
        Name("St. Matthew Passion", "马太受难曲"), Name("Matthäus-Passion", "马太受难曲"),
        Name("St John Passion", "约翰受难曲"), Name("Passion According to St. John", "约翰受难曲"),
        Name("St. John Passion", "约翰受难曲"), Name("Johannes-Passion", "约翰受难曲"),
        Name("Christmas Oratorio", "圣诞清唱剧"),
        Name("Well-Tempered Clavier", "平均律键盘曲集"), Name("The Well-Tempered Clavier", "平均律键盘曲集"),
        Name("Goldberg Variations", "哥德堡变奏曲"), Name("Diabelli Variations", "迪亚贝利变奏曲"),
        Name("The Musical Offering", "音乐的奉献"), Name("Musical Offering", "音乐的奉献"),
        Name("The Art of Fugue", "赋格的艺术"), Name("Art of Fugue", "赋格的艺术"),
        Name("Fantasia in G minor", "G 小调幻想曲"),
        Name("Barcarolle", "船歌"), Name("Ballade", "叙事曲"), Name("Nocturne", "夜曲"),
        Name("Le carnaval des animaux", "动物狂欢节"), Name("Carnaval", "狂欢节"),
        Name("Études symphoniques", "交响练习曲"), Name("Etudes symphoniques", "交响练习曲"),
        Name("Symphonic Etudes", "交响练习曲"), Name("Kinderszenen", "童年情景"),
        Name("Kreisleriana", "克莱斯勒偶记"), Name("Davidsbündlertänze", "大卫同盟舞曲"),
        Name("Fantasiestücke", "幻想曲集"), Name("Schwanengesang", "天鹅之歌"),
        Name("Winterreise", "冬之旅"), Name("Die schöne Müllerin", "美丽的磨坊女"),
        Name("Dichterliebe", "诗人之恋"), Name("Frauenliebe und -leben", "女人的爱与生活"),
        Name("Variations sérieuses", "庄严变奏曲"), Name("Variations sérieuses in D minor", "D 小调庄严变奏曲"),
        Name("Variations on a Theme by Haydn", "海顿主题变奏曲"),
        Name("Das Lied von der Erde", "大地之歌"),
        Name("Der Ring des Nibelungen", "尼伯龙根的指环"), Name("Das Rheingold", "莱茵的黄金"),
        Name("Die Walküre", "女武神"), Name("Siegfried", "齐格弗里德"),
        Name("Götterdämmerung", "诸神的黄昏"), Name("Tristan und Isolde", "特里斯坦与伊索尔德"),
        Name("Parsifal", "帕西法尔"), Name("Die Meistersinger von Nürnberg", "纽伦堡的名歌手"),
        Name("Lohengrin", "罗恩格林"), Name("Tannhäuser", "唐豪瑟"),
        Name("Der fliegende Holländer", "漂泊的荷兰人"),
        Name("Country Gardens", "乡村花园"), Name("Shepherd's Hey", "牧羊人的嘿"),
        Name("Preludes", "前奏曲集"), Name("Etudes", "练习曲集"), Name("Waltzes", "圆舞曲集"),
        Name("Mazurkas", "玛祖卡舞曲集"), Name("Nocturnes", "夜曲集"),
        Name("Impromptus", "即兴曲集"), Name("Ballades", "叙事曲集"), Name("Scherzos", "谐谑曲集"),
        Name("Minuet", "小步舞曲"),
    )
    private val exactTitles by lazy {
        buildMap {
            for (item in standardTitles) {
                putIfAbsent(key(item.en), item)
                putIfAbsent(key(item.zh), item)
            }
        }
    }
    private val qualifier = Regex("""(?i)\s+(?=·\s|(?:\d{1,2}(?:st|nd|rd|th)\s+mvt\.?|mvt\.?|movement|arr\.?|live|现场|紙帶|纸带|广播录音|\([上中下]\)|（[上中下]）)(?:\s|$|[.:：]))""")
    private val performerSeparator = Regex("""[,，、]\s*|\s+[/／·]\s+""")
    private val role = Regex("""(?i)\s*(?:指[挥揮]|[弹彈]奏|演[奏唱]|\s+conducting|\s+conductor)$""")

    fun apply(fields: ClassicalDisplayFields, language: ClassicalMetadataLanguage?): ClassicalDisplayFields {
        if (language == null || !fields.isNormalized) return fields
        val work = fields.headline.let { name ->
            val split = qualifier.find(name)
            if (split == null) title(name, language)
            else title(name.substring(0, split.range.first), language) + name.substring(split.range.first)
        }
        return fields.copy(
            headline = work,
            composer = fields.composer?.let { composers[key(it)]?.inLanguage(language) ?: it },
            performer = fields.performer?.let { credit ->
                // Replace bounded complete names, not substrings of a different name; preserve separators
                // and roles verbatim, regardless of language. No lookup is ever done on the uploader.
                if (!performerSeparator.containsMatchIn(credit)) localizeCredit(credit, language)
                else buildString {
                    var start = 0
                    performerSeparator.findAll(credit).forEach { split ->
                        append(localizeCredit(credit.substring(start, split.range.first), language))
                        append(split.value)
                        start = split.range.last + 1
                    }
                    append(localizeCredit(credit.substring(start), language))
                }
            }
        )
    }

    private fun localizeCredit(value: String, language: ClassicalMetadataLanguage): String {
        val suffix = role.find(value)
        val bare = if (suffix == null) value else value.substring(0, suffix.range.first)
        val translation = people[key(bare)] ?: return value
        return translation.inLanguage(language) + suffix?.value.orEmpty()
    }

    private fun title(value: String, language: ClassicalMetadataLanguage): String {
        exactTitles[key(value)]?.let { return it.inLanguage(language) }
        return when (language) {
            ClassicalMetadataLanguage.CHINESE -> {
                val m = numberedTitle.matchEntire(value) ?: return value
                val genre = genres.firstOrNull { key(it.en) == key(m.groupValues[1]) } ?: return value
                val n = m.groupValues[2].toIntOrNull()
                val soloInst = when (m.groupValues[3].lowercase(java.util.Locale.ROOT)) {
                    "violin" -> "无伴奏小提琴"
                    "cello" -> "无伴奏大提琴"
                    "piano" -> "钢琴独奏"
                    "keyboard" -> "键盘独奏"
                    else -> ""
                }
                val pitch = m.groupValues[4].uppercase(java.util.Locale.ROOT)
                val accidental = when (m.groupValues[5].lowercase(java.util.Locale.ROOT)) {
                    "flat" -> "降"
                    "sharp" -> "升"
                    else -> ""
                }
                val mode = if (m.groupValues[6].equals("major", true)) "大" else "小"
                val nick = m.groupValues[7].ifBlank { null }
                buildString {
                    if (pitch.isNotBlank()) append("$accidental$pitch ${mode}调")
                    if (n != null) append("第${chineseOrdinal(n)}")
                    if (soloInst.isNotBlank()) append(soloInst)
                    append(genre.zh)
                    if (nick != null) append("「${nicknames.firstOrNull { key(it.en) == key(nick) }?.zh ?: nick}」")
                }
            }
            ClassicalMetadataLanguage.ENGLISH -> {
                val m = chineseNumberedTitle.matchEntire(value) ?: return value
                val genre = genres.firstOrNull { key(it.zh) == key(m.groupValues[5]) } ?: return value
                val ordinal = m.groupValues[4]
                val number = if (ordinal.isBlank()) null else arabicOrdinal(ordinal) ?: return value
                val englishAccidental = when (m.groupValues[1]) {
                    "降" -> " flat"
                    "升" -> " sharp"
                    else -> ""
                }
                val pitch = m.groupValues[2].uppercase(java.util.Locale.ROOT)
                val mode = if (m.groupValues[3] == "大") "major" else "minor"
                val nick = m.groupValues[6].ifBlank { null }
                buildString {
                    append(genre.en)
                    if (number != null) append(" No. $number")
                    if (pitch.isNotBlank()) append(" in $pitch$englishAccidental $mode")
                    if (nick != null) append(" “${nicknames.firstOrNull { key(it.zh) == key(nick) }?.en ?: nick}”")
                }
            }
        }
    }

    private const val chineseDigits = "零一二三四五六七八九"
    private fun chineseOrdinal(number: Int): String = when (number) {
        in 1..9 -> chineseDigits[number].toString()
        in 10..99 -> buildString {
            if (number >= 20) append(chineseDigits[number / 10])
            append('十')
            if (number % 10 > 0) append(chineseDigits[number % 10])
        }
        else -> number.toString()
    }

    private fun arabicOrdinal(raw: String): Int? {
        raw.toIntOrNull()?.let { return it.takeIf { it in 1..999 } }
        // Parse only the same unambiguous set the formatter emits.
        return (1..99).firstOrNull { chineseOrdinal(it) == raw }
    }
}
