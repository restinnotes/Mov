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
        index("""
            Johann Sebastian Bach|约翰·塞巴斯蒂安·巴赫|Bach|J. S. Bach|巴赫
            Ludwig van Beethoven|路德维希·范·贝多芬|Beethoven|贝多芬
            Johannes Brahms|约翰内斯·勃拉姆斯|Brahms|勃拉姆斯|布拉姆斯
            Wolfgang Amadeus Mozart|沃尔夫冈·阿马德乌斯·莫扎特|Mozart|莫扎特|莫札特
            Franz Schubert|弗朗茨·舒伯特|Schubert|舒伯特
            Robert Schumann|罗伯特·舒曼|Schumann|舒曼
            Frédéric Chopin|弗雷德里克·肖邦|Chopin|肖邦
            Joseph Haydn|约瑟夫·海顿|Haydn|海顿
            Michael Haydn|米夏埃尔·海顿|J. M. Haydn|J.M.海顿|迈克尔·海顿
            George Frideric Handel|乔治·弗里德里希·亨德尔|Handel|Händel|亨德尔
            Franz Liszt|弗朗茨·李斯特|Liszt|李斯特
            Richard Wagner|理查德·瓦格纳|Wagner|瓦格纳|華格納
            Gustav Mahler|古斯塔夫·马勒|Mahler|马勒
            Claude Debussy|克洛德·德彪西|Debussy|德彪西
            Maurice Ravel|莫里斯·拉威尔|Ravel|拉威尔
            Pyotr Ilyich Tchaikovsky|彼得·伊里奇·柴可夫斯基|Tchaikovsky|柴可夫斯基
            Sergei Rachmaninoff|谢尔盖·拉赫玛尼诺夫|Rachmaninoff|Rachmaninov|拉赫玛尼诺夫
            Jean Sibelius|让·西贝柳斯|Sibelius|西贝柳斯
            Antonio Vivaldi|安东尼奥·维瓦尔第|Vivaldi|维瓦尔第
            Anton Bruckner|安东·布鲁克纳|Bruckner|布鲁克纳
            Antonín Dvořák|安东宁·德沃夏克|Dvořák|德沃夏克
            Edvard Grieg|爱德华·格里格|Grieg|格里格
            Sergei Prokofiev|谢尔盖·普罗科菲耶夫|Prokofiev|普罗科菲耶夫
            Dmitri Shostakovich|德米特里·肖斯塔科维奇|Shostakovich|肖斯塔科维奇
        """.trimIndent()) + people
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
        """(?i)^(Piano Sonata|Violin Sonata|Cello Sonata|Keyboard Concerto|Piano Concerto|Violin Concerto|Cello Concerto|Symphony|String Quartet|Piano Trio|Brandenburg Concerto|English Suite|French Suite)\s*(?:no\.?\s*(\d{1,3}))?(?:\s+in\s+([A-G])(?:\s+(flat|sharp))?\s+(major|minor))?(?:\s+["“]([^"”]+)["”])?$"""
    )
    private val chineseNumberedTitle = Regex(
        """^(?:(升|降)?([A-Ga-g])\s*([大小])调\s*)?(?:第\s*([0-9一二三四五六七八九十百零〇]{1,5})\s*(?:号|首)?)?(钢琴奏鸣曲|小提琴奏鸣曲|大提琴奏鸣曲|键盘协奏曲|钢琴协奏曲|小提琴协奏曲|大提琴协奏曲|交响曲|弦乐四重奏|钢琴三重奏|勃兰登堡协奏曲|英国组曲|法国组曲)(?:\s*[「《“]([^」》”]+)[」》”])?$"""
    )
    private val genres = listOf(
        Name("Piano Sonata", "钢琴奏鸣曲"), Name("Violin Sonata", "小提琴奏鸣曲"),
        Name("Cello Sonata", "大提琴奏鸣曲"), Name("Keyboard Concerto", "键盘协奏曲"),
        Name("Piano Concerto", "钢琴协奏曲"), Name("Violin Concerto", "小提琴协奏曲"),
        Name("Cello Concerto", "大提琴协奏曲"), Name("Symphony", "交响曲"),
        Name("String Quartet", "弦乐四重奏"), Name("Piano Trio", "钢琴三重奏"),
        Name("Brandenburg Concerto", "勃兰登堡协奏曲"), Name("English Suite", "英国组曲"),
        Name("French Suite", "法国组曲"),
    )
    private val nicknames = listOf(Name("Choral", "合唱"), Name("Unfinished", "未完成"),
        Name("Pathétique", "悲怆"), Name("Moonlight", "月光"), Name("Appassionata", "热情"),
        Name("Waldstein", "华尔斯坦"), Name("Hammerklavier", "槌子键琴"),
        Name("Quasi una fantasia", "犹如幻想曲"))
    private val standardTitles = listOf(
        Name("Requiem", "安魂曲"), Name("Requiem in D minor", "D 小调安魂曲"),
        Name("Mass in B minor", "B 小调弥撒"), Name("St Matthew Passion", "马太受难曲"),
        Name("Well-Tempered Clavier", "平均律键盘曲集"), Name("Goldberg Variations", "哥德堡变奏曲"),
        Name("Diabelli Variations", "迪亚贝利变奏曲"), Name("Fantasia in G minor", "G 小调幻想曲"),
        Name("Barcarolle", "船歌"), Name("Ballade", "叙事曲"), Name("Nocturne", "夜曲"),
        Name("Le carnaval des animaux", "动物狂欢节"), Name("Carnaval", "狂欢节")
    )
    private val exactTitles by lazy { standardTitles.associateBy { key(it.en) } + standardTitles.associateBy { key(it.zh) } }
    private val qualifier = Regex("""(?i)\s+(?=(?:\d{1,2}(?:st|nd|rd|th)\s+mvt\.?|mvt\.?|movement|arr\.?|live|现场|紙帶|纸带|广播录音|\([上中下]\)|（[上中下]）)(?:\s|$|[.:：]))""")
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
                val pitch = m.groupValues[3].uppercase(java.util.Locale.ROOT)
                val accidental = when (m.groupValues[4].lowercase(java.util.Locale.ROOT)) {
                    "flat" -> "降"
                    "sharp" -> "升"
                    else -> ""
                }
                val mode = if (m.groupValues[5].equals("major", true)) "大" else "小"
                val nick = m.groupValues[6].ifBlank { null }
                buildString {
                    if (pitch.isNotBlank()) append("$accidental$pitch ${mode}调")
                    if (n != null) append("第${chineseOrdinal(n)}")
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
