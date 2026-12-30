package moe.ouom.neriplayer.core.classical.catalog

import java.text.Normalizer
import java.util.Locale

enum class ClassicalSearchPlatform {
    BILIBILI,
    NETEASE,
    YOUTUBE,
    QQ,
}

data class ClassicalSearchPlan(
    val original: String,
    val isClassical: Boolean,
    val allVariants: List<String>,
    val byPlatform: Map<ClassicalSearchPlatform, List<String>>,
    val relevanceKeys: List<String>,
    val composerKeys: List<String>,
    val workKeys: List<String>,
    val performerKeys: List<String>,
) {
    fun queriesFor(platform: ClassicalSearchPlatform): List<String> =
        byPlatform[platform] ?: listOfNotNull(original.takeIf(String::isNotBlank))
}

/**
 * Multilingual Classical Query Canonicalizer & Platform-Aware Expansion Engine.
 * Exact architectural mirror of Desktop `classicalSearch.ts`:
 * - Maps shorthand ("贝九"/"拉三"/"马九"/"肖五"/"勃小协"), catalogue numbers ("舒曼op13"/"巴赫bwv1004"/"海顿 hob xvi 52"),
 *   numbered genres & keys ("贝多芬 第9交响曲"/"李斯特 b小调奏鸣曲"), foreign/Chinese titles, and performer combos
 *   ("富特文格勒 贝九"/"肯普夫 舒曼op13") into a cohesive, concise, composer-scoped query bundle.
 * - Uses the full offline SQLite `Dictionary` (25k works / 149k aliases) for O(1) composer+catalogue & genre resolution.
 * - Produces platform-tailored query orderings for Bilibili, NetEase, and YouTube.
 */
object ClassicalSearchExpansion {

    private data class SupplementalWorkSpec(
        val id: String,
        val enName: String,
        val altEnNames: List<String> = emptyList(),
        val zhName: String,
        val catalogue: String? = null,
        val composerTokens: List<String> = emptyList(),
        val uniqueTitle: Boolean = false,
        val aliases: List<String> = emptyList(),
    )

    private data class GenrePair(
        val en: String,
        val zh: String,
        val zhPatterns: List<String>,
        val enPatterns: List<String>,
    )

    private data class ParsedStructuredWork(
        val genre: GenrePair,
        val ordinal: Int?,
        val keyEn: String?,
        val keyZh: String?,
    )

    private data class PersonRecord(
        val id: String,
        val kind: String, // "composer" | "performer"
        val enName: String,
        val zhName: String,
        val enShort: String,
        val zhShort: String,
        val keys: Set<String>,
    )

    private data class WorkRecord(
        val id: String,
        val enName: String,
        val zhName: String,
        val catalogue: String?,
        val composerId: String?,
        val keys: Set<String>,
    )

    private val supplementalWorks = listOf(
        SupplementalWorkSpec(
            id = "sup:schumann-op13",
            enName = "Symphonic Etudes",
            altEnNames = listOf("Etudes symphoniques", "Sinfonische Etuden"),
            zhName = "交响练习曲",
            catalogue = "Op. 13",
            composerTokens = listOf("schumann", "舒曼"),
            uniqueTitle = true,
            aliases = listOf("Études symphoniques", "Etudes symphoniques", "Symphonic Etudes", "Symphonic Studies", "Sinfonische Etüden", "Sinfonische Etuden", "交响练习曲", "交響練習曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:schumann-op17",
            enName = "Fantasie in C major",
            altEnNames = listOf("Fantasy in C"),
            zhName = "C大调幻想曲",
            catalogue = "Op. 17",
            composerTokens = listOf("schumann", "舒曼"),
            aliases = listOf("Fantasie in C major", "Fantasy in C", "C大调幻想曲", "幻想曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:schumann-op15",
            enName = "Kinderszenen",
            altEnNames = listOf("Scenes from Childhood"),
            zhName = "童年情景",
            catalogue = "Op. 15",
            composerTokens = listOf("schumann", "舒曼"),
            uniqueTitle = true,
            aliases = listOf("Kinderszenen", "Scenes from Childhood", "童年情景", "梦幻曲", "Träumerei", "Traumerei"),
        ),
        SupplementalWorkSpec(
            id = "sup:schumann-op16",
            enName = "Kreisleriana",
            zhName = "克莱斯勒偶记",
            catalogue = "Op. 16",
            composerTokens = listOf("schumann", "舒曼"),
            uniqueTitle = true,
            aliases = listOf("Kreisleriana", "克莱斯勒偶记"),
        ),
        SupplementalWorkSpec(
            id = "sup:schumann-op18",
            enName = "Arabeske",
            altEnNames = listOf("Arabesque"),
            zhName = "阿拉伯风格曲",
            catalogue = "Op. 18",
            composerTokens = listOf("schumann", "舒曼"),
            aliases = listOf("Arabeske", "Arabesque", "阿拉伯风格曲", "阿拉伯风"),
        ),
        SupplementalWorkSpec(
            id = "sup:schumann-op9",
            enName = "Carnaval",
            zhName = "狂欢节",
            catalogue = "Op. 9",
            composerTokens = listOf("schumann", "舒曼"),
            aliases = listOf("Carnaval", "狂欢节"),
        ),
        SupplementalWorkSpec(
            id = "sup:schumann-op12",
            enName = "Fantasiestucke",
            altEnNames = listOf("Fantasy Pieces"),
            zhName = "幻想曲集",
            catalogue = "Op. 12",
            composerTokens = listOf("schumann", "舒曼"),
            aliases = listOf("Fantasiestücke", "Fantasiestucke", "Fantasy Pieces", "幻想曲集"),
        ),
        SupplementalWorkSpec(
            id = "sup:schumann-op6",
            enName = "Davidsbundlertanze",
            zhName = "大卫同盟舞曲",
            catalogue = "Op. 6",
            composerTokens = listOf("schumann", "舒曼"),
            uniqueTitle = true,
            aliases = listOf("Davidsbündlertänze", "Davidsbundlertanze", "大卫同盟舞曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:schumann-op48",
            enName = "Dichterliebe",
            zhName = "诗人之恋",
            catalogue = "Op. 48",
            composerTokens = listOf("schumann", "舒曼"),
            uniqueTitle = true,
            aliases = listOf("Dichterliebe", "诗人之恋"),
        ),
        SupplementalWorkSpec(
            id = "sup:schumann-op54",
            enName = "Piano Concerto",
            altEnNames = listOf("Piano Concerto in A minor"),
            zhName = "钢琴协奏曲",
            catalogue = "Op. 54",
            composerTokens = listOf("schumann", "舒曼"),
            aliases = listOf("Piano Concerto", "Piano Concerto in A minor", "钢琴协奏曲", "A小调钢琴协奏曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:bach-bwv232",
            enName = "Mass in B minor",
            altEnNames = listOf("Messe in h-Moll"),
            zhName = "B小调弥撒",
            catalogue = "BWV 232",
            composerTokens = listOf("bach", "巴赫"),
            uniqueTitle = true,
            aliases = listOf("Mass in B minor", "Messe in h-Moll", "Messe h-moll", "B小调弥撒", "B小调弥撒曲", "b小调弥撒"),
        ),
        SupplementalWorkSpec(
            id = "sup:bach-bwv244",
            enName = "St Matthew Passion",
            altEnNames = listOf("Matthaus-Passion"),
            zhName = "马太受难曲",
            catalogue = "BWV 244",
            composerTokens = listOf("bach", "巴赫"),
            uniqueTitle = true,
            aliases = listOf("St Matthew Passion", "St. Matthew Passion", "Matthäus-Passion", "Matthaus-Passion", "马太受难曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:bach-bwv988",
            enName = "Goldberg Variations",
            altEnNames = listOf("Goldberg-Variationen"),
            zhName = "哥德堡变奏曲",
            catalogue = "BWV 988",
            composerTokens = listOf("bach", "巴赫"),
            uniqueTitle = true,
            aliases = listOf("Goldberg Variations", "Goldberg-Variationen", "哥德堡变奏曲", "戈德堡变奏曲", "哥德堡"),
        ),
        SupplementalWorkSpec(
            id = "sup:bach-bwv1004",
            enName = "Partita No. 2",
            altEnNames = listOf("Chaconne"),
            zhName = "恰空",
            catalogue = "BWV 1004",
            composerTokens = listOf("bach", "巴赫"),
            aliases = listOf("Partita No. 2", "Partita in D minor", "Chaconne", "恰空", "恰空舞曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:bach-bwv1080",
            enName = "The Art of Fugue",
            altEnNames = listOf("Die Kunst der Fuge"),
            zhName = "赋格的艺术",
            catalogue = "BWV 1080",
            composerTokens = listOf("bach", "巴赫"),
            uniqueTitle = true,
            aliases = listOf("The Art of Fugue", "Art of Fugue", "Die Kunst der Fuge", "赋格的艺术"),
        ),
        SupplementalWorkSpec(
            id = "sup:bach-wtc",
            enName = "Well-Tempered Clavier",
            altEnNames = listOf("Wohltemperierte Klavier"),
            zhName = "平均律",
            catalogue = "BWV 846",
            composerTokens = listOf("bach", "巴赫"),
            uniqueTitle = true,
            aliases = listOf("Well-Tempered Clavier", "The Well-Tempered Clavier", "Das Wohltemperierte Klavier", "WTC", "平均律", "平均律钢琴曲集", "平均律键盘曲集"),
        ),
        SupplementalWorkSpec(
            id = "sup:beethoven-op125",
            enName = "Symphony No. 9",
            altEnNames = listOf("Symphony No. 9 Choral"),
            zhName = "第九交响曲",
            catalogue = "Op. 125",
            composerTokens = listOf("beethoven", "贝多芬"),
            aliases = listOf("Symphony No. 9", "Choral Symphony", "第九交响曲", "第9交响曲", "合唱交响曲", "欢乐颂"),
        ),
        SupplementalWorkSpec(
            id = "sup:beethoven-op106",
            enName = "Hammerklavier",
            altEnNames = listOf("Piano Sonata No. 29"),
            zhName = "槌子键琴奏鸣曲",
            catalogue = "Op. 106",
            composerTokens = listOf("beethoven", "贝多芬"),
            uniqueTitle = true,
            aliases = listOf("Hammerklavier", "槌子键琴", "槌子键琴奏鸣曲", "第29钢琴奏鸣曲", "第二十九钢琴奏鸣曲", "Piano Sonata No. 29"),
        ),
        SupplementalWorkSpec(
            id = "sup:beethoven-op111",
            enName = "Piano Sonata No. 32",
            zhName = "第32钢琴奏鸣曲",
            catalogue = "Op. 111",
            composerTokens = listOf("beethoven", "贝多芬"),
            aliases = listOf("Piano Sonata No. 32", "第32钢琴奏鸣曲", "第三十二钢琴奏鸣曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:beethoven-op53",
            enName = "Waldstein Sonata",
            altEnNames = listOf("Piano Sonata No. 21"),
            zhName = "华尔斯坦奏鸣曲",
            catalogue = "Op. 53",
            composerTokens = listOf("beethoven", "贝多芬"),
            uniqueTitle = true,
            aliases = listOf("Waldstein", "Waldstein Sonata", "黎明", "黎明奏鸣曲", "华尔斯坦", "华尔斯坦奏鸣曲", "瓦尔德施泰因", "第21钢琴奏鸣曲", "Piano Sonata No. 21"),
        ),
        SupplementalWorkSpec(
            id = "sup:beethoven-op57",
            enName = "Appassionata",
            altEnNames = listOf("Piano Sonata No. 23"),
            zhName = "热情奏鸣曲",
            catalogue = "Op. 57",
            composerTokens = listOf("beethoven", "贝多芬"),
            uniqueTitle = true,
            aliases = listOf("Appassionata", "热情", "热情奏鸣曲", "第23钢琴奏鸣曲", "Piano Sonata No. 23"),
        ),
        SupplementalWorkSpec(
            id = "sup:beethoven-op27-2",
            enName = "Moonlight Sonata",
            altEnNames = listOf("Piano Sonata No. 14"),
            zhName = "月光奏鸣曲",
            catalogue = "Op. 27 No. 2",
            composerTokens = listOf("beethoven", "贝多芬"),
            aliases = listOf("Moonlight", "Moonlight Sonata", "Mondschein", "月光", "月光奏鸣曲", "第14钢琴奏鸣曲", "第十四钢琴奏鸣曲", "Piano Sonata No. 14"),
        ),
        SupplementalWorkSpec(
            id = "sup:beethoven-op13",
            enName = "Pathetique Sonata",
            altEnNames = listOf("Piano Sonata No. 8"),
            zhName = "悲怆奏鸣曲",
            catalogue = "Op. 13",
            composerTokens = listOf("beethoven", "贝多芬"),
            aliases = listOf("Pathétique", "Pathetique", "Pathetique Sonata", "悲怆", "悲怆奏鸣曲", "第8钢琴奏鸣曲", "第八钢琴奏鸣曲", "Piano Sonata No. 8"),
        ),
        SupplementalWorkSpec(
            id = "sup:beethoven-op73",
            enName = "Emperor Concerto",
            altEnNames = listOf("Piano Concerto No. 5"),
            zhName = "皇帝钢琴协奏曲",
            catalogue = "Op. 73",
            composerTokens = listOf("beethoven", "贝多芬"),
            aliases = listOf("Emperor", "Emperor Concerto", "皇帝", "皇帝协奏曲", "皇帝钢琴协奏曲", "第五钢琴协奏曲", "第5钢琴协奏曲", "Piano Concerto No. 5"),
        ),
        SupplementalWorkSpec(
            id = "sup:beethoven-op120",
            enName = "Diabelli Variations",
            zhName = "迪亚贝利变奏曲",
            catalogue = "Op. 120",
            composerTokens = listOf("beethoven", "贝多芬"),
            uniqueTitle = true,
            aliases = listOf("Diabelli Variations", "Diabelli-Variationen", "迪亚贝利变奏曲", "迪亚贝利"),
        ),
        SupplementalWorkSpec(
            id = "sup:debussy-clair",
            enName = "Clair de lune",
            zhName = "月光",
            catalogue = "L. 75",
            composerTokens = listOf("debussy", "德彪西"),
            aliases = listOf("Clair de lune", "月光", "贝加莫组曲", "Suite bergamasque"),
        ),
        SupplementalWorkSpec(
            id = "sup:debussy-lamer",
            enName = "La Mer",
            zhName = "大海",
            catalogue = "L. 109",
            composerTokens = listOf("debussy", "德彪西"),
            aliases = listOf("La Mer", "大海"),
        ),
        SupplementalWorkSpec(
            id = "sup:debussy-faune",
            enName = "Prelude a l apres-midi d un faune",
            zhName = "牧神午后前奏曲",
            catalogue = "L. 86",
            composerTokens = listOf("debussy", "德彪西"),
            uniqueTitle = true,
            aliases = listOf("牧神午后", "牧神午后前奏曲", "Prélude à l’après-midi d’un faune", "Prelude to the Afternoon of a Faun"),
        ),
        SupplementalWorkSpec(
            id = "sup:ravel-gaspard",
            enName = "Gaspard de la nuit",
            zhName = "夜之幽灵",
            composerTokens = listOf("ravel", "拉威尔"),
            uniqueTitle = true,
            aliases = listOf("Gaspard de la nuit", "夜之幽灵", "加斯帕德之夜"),
        ),
        SupplementalWorkSpec(
            id = "sup:schubert-d960",
            enName = "Piano Sonata No. 21",
            altEnNames = listOf("Piano Sonata in B-flat major"),
            zhName = "降B大调钢琴奏鸣曲",
            catalogue = "D. 960",
            composerTokens = listOf("schubert", "舒伯特"),
            aliases = listOf("Piano Sonata No. 21", "Piano Sonata in B-flat major", "降B大调钢琴奏鸣曲", "第21钢琴奏鸣曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:schubert-d959",
            enName = "Piano Sonata No. 20",
            altEnNames = listOf("Piano Sonata in A major"),
            zhName = "A大调钢琴奏鸣曲",
            catalogue = "D. 959",
            composerTokens = listOf("schubert", "舒伯特"),
            aliases = listOf("Piano Sonata No. 20", "Piano Sonata in A major", "A大调钢琴奏鸣曲", "第20钢琴奏鸣曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:schubert-d911",
            enName = "Winterreise",
            altEnNames = listOf("Winter Journey"),
            zhName = "冬之旅",
            catalogue = "D. 911",
            composerTokens = listOf("schubert", "舒伯特"),
            uniqueTitle = true,
            aliases = listOf("Winterreise", "Winter Journey", "冬之旅"),
        ),
        SupplementalWorkSpec(
            id = "sup:schubert-d795",
            enName = "Die schone Mullerin",
            zhName = "美丽的磨坊女",
            catalogue = "D. 795",
            composerTokens = listOf("schubert", "舒伯特"),
            uniqueTitle = true,
            aliases = listOf("Die schöne Müllerin", "Die schone Mullerin", "美丽的磨坊女"),
        ),
        SupplementalWorkSpec(
            id = "sup:schubert-d810",
            enName = "Death and the Maiden",
            altEnNames = listOf("String Quartet No. 14"),
            zhName = "死神与少女",
            catalogue = "D. 810",
            composerTokens = listOf("schubert", "舒伯特"),
            uniqueTitle = true,
            aliases = listOf("Death and the Maiden", "Der Tod und das Mädchen", "死神与少女"),
        ),
        SupplementalWorkSpec(
            id = "sup:chopin-op23",
            enName = "Ballade No. 1",
            zhName = "第一叙事曲",
            catalogue = "Op. 23",
            composerTokens = listOf("chopin", "肖邦"),
            aliases = listOf("Ballade No. 1", "第一叙事曲", "第1叙事曲", "G小调第一叙事曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:chopin-op52",
            enName = "Ballade No. 4",
            zhName = "第四叙事曲",
            catalogue = "Op. 52",
            composerTokens = listOf("chopin", "肖邦"),
            aliases = listOf("Ballade No. 4", "第四叙事曲", "第4叙事曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:chopin-op27",
            enName = "Nocturnes",
            zhName = "夜曲",
            catalogue = "Op. 27",
            composerTokens = listOf("chopin", "肖邦"),
            aliases = listOf("Nocturnes Op. 27", "Nocturne Op. 27"),
        ),
        SupplementalWorkSpec(
            id = "sup:chopin-op53",
            enName = "Heroic Polonaise",
            altEnNames = listOf("Polonaise in A-flat major"),
            zhName = "英雄波兰舞曲",
            catalogue = "Op. 53",
            composerTokens = listOf("chopin", "肖邦"),
            uniqueTitle = true,
            aliases = listOf("Heroic Polonaise", "英雄波兰舞曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:brahms-op77",
            enName = "Violin Concerto",
            zhName = "小提琴协奏曲",
            catalogue = "Op. 77",
            composerTokens = listOf("brahms", "勃拉姆斯"),
            aliases = listOf("Violin Concerto", "Violin Concerto in D major", "小提琴协奏曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:brahms-op118",
            enName = "Klavierstucke",
            altEnNames = listOf("Six Pieces for Piano"),
            zhName = "钢琴小品",
            catalogue = "Op. 118",
            composerTokens = listOf("brahms", "勃拉姆斯"),
            aliases = listOf("Klavierstücke", "Klavierstucke", "钢琴小品", "六首钢琴小品"),
        ),
        SupplementalWorkSpec(
            id = "sup:brahms-op45",
            enName = "Ein deutsches Requiem",
            altEnNames = listOf("German Requiem"),
            zhName = "德意志安魂曲",
            catalogue = "Op. 45",
            composerTokens = listOf("brahms", "勃拉姆斯"),
            uniqueTitle = true,
            aliases = listOf("Ein deutsches Requiem", "German Requiem", "A German Requiem", "德意志安魂曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:liszt-s178",
            enName = "Piano Sonata in B minor",
            altEnNames = listOf("Sonata in B minor"),
            zhName = "b小调钢琴奏鸣曲",
            catalogue = "S. 178",
            composerTokens = listOf("liszt", "李斯特"),
            aliases = listOf("Piano Sonata in B minor", "Sonata in B minor", "b小调奏鸣曲", "b小调钢琴奏鸣曲", "B小调奏鸣曲", "B小调钢琴奏鸣曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:liszt-s141-3",
            enName = "La Campanella",
            zhName = "钟",
            catalogue = "S. 141 No. 3",
            composerTokens = listOf("liszt", "李斯特"),
            uniqueTitle = true,
            aliases = listOf("La Campanella", "钟"),
        ),
        SupplementalWorkSpec(
            id = "sup:rachmaninoff-op30",
            enName = "Piano Concerto No. 3",
            zhName = "第三钢琴协奏曲",
            catalogue = "Op. 30",
            composerTokens = listOf("rachmaninoff", "拉赫玛尼诺夫"),
            aliases = listOf("Piano Concerto No. 3", "第三钢琴协奏曲", "第3钢琴协奏曲", "拉三"),
        ),
        SupplementalWorkSpec(
            id = "sup:rachmaninoff-op18",
            enName = "Piano Concerto No. 2",
            zhName = "第二钢琴协奏曲",
            catalogue = "Op. 18",
            composerTokens = listOf("rachmaninoff", "拉赫玛尼诺夫"),
            aliases = listOf("Piano Concerto No. 2", "第二钢琴协奏曲", "第2钢琴协奏曲", "拉二"),
        ),
        SupplementalWorkSpec(
            id = "sup:dvorak-op95",
            enName = "Symphony No. 9",
            altEnNames = listOf("New World Symphony"),
            zhName = "自新大陆交响曲",
            catalogue = "Op. 95",
            composerTokens = listOf("dvorak", "德沃夏克"),
            uniqueTitle = true,
            aliases = listOf("New World Symphony", "From the New World", "自新大陆", "新世界交响曲", "自新大陆交响曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:dvorak-op104",
            enName = "Cello Concerto",
            zhName = "大提琴协奏曲",
            catalogue = "Op. 104",
            composerTokens = listOf("dvorak", "德沃夏克"),
            aliases = listOf("Cello Concerto", "Cello Concerto in B minor", "大提琴协奏曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:tchaikovsky-op23",
            enName = "Piano Concerto No. 1",
            zhName = "第一钢琴协奏曲",
            catalogue = "Op. 23",
            composerTokens = listOf("tchaikovsky", "柴可夫斯基"),
            aliases = listOf("Piano Concerto No. 1", "第一钢琴协奏曲", "第1钢琴协奏曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:tchaikovsky-op35",
            enName = "Violin Concerto",
            zhName = "小提琴协奏曲",
            catalogue = "Op. 35",
            composerTokens = listOf("tchaikovsky", "柴可夫斯基"),
            aliases = listOf("Violin Concerto", "Violin Concerto in D major", "小提琴协奏曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:tchaikovsky-op74",
            enName = "Symphony No. 6",
            altEnNames = listOf("Pathetique Symphony"),
            zhName = "悲怆交响曲",
            catalogue = "Op. 74",
            composerTokens = listOf("tchaikovsky", "柴可夫斯基"),
            aliases = listOf("Symphony No. 6", "Pathétique Symphony", "Pathetique Symphony", "第六交响曲", "悲怆交响曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:mahler-sym9",
            enName = "Symphony No. 9",
            zhName = "第九交响曲",
            composerTokens = listOf("mahler", "马勒"),
            aliases = listOf("Symphony No. 9", "第九交响曲", "第9交响曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:mahler-lied",
            enName = "Das Lied von der Erde",
            altEnNames = listOf("The Song of the Earth"),
            zhName = "大地之歌",
            composerTokens = listOf("mahler", "马勒"),
            uniqueTitle = true,
            aliases = listOf("Das Lied von der Erde", "Song of the Earth", "大地之歌"),
        ),
        SupplementalWorkSpec(
            id = "sup:stravinsky-rite",
            enName = "The Rite of Spring",
            altEnNames = listOf("Le Sacre du printemps"),
            zhName = "春之祭",
            composerTokens = listOf("stravinsky", "斯特拉文斯基"),
            uniqueTitle = true,
            aliases = listOf("The Rite of Spring", "Rite of Spring", "Le Sacre du printemps", "春之祭"),
        ),
        SupplementalWorkSpec(
            id = "sup:mussorgsky-pictures",
            enName = "Pictures at an Exhibition",
            zhName = "图画展览会",
            composerTokens = listOf("mussorgsky", "穆索尔斯基"),
            uniqueTitle = true,
            aliases = listOf("Pictures at an Exhibition", "图画展览会", "展览会之画"),
        ),
        SupplementalWorkSpec(
            id = "sup:vivaldi-seasons",
            enName = "The Four Seasons",
            altEnNames = listOf("Le quattro stagioni"),
            zhName = "四季",
            catalogue = "Op. 8",
            composerTokens = listOf("vivaldi", "维瓦尔第"),
            aliases = listOf("The Four Seasons", "Four Seasons", "Le quattro stagioni", "四季", "四季小提琴协奏曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:mendelssohn-op64",
            enName = "Violin Concerto",
            zhName = "小提琴协奏曲",
            catalogue = "Op. 64",
            composerTokens = listOf("mendelssohn", "门德尔松"),
            aliases = listOf("Violin Concerto", "Violin Concerto in E minor", "小提琴协奏曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:mozart-k626",
            enName = "Requiem",
            zhName = "安魂曲",
            catalogue = "K. 626",
            composerTokens = listOf("mozart", "莫扎特"),
            aliases = listOf("Requiem", "安魂曲"),
        ),
        SupplementalWorkSpec(
            id = "sup:shostakovich-op47",
            enName = "Symphony No. 5",
            zhName = "第五交响曲",
            catalogue = "Op. 47",
            composerTokens = listOf("shostakovich", "肖斯塔科维奇"),
            aliases = listOf("Symphony No. 5", "第五交响曲", "第5交响曲"),
        ),
    )

    private val coreComposersTable = """
        Johann Sebastian Bach|约翰·塞巴斯蒂安·巴赫|Bach|J. S. Bach|巴赫
        Ludwig van Beethoven|路德维希·范·贝多芬|Beethoven|贝多芬
        Johannes Brahms|约翰内斯·勃拉姆斯|Brahms|勃拉姆斯|布拉姆斯
        Wolfgang Amadeus Mozart|沃尔夫冈·阿马德乌斯·莫扎特|Mozart|莫扎特|莫札特
        Franz Schubert|弗朗茨·舒伯特|Schubert|舒伯特
        Robert Schumann|罗伯特·舒曼|Schumann|舒曼
        Frédéric Chopin|弗雷德里克·肖邦|Chopin|肖邦
        Joseph Haydn|约瑟夫·海顿|Haydn|海顿|約瑟夫·海頓
        George Frideric Handel|乔治·弗里德里希·亨德尔|Handel|Händel|亨德尔
        Franz Liszt|弗朗茨·李斯特|Liszt|李斯特
        Richard Wagner|理查德·瓦格纳|Wagner|瓦格纳|華格納
        Gustav Mahler|古斯塔夫·马勒|Mahler|马勒
        Claude Debussy|克洛德·德彪西|Debussy|德彪西
        Maurice Ravel|莫里斯·拉威尔|Ravel|拉威尔
        Pyotr Ilyich Tchaikovsky|彼得·伊里奇·柴可夫斯基|Tchaikovsky|柴可夫斯基
        Sergei Rachmaninoff|谢尔盖·拉赫玛尼诺夫|拉赫马尼诺夫|Rachmaninoff|Rachmaninov|拉赫玛尼诺夫
        Jean Sibelius|让·西贝柳斯|Sibelius|西贝柳斯
        Antonio Vivaldi|安东尼奥·维瓦尔第|Vivaldi|维瓦尔第
        Anton Bruckner|安东·布鲁克纳|Bruckner|布鲁克纳
        Antonín Dvořák|安东宁·德沃夏克|Dvořák|德沃夏克
        Edvard Grieg|爱德华·格里格|Grieg|格里格
        Sergei Prokofiev|谢尔盖·普罗科菲耶夫|Prokofiev|普罗科菲耶夫
        Dmitri Shostakovich|德米特里·肖斯塔科维奇|Shostakovich|肖斯塔科维奇
        Felix Mendelssohn|费利克斯·门德尔松|Mendelssohn|门德尔松
        Alexander Scriabin|亚历山大·斯克里亚宾|Scriabin|斯克里亚宾
        Igor Stravinsky|伊戈尔·斯特拉文斯基|Stravinsky|斯特拉文斯基
        Béla Bartók|贝拉·巴托克|Bartók|Bartok|巴托克
        Camille Saint-Saëns|卡米耶·圣桑|Saint-Saëns|圣桑
        Gabriel Fauré|加布里埃尔·福雷|Fauré|福雷
        Edward Elgar|爱德华·埃尔加|Elgar|埃尔加
        Richard Strauss|理查·施特劳斯|理查施特劳斯
        Modest Mussorgsky|莫杰斯特·穆索尔斯基|Mussorgsky|穆索尔斯基
        Percy Grainger|帕西·格兰杰|Grainger|珀西·格兰杰|格兰杰
    """.trimIndent()

    private val composerZhShortOverrides = mapOf(
        "johann sebastian bach" to "巴赫",
        "ludwig van beethoven" to "贝多芬",
        "johannes brahms" to "勃拉姆斯",
        "wolfgang amadeus mozart" to "莫扎特",
        "franz schubert" to "舒伯特",
        "robert schumann" to "舒曼",
        "frederic chopin" to "肖邦",
        "joseph haydn" to "海顿",
        "george frideric handel" to "亨德尔",
        "franz liszt" to "李斯特",
        "richard wagner" to "瓦格纳",
        "gustav mahler" to "马勒",
        "claude debussy" to "德彪西",
        "maurice ravel" to "拉威尔",
        "pyotr ilyich tchaikovsky" to "柴可夫斯基",
        "sergei rachmaninoff" to "拉赫玛尼诺夫",
        "jean sibelius" to "西贝柳斯",
        "antonio vivaldi" to "维瓦尔第",
        "anton bruckner" to "布鲁克纳",
        "antonin dvorak" to "德沃夏克",
        "edvard grieg" to "格里格",
        "sergei prokofiev" to "普罗科菲耶夫",
        "dmitri shostakovich" to "肖斯塔科维奇",
        "felix mendelssohn" to "门德尔松",
        "alexander scriabin" to "斯克里亚宾",
        "igor stravinsky" to "斯特拉文斯基",
        "bela bartok" to "巴托克",
        "camille saint-saens" to "圣桑",
        "gabriel faure" to "福雷",
        "edward elgar" to "埃尔加",
        "richard strauss" to "理查施特劳斯",
        "modest mussorgsky" to "穆索尔斯基",
        "percy grainger" to "格兰杰",
    )

    private val chineseShorthandExpansions = listOf(
        Regex("""(?:^|(?<=[\s,，]))贝(?:多芬)?\s*(?:9|九)(?=$|[\s,，])""") to "贝多芬 第9交响曲",
        Regex("""(?:^|(?<=[\s,，]))贝(?:多芬)?\s*(?:5|五)(?=$|[\s,，])""") to "贝多芬 第5交响曲",
        Regex("""(?:^|(?<=[\s,，]))贝(?:多芬)?\s*(?:7|七)(?=$|[\s,，])""") to "贝多芬 第7交响曲",
        Regex("""(?:^|(?<=[\s,，]))贝(?:多芬)?\s*(?:3|三)(?=$|[\s,，])""") to "贝多芬 第3交响曲",
        Regex("""(?:^|(?<=[\s,，]))贝(?:多芬)?\s*(?:6|六)(?=$|[\s,，])""") to "贝多芬 第6交响曲",
        Regex("""(?:^|(?<=[\s,，]))贝五钢协(?=$|[\s,，])""") to "贝多芬 第5钢琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))贝四钢协(?=$|[\s,，])""") to "贝多芬 第4钢琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))拉(?:赫)?\s*(?:3|三)(?=$|[\s,，])""") to "拉赫玛尼诺夫 第3钢琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))拉(?:赫)?\s*(?:2|二)(?=$|[\s,，])""") to "拉赫玛尼诺夫 第2钢琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:9|九)(?=$|[\s,，])""") to "马勒 第9交响曲",
        Regex("""(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:5|五)(?=$|[\s,，])""") to "马勒 第5交响曲",
        Regex("""(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:2|二)(?=$|[\s,，])""") to "马勒 第2交响曲",
        Regex("""(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:1|一)(?=$|[\s,，])""") to "马勒 第1交响曲",
        Regex("""(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:6|六)(?=$|[\s,，])""") to "马勒 第6交响曲",
        Regex("""(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:8|八)(?=$|[\s,，])""") to "马勒 第8交响曲",
        Regex("""(?:^|(?<=[\s,，]))柴(?:可夫斯基)?\s*(?:1|一)(?=$|[\s,，])""") to "柴可夫斯基 第1钢琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))柴(?:可夫斯基)?\s*(?:6|六)(?=$|[\s,，])""") to "柴可夫斯基 第6交响曲",
        Regex("""(?:^|(?<=[\s,，]))柴(?:可夫斯基)?\s*(?:5|五)(?=$|[\s,，])""") to "柴可夫斯基 第5交响曲",
        Regex("""(?:^|(?<=[\s,，]))柴(?:可夫斯基)?\s*(?:4|四)(?=$|[\s,，])""") to "柴可夫斯基 第4交响曲",
        Regex("""(?:^|(?<=[\s,，]))柴小协(?=$|[\s,，])""") to "柴可夫斯基 小提琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))布(?:鲁克纳)?\s*(?:8|八)(?=$|[\s,，])""") to "布鲁克纳 第8交响曲",
        Regex("""(?:^|(?<=[\s,，]))布(?:鲁克纳)?\s*(?:9|九)(?=$|[\s,，])""") to "布鲁克纳 第9交响曲",
        Regex("""(?:^|(?<=[\s,，]))布(?:鲁克纳)?\s*(?:7|七)(?=$|[\s,，])""") to "布鲁克纳 第7交响曲",
        Regex("""(?:^|(?<=[\s,，]))布(?:鲁克纳)?\s*(?:4|四)(?=$|[\s,，])""") to "布鲁克纳 第4交响曲",
        Regex("""(?:^|(?<=[\s,，]))肖(?:斯塔科维奇)?\s*(?:5|五)(?=$|[\s,，])""") to "肖斯塔科维奇 第5交响曲",
        Regex("""(?:^|(?<=[\s,，]))肖(?:斯塔科维奇)?\s*(?:7|七)(?=$|[\s,，])""") to "肖斯塔科维奇 第7交响曲",
        Regex("""(?:^|(?<=[\s,，]))肖(?:斯塔科维奇)?\s*(?:10|十)(?=$|[\s,，])""") to "肖斯塔科维奇 第10交响曲",
        Regex("""(?:^|(?<=[\s,，]))肖一叙(?=$|[\s,，])""") to "肖邦 第1叙事曲",
        Regex("""(?:^|(?<=[\s,，]))肖四叙(?=$|[\s,，])""") to "肖邦 第4叙事曲",
        Regex("""(?:^|(?<=[\s,，]))勃(?:拉姆斯)?\s*(?:4|四)(?=$|[\s,，])""") to "勃拉姆斯 第4交响曲",
        Regex("""(?:^|(?<=[\s,，]))勃(?:拉姆斯)?\s*(?:1|一)(?=$|[\s,，])""") to "勃拉姆斯 第1交响曲",
        Regex("""(?:^|(?<=[\s,，]))勃小协(?=$|[\s,，])""") to "勃拉姆斯 小提琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))德(?:沃夏克)?\s*(?:9|九)(?=$|[\s,，])""") to "德沃夏克 第9交响曲",
        Regex("""(?:^|(?<=[\s,，]))门小协(?=$|[\s,，])""") to "门德尔松 小提琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))钢协(?=$|[\s,，])""") to "钢琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))小协(?=$|[\s,，])""") to "小提琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))大协(?=$|[\s,，])""") to "大提琴协奏曲",
        Regex("""(?:^|(?<=[\s,，]))钢奏(?=$|[\s,，])""") to "钢琴奏鸣曲",
        Regex("""(?:^|(?<=[\s,，]))小奏(?=$|[\s,，])""") to "小提琴奏鸣曲",
        Regex("""(?:^|(?<=[\s,，]))大奏(?=$|[\s,，])""") to "大提琴奏鸣曲",
        Regex("""(?:^|(?<=[\s,，]))弦四(?=$|[\s,，])""") to "弦乐四重奏",
        Regex("""(?i)\b(beethoven)\s+([1-9])(?=$|[\s,，.;:!?])""") to "$1 Symphony No. $2",
        Regex("""(?i)\b(mahler)\s+([1-9])(?=$|[\s,，.;:!?])""") to "$1 Symphony No. $2",
        Regex("""(?i)\b(bruckner)\s+([1-9])(?=$|[\s,，.;:!?])""") to "$1 Symphony No. $2",
        Regex("""(?i)\b(brahms)\s+([1-4])(?=$|[\s,，.;:!?])""") to "$1 Symphony No. $2",
        Regex("""(?i)\b(tchaikovsky)\s+([4-6])(?=$|[\s,，.;:!?])""") to "$1 Symphony No. $2",
        Regex("""(?i)\b(dvorak)\s+(9)(?=$|[\s,，.;:!?])""") to "$1 Symphony No. $2",
        Regex("""(?i)\b(shostakovich)\s+(5|7|10)(?=$|[\s,，.;:!?])""") to "$1 Symphony No. $2",
        Regex("""(?i)\b(rachmaninoff|rachmaninov|rach)\s+([23])(?=$|[\s,，.;:!?])""") to "Rachmaninoff Piano Concerto No. $2",
    )

    // Bare genre / ensemble words must never resolve to a person or orchestra on their own
    // (e.g. "Vienna Symphony" registers surname "Symphony", hijacking "Beethoven Symphony No. 9").
    private val genericGenreOrEnsembleKeys = setOf(
        "symphony", "symphonie", "sinfonie", "symphonies",
        "concerto", "konzert", "concertos",
        "sonata", "sonate", "sonatas",
        "quartet", "quartett", "quartets",
        "trio", "trios", "quintet", "quintets",
        "orchestra", "orchester", "orchestre",
        "philharmonic", "philharmonia", "philharmoniker",
        "ensemble", "choir", "chorus", "chor", "academy", "consort", "players",
        "suite", "suites", "partita", "partitas",
        "etude", "etudes", "etuden", "prelude", "preludes", "fugue", "fuge",
        "waltz", "waltzes", "valse", "nocturne", "nocturnes",
        "ballade", "ballades", "scherzo", "scherzos", "impromptu", "impromptus",
        "mazurka", "mazurkas", "polonaise", "polonaises",
        "intermezzo", "intermezzi", "rhapsody", "rhapsodie",
        "fantasia", "fantasie", "fantasy", "variations", "variationen",
        "requiem", "mass", "messe", "opera", "overture", "cantata", "passion", "chaconne",
    )

    private val bareZhGenrePluralEn = mapOf(
        "圆舞曲" to "Waltzes",
        "夜曲" to "Nocturnes",
        "练习曲" to "Etudes",
        "前奏曲" to "Preludes",
        "叙事曲" to "Ballades",
        "谐谑曲" to "Scherzos",
        "诙谐曲" to "Scherzos",
        "即兴曲" to "Impromptus",
        "玛祖卡" to "Mazurkas",
        "马祖卡" to "Mazurkas",
        "波兰舞曲" to "Polonaises",
        "间奏曲" to "Intermezzi",
        "奏鸣曲" to "Sonatas",
        "交响曲" to "Symphonies",
        "协奏曲" to "Concertos",
        "弦乐四重奏" to "String Quartets",
        "组曲" to "Suites",
        "变奏曲" to "Variations",
        "狂想曲" to "Rhapsodies",
    )

    private val movementZhRegex = Regex("""第\s*([0-9一二两三四五六七八九十]{1,3})\s*乐章""")
    private val movementEnRegex = Regex("""(?i)\b(?:movement|mvt\.?|mov\.?)\s*([0-9]{1,2}|[ivx]{1,4})\b""")
    private val romanToInt = mapOf(
        "i" to 1, "ii" to 2, "iii" to 3, "iv" to 4, "v" to 5,
        "vi" to 6, "vii" to 7, "viii" to 8, "ix" to 9, "x" to 10,
    )
    private val hanOnlyTokenRegex = Regex("""^[\u3400-\u9FFF]{4,}$""")

    private data class ExtractedMovement(
        val movementZh: String,
        val movementEn: String,
        val movementKey: String,
        val remaining: String,
    )

    private val structuredGenres = listOf(
        GenrePair("Piano Concerto", "钢琴协奏曲", listOf("钢琴协奏曲", "钢协"), listOf("piano concerto", "klavierkonzert")),
        GenrePair("Violin Concerto", "小提琴协奏曲", listOf("小提琴协奏曲", "小协"), listOf("violin concerto", "violinkonzert")),
        GenrePair("Cello Concerto", "大提琴协奏曲", listOf("大提琴协奏曲", "大协"), listOf("cello concerto", "cellokonzert")),
        GenrePair("Piano Sonata", "钢琴奏鸣曲", listOf("钢琴奏鸣曲", "钢奏"), listOf("piano sonata", "klaviersonate")),
        GenrePair("Violin Sonata", "小提琴奏鸣曲", listOf("小提琴奏鸣曲", "小奏"), listOf("violin sonata", "violinsonate")),
        GenrePair("Cello Sonata", "大提琴奏鸣曲", listOf("大提琴奏鸣曲", "大奏"), listOf("cello sonata", "cellosonate")),
        GenrePair("String Quartet", "弦乐四重奏", listOf("弦乐四重奏", "四重奏"), listOf("string quartet", "streichquartett")),
        GenrePair("Piano Trio", "钢琴三重奏", listOf("钢琴三重奏"), listOf("piano trio", "klaviertrio")),
        GenrePair("Cello Suite", "无伴奏大提琴组曲", listOf("无伴奏大提琴组曲", "大提琴组曲"), listOf("cello suite")),
        GenrePair("Brandenburg Concerto", "勃兰登堡协奏曲", listOf("勃兰登堡协奏曲"), listOf("brandenburg concerto")),
        GenrePair("Symphony", "交响曲", listOf("交响曲", "交响"), listOf("symphony", "symphonie", "sinfonie")),
        GenrePair("Concerto", "协奏曲", listOf("协奏曲"), listOf("concerto", "konzert")),
        GenrePair("Sonata", "奏鸣曲", listOf("奏鸣曲"), listOf("sonata", "sonate")),
        GenrePair("Ballade", "叙事曲", listOf("叙事曲"), listOf("ballade", "ballades")),
        GenrePair("Nocturne", "夜曲", listOf("夜曲"), listOf("nocturne", "nocturnes")),
        GenrePair("Scherzo", "谐谑曲", listOf("谐谑曲", "诙谐曲"), listOf("scherzo", "scherzos")),
        GenrePair("Impromptu", "即兴曲", listOf("即兴曲"), listOf("impromptu", "impromptus")),
        GenrePair("Partita", "帕蒂塔", listOf("帕蒂塔"), listOf("partita", "partitas")),
        GenrePair("Suite", "组曲", listOf("组曲"), listOf("suite", "suites")),
        GenrePair("Etude", "练习曲", listOf("练习曲"), listOf("etude", "etudes", "etuden")),
        GenrePair("Prelude", "前奏曲", listOf("前奏曲"), listOf("prelude", "preludes")),
        GenrePair("Waltz", "圆舞曲", listOf("圆舞曲"), listOf("waltz", "waltzes", "valse")),
        GenrePair("Mazurka", "玛祖卡", listOf("玛祖卡", "马祖卡"), listOf("mazurka", "mazurkas")),
        GenrePair("Polonaise", "波兰舞曲", listOf("波兰舞曲"), listOf("polonaise", "polonaises")),
        GenrePair("Rhapsody", "狂想曲", listOf("狂想曲"), listOf("rhapsody", "rhapsodie")),
        GenrePair("Intermezzo", "间奏曲", listOf("间奏曲"), listOf("intermezzo", "intermezzi", "intermezzos")),
        GenrePair("Fantasia", "幻想曲", listOf("幻想曲"), listOf("fantasia", "fantasie", "fantasy")),
        GenrePair("Variations", "变奏曲", listOf("变奏曲"), listOf("variations", "variationen")),
        GenrePair("Klavierstucke", "钢琴小品", listOf("钢琴小品"), listOf("klavierstucke", "klavierstücke", "pieces for piano")),
        GenrePair("Requiem", "安魂曲", listOf("安魂曲"), listOf("requiem")),
        GenrePair("Mass", "弥撒", listOf("弥撒曲", "弥撒"), listOf("mass", "messe")),
    )

    private val catalogueOwnerPrefix = mapOf(
        "bwv" to "bach",
        "kv" to "mozart",
        "wab" to "bruckner",
        "rv" to "vivaldi",
        "hob" to "haydn",
        "hwv" to "handel",
    )

    private val hobInlineRegex = Regex("""(?i)\bhob\.?\s*([ivxlcdm]{1,6})\s*[:/\s-]+\s*(\d+[a-z]?)\b""")
    private val catalogueInlineRegex = Regex("""(?i)\b(bwv|op|kv|k|d|hob|rv|woo|wab|hwv|twv|s)\.?\s*(\d+[a-z]?)(?:\s*(?:no|nr)\.?\s*(\d+))?\b""")
    private val trailingCatalogueRegex = Regex("""(?i),\s*(?:op\.?|bwv\.?|kv?\.?|d\.?|s\.?|wab\.?|rv\.?|hob\.?|woo|bb\.?|sz\.?|hwv\.?|twv\.?|l\.?)\s*[\w.:-]+.*$""")
    private val trailingBareCatalogueRegex = Regex("""(?i)\s+(?:op\.?|bwv\.?|kv?\.?|d\.?|s\.?|wab\.?|rv\.?|hob\.?|woo)\s*\d+[\w.-]*$""")
    private val trailingQuotedNicknameRegex = Regex("""[,\s]*["“][^"”]+["”]\s*$""")
    private val numberedTitleRegex = Regex("""(?i)^(.+?)\s+No\.\s*(\d+)$""")
    private val keyTitleRegex = Regex("""(?i)^(.+?)\s+in\s+([A-G])(?:\s*[-]?\s*(flat|sharp))?\s+(major|minor)$""")
    private val leadingCountRegex = Regex("""(?i)^(?:\d+|two|three|four|five|six|seven|eight|nine|ten|twelve|twenty[- ]four)\s+""")
    private val genericWorkEnRegex = Regex("""(?i)^(?:\d+\s+)?(?:Nocturnes?|Etudes?|Preludes?|Waltzes?|Mazurkas?|Polonaises?|Impromptus?|Klavierstucke|Intermezzos?|Intermezzi|Variations|Sonata|Concerto|Symphony|Suite|Partita)$""")
    private val genericWorkZhRegex = Regex("""^(?:夜曲|练习曲|前奏曲|圆舞曲|玛祖卡|波兰舞曲|即兴曲|钢琴小品|间奏曲|变奏曲|奏鸣曲|协奏曲|交响曲|组曲|帕蒂塔)$""")
    private val diacriticsRegex = Regex("""\p{Mn}+""")
    private val cnOrdinalReplaceRegex = Regex("""第\s*([一二两三四五六七八九十百]{1,4})""")
    private val zhEnsembleSuffixRegex = Regex("""(?:乐团|乐队|四重奏|三重奏|五重奏|合唱团|室内乐|合奏团|爱乐)$""")
    private val enEnsembleRegex = Regex("""(?i)\b(?:Orchestra|Philharmonic|Philharmoniker|Quartet|Quartett|Trio|Quintet|Ensemble|Choir|Chorus|Consort|Academy|Players)\b""")
    private val separatorCharsRegex = Regex("""[，,、；;：:·•/\\|()（）\[\]【】《》「」"'`]+""")
    private val catPrefixJoinRegex = Regex("""(?i)\b(bwv|op|kv|k|d|hob|rv|woo|wab|hwv|twv|s)\.\s*(\d)""")
    private val catPrefixSplitRegex = Regex("""(?i)\b(bwv|op|kv|k|d|hob|rv|woo|wab|hwv|twv)(\d)""")

    private val zhGenreRegex: Regex by lazy {
        val alt = structuredGenres.flatMap { it.zhPatterns }.sortedByDescending { it.length }.joinToString("|")
        Regex("""(?:(升|降)?([A-Ga-g])\s*([大小])调\s*)?(?:第\s*([0-9一二两三四五六七八九十百]{1,4})\s*(?:号|首)?)?($alt)(?:\s*(?:第?\s*([0-9一二两三四五六七八九十]{1,3})))?""")
    }

    private val enGenreRegex: Regex by lazy {
        val alt = structuredGenres.flatMap { it.enPatterns }.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
        Regex("""(?i)\b($alt)(?:\s+(?:no\.?|nr\.?)?\s*(\d{1,3}))?(?:\s+in\s+([A-G])(?:\s*[- ]?\s*(flat|sharp))?\s+(major|minor))?\b""")
    }

    private val coreComposerKeys: Set<String> by lazy {
        coreComposersTable.lineSequence()
            .mapNotNull { it.split('|').firstOrNull()?.trim()?.takeIf(String::isNotBlank) }
            .map(CatalogKeys::normalize)
            .toSet()
    }

    private data class StaticPeopleIndex(
        val byKey: Map<String, List<PersonRecord>>,
    )

    private val staticPeople: StaticPeopleIndex by lazy {
        val map = LinkedHashMap<String, MutableList<PersonRecord>>()
        fun addTable(table: String, kind: String) {
            for (rawLine in table.lineSequence()) {
                val names = rawLine.split('|').map(String::trim).filter(String::isNotEmpty)
                if (names.size < 2) continue
                val enName = names[0]
                val zhFull = names[1].takeIf(::isHanText) ?: names.firstOrNull(::isHanText) ?: enName
                val keys = names.map(CatalogKeys::normalize).filter { it.length >= 2 }.toMutableSet()
                val surname = enName.split(' ').lastOrNull().orEmpty()
                val isEnsemble = enEnsembleRegex.containsMatchIn(enName) || zhEnsembleSuffixRegex.containsMatchIn(zhFull)
                if (!isEnsemble && surname.length >= 4 && CatalogKeys.normalize(surname) !in genericGenreOrEnsembleKeys) {
                    keys += CatalogKeys.normalize(surname)
                }
                val rec = PersonRecord(
                    id = "$kind:${CatalogKeys.normalize(enName)}",
                    kind = kind,
                    enName = enName,
                    zhName = zhFull,
                    enShort = deriveShortEnPerson(enName),
                    zhShort = deriveShortZhPerson(zhFull, enName, kind, names),
                    keys = keys,
                )
                for (k in keys) {
                    map.getOrPut(k) { mutableListOf() }.add(rec)
                }
            }
        }
        addTable(classicalMetadataPeople, "performer")
        addTable(coreComposersTable, "composer")
        StaticPeopleIndex(map)
    }

    private fun isHanText(s: String): Boolean = s.any { it in '\u3400'..'\u9FFF' }

    private fun stripDiacritics(s: String): String =
        diacriticsRegex.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "")

    private fun parseChineseOrArabicNumber(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        s.toIntOrNull()?.let { return it.takeIf { n -> n in 1..999 } }
        val digits = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        var acc = 0
        var cur = 0
        for (ch in s) {
            when (ch) {
                '百' -> { acc += (if (cur == 0) 1 else cur) * 100; cur = 0 }
                '十' -> { acc += (if (cur == 0) 1 else cur) * 10; cur = 0 }
                else -> cur = digits[ch] ?: return null
            }
        }
        val total = acc + cur
        return total.takeIf { it in 1..999 }
    }

    private fun deriveShortZhPerson(
        zhName: String,
        enName: String,
        kind: String,
        aliases: List<String> = emptyList(),
    ): String {
        val enNorm = stripDiacritics(enName).lowercase(Locale.ROOT).trim()
        composerZhShortOverrides[enNorm]?.let { return it }
        if (!isHanText(zhName)) return deriveShortEnPerson(enName)
        if (zhEnsembleSuffixRegex.containsMatchIn(zhName)) return zhName
        val parts = zhName.split('·', '・', ' ').filter(String::isNotBlank)
        if (parts.size >= 2) {
            val first = parts.first()
            val last = parts.last()
            if (aliases.isNotEmpty() && first.length >= 2) {
                val aliasKeys = aliases.mapTo(HashSet()) { CatalogKeys.normalize(it) }
                if (CatalogKeys.normalize(first) in aliasKeys && CatalogKeys.normalize(last) !in aliasKeys) {
                    return first
                }
            }
            if (last.length >= 2) return last
        }
        return zhName
    }

    private fun deriveShortEnPerson(enName: String): String {
        val clean = stripDiacritics(enName).trim()
        if (enEnsembleRegex.containsMatchIn(clean)) return clean
        val lower = clean.lowercase(Locale.ROOT)
        if (lower == "richard strauss") return "Richard Strauss"
        if (lower.startsWith("johann strauss")) return "Johann Strauss"
        if (lower == "clara schumann") return "Clara Schumann"
        if (lower == "carl philipp emanuel bach") return "C.P.E. Bach"
        val parts = clean.split(Regex("""\s+""")).filter(String::isNotBlank)
        if (parts.size >= 2 && parts.last().length >= 3) return parts.last()
        return clean
    }

    private fun expandChineseShorthands(raw: String): String {
        var text = raw
        for ((re, repl) in chineseShorthandExpansions) {
            text = re.replace(text, repl)
        }
        return text
    }

    private fun splitSmartTokens(raw: String): List<String> {
        val folded = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC)
        if (folded.isEmpty()) return emptyList()
        val sb = StringBuilder(folded.length + 12)
        for (i in folded.indices) {
            val ch = folded[i]
            if (i > 0) {
                val prev = folded[i - 1]
                val prevHan = prev in '\u3400'..'\u9FFF'
                val curHan = ch in '\u3400'..'\u9FFF'
                val prevAlnum = prev in 'a'..'z' || prev in 'A'..'Z' || prev in '0'..'9'
                val curAlnum = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9'
                if (prevAlnum && curHan) {
                    val isKey = (prev in 'a'..'g' || prev in 'A'..'G') && (ch == '大' || ch == '小') && folded.getOrNull(i + 1) == '调'
                    val isOrd = prev in '0'..'9' && folded.getOrNull(i - 2) == '第'
                    if (!isKey && !isOrd) sb.append(' ')
                } else if (prevHan && curAlnum) {
                    val isOrd = prev == '第' && ch in '0'..'9'
                    val isAcc = (prev == '升' || prev == '降') && (ch in 'a'..'g' || ch in 'A'..'G')
                    if (!isOrd && !isAcc) sb.append(' ')
                }
            }
            sb.append(ch)
        }
        var spaced = sb.toString()
        spaced = catPrefixJoinRegex.replace(spaced, "$1 $2")
        spaced = catPrefixSplitRegex.replace(spaced, "$1 $2")
        spaced = separatorCharsRegex.replace(spaced, " ").trim()
        val rawParts = spaced.split(Regex("""\s+""")).filter(String::isNotBlank)
        val merged = ArrayList<String>(rawParts.size)
        var i = 0
        while (i < rawParts.size) {
            val cur = rawParts[i]
            val next = rawParts.getOrNull(i + 1)
            if (next != null && cur.lowercase(Locale.ROOT) in setOf("bwv", "op", "kv", "k", "d", "hob", "rv", "woo", "wab", "hwv", "twv", "s", "no", "nr") &&
                next.matches(Regex("""(?i)^\d+[a-z]?$"""))
            ) {
                var glued = "$cur $next"
                i += 1
                val p1 = rawParts.getOrNull(i + 1)
                val p2 = rawParts.getOrNull(i + 2)
                if (p1 != null && p2 != null && p1.matches(Regex("""(?i)^(no|nr)\.?$""")) && p2.matches(Regex("""^\d+$"""))) {
                    glued += " no $p2"
                    i += 2
                }
                merged += glued
            } else {
                merged += cur
            }
            i += 1
        }
        return merged
    }

    private fun formatPrettyCatalogue(prefixRaw: String, numRaw: String, subRaw: String? = null): String {
        val pLower = prefixRaw.lowercase(Locale.ROOT)
        if (pLower.startsWith("hob") && pLower.length > 3) {
            return "Hob. ${prefixRaw.substring(3).uppercase(Locale.ROOT)}:$numRaw"
        }
        val prefix = when (pLower) {
            "op" -> "Op."
            "k" -> "K."
            "d" -> "D."
            "s" -> "S."
            "l" -> "L."
            "hob" -> "Hob."
            "woo" -> "WoO"
            else -> prefixRaw.uppercase(Locale.ROOT)
        }
        val base = "$prefix $numRaw"
        return if (!subRaw.isNullOrBlank()) "$base No. $subRaw" else base
    }

    private fun conciseEnWorkTitle(rawName: String): String {
        var s = stripDiacritics(rawName).trim()
        s = trailingCatalogueRegex.replace(s, "")
        s = trailingBareCatalogueRegex.replace(s, "")
        s = trailingQuotedNicknameRegex.replace(s, "")
        s = Regex("""(?i)\bno\.?\s*(\d+)""").replace(s, "No. $1")
        if (Regex("""(?i)\bNo\.\s*\d+\b""").containsMatchIn(s)) {
            s = Regex("""(?i)\s+for\s+Solo\s+\w+""").replace(s, "")
            s = Regex("""(?i)\s+in\s+[A-G](?:\s*[-]?\s*(?:flat|sharp))?\s+(?:major|minor)\b""").replace(s, "")
        } else {
            val needsKey = Regex("""(?i)\b(?:Sonata|Fantasia|Fantasie|Fantasy|Mass|Messe|Prelude|Fugue|Toccata)\b""").containsMatchIn(s)
            if (!needsKey) {
                s = Regex("""(?i)\s+in\s+[A-G](?:\s*[-]?\s*(?:flat|sharp))?\s+(?:major|minor)\b""").replace(s, "")
            }
        }
        return s.trimEnd(' ', ',', ';', ':', '-').replace(Regex("""\s+"""), " ").trim()
    }

    private fun conciseZhFromEnWorkTitle(enName: String): String {
        val clean = conciseEnWorkTitle(enName)
        numberedTitleRegex.matchEntire(clean)?.let { m ->
            val genreKey = CatalogKeys.normalize(m.groupValues[1])
            val g = structuredGenres.firstOrNull { CatalogKeys.normalize(it.en) == genreKey }
            if (g != null) return "第${m.groupValues[2]}${g.zh}"
        }
        keyTitleRegex.matchEntire(clean)?.let { m ->
            val genreKey = CatalogKeys.normalize(m.groupValues[1])
            val g = structuredGenres.firstOrNull { CatalogKeys.normalize(it.en) == genreKey }
            if (g != null) {
                val acc = when (m.groupValues[3].lowercase(Locale.ROOT)) {
                    "flat" -> "降"
                    "sharp" -> "升"
                    else -> ""
                }
                val mode = if (m.groupValues[4].lowercase(Locale.ROOT) == "major") "大" else "小"
                return "$acc${m.groupValues[2].uppercase(Locale.ROOT)}${mode}调${g.zh}"
            }
        }
        val stripped = leadingCountRegex.replace(clean, "")
        val cleanKey = CatalogKeys.normalize(stripped)
        val bare = structuredGenres.firstOrNull { gp ->
            CatalogKeys.normalize(gp.en) == cleanKey || gp.enPatterns.any { CatalogKeys.normalize(it) == cleanKey }
        }
        return bare?.zh.orEmpty()
    }

    private fun lookupPeople(phrase: String, dictionary: Dictionary?): List<PersonRecord> {
        val key = CatalogKeys.normalize(phrase)
        if (key.length < 2 || key in genericGenreOrEnsembleKeys) return emptyList()
        val out = ArrayList<PersonRecord>()
        val seenIds = HashSet<String>()

        // 1. Dictionary first (carries canonical composerId / performerId matching all 25k works!)
        if (dictionary != null && dictionary.possible(key)) {
            for (ref in dictionary.alias(key)) {
                if (ref.kind != "composer" && ref.kind != "performer") continue
                val uniq = "${ref.kind}:${ref.id}"
                if (!seenIds.add(uniq)) continue
                if (ref.kind == "composer") {
                    val c = dictionary.composer(ref.id) ?: continue
                    val staticMatch = staticPeople.byKey[CatalogKeys.normalize(c.name)]?.firstOrNull { it.kind == "composer" }
                        ?: staticPeople.byKey[CatalogKeys.normalize(c.name)]?.firstOrNull()
                    val zhName = staticMatch?.zhName ?: if (isHanText(phrase)) phrase else c.name
                    val keys = (staticMatch?.keys ?: emptySet()) + setOf(key, CatalogKeys.normalize(c.name))
                    out += PersonRecord(
                        id = c.id,
                        kind = "composer",
                        enName = c.name,
                        zhName = zhName,
                        enShort = deriveShortEnPerson(c.name),
                        zhShort = staticMatch?.zhShort ?: deriveShortZhPerson(zhName, c.name, "composer"),
                        keys = keys.filter { it.length >= 2 }.toSet(),
                    )
                } else {
                    val p = dictionary.performer(ref.id) ?: continue
                    val staticMatch = staticPeople.byKey[CatalogKeys.normalize(p.name)]?.firstOrNull { it.kind == "performer" }
                        ?: staticPeople.byKey[CatalogKeys.normalize(p.name)]?.firstOrNull()
                    val zhName = staticMatch?.zhName ?: if (isHanText(phrase)) phrase else p.name
                    val keys = (staticMatch?.keys ?: emptySet()) + setOf(key, CatalogKeys.normalize(p.name))
                    out += PersonRecord(
                        id = p.id,
                        kind = "performer",
                        enName = p.name,
                        zhName = zhName,
                        enShort = deriveShortEnPerson(p.name),
                        zhShort = staticMatch?.zhShort ?: deriveShortZhPerson(zhName, p.name, "performer"),
                        keys = keys.filter { it.length >= 2 }.toSet(),
                    )
                }
                if (out.size >= 8) break
            }
        }

        // 2. Static curated composers/performers fallback (works even without SQLite DB)
        val staticHits = staticPeople.byKey[key].orEmpty()
        for (rec in staticHits) {
            if (out.none { it.kind == rec.kind && CatalogKeys.normalize(it.enName) == CatalogKeys.normalize(rec.enName) }) {
                out += rec
            }
        }
        return out
    }

    private fun composerMatchesSpec(composer: PersonRecord?, spec: SupplementalWorkSpec): Boolean {
        if (composer == null) return false
        val enKey = CatalogKeys.normalize(composer.enName)
        return spec.composerTokens.any { tok ->
            val tk = CatalogKeys.normalize(tok)
            tk in composer.keys || enKey.contains(tk)
        }
    }

    private fun workRecordFromDict(w: Work, extraToken: String = ""): WorkRecord {
        val keys = linkedSetOf(CatalogKeys.normalize(w.name))
        if (extraToken.isNotBlank()) keys += CatalogKeys.normalize(extraToken)
        if (!w.catalogue.isNullOrBlank()) keys += CatalogKeys.normalize(w.catalogue)
        return WorkRecord(
            id = w.id,
            enName = w.name,
            zhName = if (isHanText(extraToken)) extraToken else w.name,
            catalogue = w.catalogue,
            composerId = w.composerId,
            keys = keys.filter { it.length >= 2 }.toSet(),
        )
    }

    private fun workRecordFromSup(spec: SupplementalWorkSpec, composerId: String?): WorkRecord {
        val keys = linkedSetOf<String>()
        keys += CatalogKeys.normalize(spec.enName)
        keys += CatalogKeys.normalize(spec.zhName)
        spec.altEnNames.forEach { keys += CatalogKeys.normalize(it) }
        spec.aliases.forEach { keys += CatalogKeys.normalize(it) }
        spec.catalogue?.let { keys += CatalogKeys.normalize(it) }
        return WorkRecord(
            id = spec.id,
            enName = spec.enName,
            zhName = spec.zhName,
            catalogue = spec.catalogue,
            composerId = composerId,
            keys = keys.filter { it.length >= 2 }.toSet(),
        )
    }

    private fun lookupWorkByComposerAndCatalogue(
        composer: PersonRecord,
        catPrefix: String,
        catNum: String,
        catSub: String?,
        dictionary: Dictionary?,
    ): WorkRecord? {
        val fullTag = "$catPrefix$catNum${if (!catSub.isNullOrBlank()) "no$catSub" else ""}"
        val baseTag = "$catPrefix$catNum"
        val fullCatKey = CatalogKeys.normalize(fullTag)
        val baseCatKey = CatalogKeys.normalize(baseTag)

        // 1. Curated supplemental works first
        supplementalWorks.firstOrNull { spec ->
            composerMatchesSpec(composer, spec) && spec.catalogue != null &&
                (CatalogKeys.normalize(spec.catalogue) == fullCatKey || (catSub.isNullOrBlank() && CatalogKeys.normalize(spec.catalogue) == baseCatKey))
        }?.let { return workRecordFromSup(it, composer.id) }

        // 2. Full 25k-work offline dictionary O(1) lookup via `${composerId}|${tag}${num}`
        if (dictionary != null) {
            val tryKeys = if (!catSub.isNullOrBlank()) {
                listOf(CatalogKeys.normalize("${composer.id}|$fullTag"), CatalogKeys.normalize("${composer.id}|$baseTag"))
            } else {
                listOf(CatalogKeys.normalize("${composer.id}|$baseTag"))
            }
            for (lk in tryKeys) {
                if (!dictionary.possible(lk)) continue
                for (ref in dictionary.alias(lk)) {
                    if (ref.kind != "work") continue
                    val w = dictionary.work(ref.id)
                    if (w != null && w.composerId == composer.id) return workRecordFromDict(w)
                }
            }
        }
        return null
    }

    private fun lookupWorkByComposerAndStructured(
        composer: PersonRecord,
        parsed: ParsedStructuredWork,
        dictionary: Dictionary?,
    ): WorkRecord? {
        if (parsed.ordinal != null) {
            val genreCandidates = when (parsed.genre.en) {
                "Sonata" -> listOf("Piano Sonata", "Violin Sonata", "Cello Sonata", "Sonata")
                "Concerto" -> listOf("Piano Concerto", "Violin Concerto", "Cello Concerto", "Concerto")
                else -> listOf(parsed.genre.en)
            }
            for (gEn in genreCandidates) {
                val aliasKey = CatalogKeys.normalize("${gEn}No${parsed.ordinal}")
                supplementalWorks.firstOrNull { spec ->
                    composerMatchesSpec(composer, spec) &&
                        (CatalogKeys.normalize(spec.enName) == aliasKey || spec.aliases.any { CatalogKeys.normalize(it) == aliasKey })
                }?.let { return workRecordFromSup(it, composer.id) }

                if (dictionary != null && dictionary.possible(aliasKey)) {
                    val hits = dictionary.alias(aliasKey)
                        .filter { it.kind == "work" }
                        .mapNotNull { dictionary.work(it.id) }
                        .filter { it.composerId == composer.id }
                    if (hits.isNotEmpty()) {
                        val best = (parsed.keyEn?.let { ke -> hits.firstOrNull { it.name.contains(ke, ignoreCase = true) } })
                            ?: hits.firstOrNull { !it.catalogue.isNullOrBlank() }
                            ?: hits.first()
                        return workRecordFromDict(best)
                    }
                }
            }
            return null
        }

        // Unnumbered genre (+ optional key)
        supplementalWorks.firstOrNull { spec ->
            if (!composerMatchesSpec(composer, spec)) return@firstOrNull false
            val swEn = stripDiacritics(spec.enName).lowercase(Locale.ROOT)
            val genreMatch = swEn.contains(parsed.genre.en.lowercase(Locale.ROOT)) ||
                (parsed.genre.en == "Sonata" && swEn.contains("sonata")) ||
                (parsed.genre.en == "Concerto" && swEn.contains("concerto"))
            if (!genreMatch) return@firstOrNull false
            parsed.keyEn == null || swEn.contains(parsed.keyEn.lowercase(Locale.ROOT))
        }?.let { return workRecordFromSup(it, composer.id) }

        if (dictionary != null) {
            val tryAliases = ArrayList<String>()
            if (parsed.keyEn != null) {
                val forms = if (parsed.genre.en == "Sonata") listOf("Piano Sonata", "Sonata", "Violin Sonata", "Cello Sonata") else listOf(parsed.genre.en)
                forms.forEach { tryAliases += "$it in ${parsed.keyEn}" }
            }
            tryAliases += parsed.genre.en
            for (a in tryAliases) {
                val k = CatalogKeys.normalize(a)
                if (!dictionary.possible(k)) continue
                val hits = dictionary.alias(k)
                    .filter { it.kind == "work" }
                    .mapNotNull { dictionary.work(it.id) }
                    .filter { it.composerId == composer.id }
                if (hits.size == 1) return workRecordFromDict(hits.first())
            }
        }
        return null
    }

    private fun extractMovement(text: String): ExtractedMovement? {
        movementZhRegex.find(text)?.let { zm ->
            val n = parseChineseOrArabicNumber(zm.groupValues[1])
            if (n != null && n in 1..30) {
                val orig = zm.value.replace(Regex("""\s+"""), "")
                val rem = (text.substring(0, zm.range.first) + " " + text.substring(zm.range.last + 1))
                    .replace(Regex("""\s+"""), " ").trim()
                return ExtractedMovement(orig, "Movement $n", CatalogKeys.normalize(orig), rem)
            }
        }
        movementEnRegex.find(text)?.let { em ->
            val raw = em.groupValues[1].lowercase(Locale.ROOT)
            val n = raw.toIntOrNull() ?: romanToInt[raw]
            if (n != null && n in 1..30) {
                val rem = (text.substring(0, em.range.first) + " " + text.substring(em.range.last + 1))
                    .replace(Regex("""\s+"""), " ").trim()
                return ExtractedMovement("第${n}乐章", "Movement $n", CatalogKeys.normalize("movement$n"), rem)
            }
        }
        return null
    }

    private fun canonicalPersonKey(p: PersonRecord): String = CatalogKeys.normalize(stripDiacritics(p.enName))

    private fun isKnownPersonToken(phrase: String, dictionary: Dictionary?): Boolean =
        lookupPeople(phrase, dictionary).isNotEmpty()

    private fun isResolvableHanRemainder(rem: String, dictionary: Dictionary?): Boolean {
        if (rem.isEmpty()) return false
        val expanded = expandChineseShorthands(rem)
        if (parseStructuredWorkPhrase(expanded, allowBareGenre = true) != null) return true
        val pk = CatalogKeys.normalize(expanded)
        if (supplementalWorks.any { s -> CatalogKeys.normalize(s.enName) == pk || CatalogKeys.normalize(s.zhName) == pk || s.aliases.any { CatalogKeys.normalize(it) == pk } }) {
            return true
        }
        if (dictionary != null && dictionary.possible(pk) && dictionary.alias(pk).any { it.kind == "work" }) return true
        if (isKnownPersonToken(rem, dictionary)) return true
        if (hanOnlyTokenRegex.matches(rem)) {
            for (len in minOf(rem.length - 2, 8) downTo 2) {
                if (isKnownPersonToken(rem.substring(0, len), dictionary) &&
                    isResolvableHanRemainder(rem.substring(len), dictionary)
                ) return true
            }
        }
        return false
    }

    private fun splitGluedHanTokens(tokens: List<String>, dictionary: Dictionary?): List<String> {
        val out = ArrayList<String>(tokens.size)
        for (tok in tokens) {
            val pk = CatalogKeys.normalize(tok)
            val wholeStruct = parseStructuredWorkPhrase(tok)
            val alreadyKnown = lookupPeople(tok, dictionary).isNotEmpty() ||
                (wholeStruct != null && wholeStruct.second.isEmpty()) ||
                supplementalWorks.any { s -> CatalogKeys.normalize(s.enName) == pk || CatalogKeys.normalize(s.zhName) == pk || s.aliases.any { CatalogKeys.normalize(it) == pk } }
            if (!hanOnlyTokenRegex.matches(tok) || alreadyKnown) {
                out += tok
                continue
            }
            var splitParts: List<String>? = null
            for (len in minOf(tok.length - 2, 8) downTo 2) {
                val head = tok.substring(0, len)
                val tail = tok.substring(len)
                if (isKnownPersonToken(head, dictionary) && isResolvableHanRemainder(tail, dictionary)) {
                    splitParts = listOf(head) + splitGluedHanTokens(listOf(tail), dictionary)
                    break
                }
            }
            if (splitParts != null) out += splitParts else out += tok
        }
        return out
    }

    private fun parseStructuredWorkPhrase(text: String, allowBareGenre: Boolean = false): Pair<ParsedStructuredWork, String>? {
        val zhM = zhGenreRegex.find(text)
        if (zhM != null) {
            val accZh = zhM.groupValues[1]
            val noteZh = zhM.groupValues[2]
            val modeZh = zhM.groupValues[3]
            val ordBefore = zhM.groupValues[4]
            val genreStr = zhM.groupValues[5]
            val ordAfter = zhM.groupValues[6]
            val genre = structuredGenres.firstOrNull { genreStr in it.zhPatterns }
            if (genre != null) {
                val ordStr = ordBefore.ifEmpty { ordAfter }
                val ordinal = if (ordStr.isNotEmpty()) parseChineseOrArabicNumber(ordStr) else null
                var keyEn: String? = null
                var keyZh: String? = null
                if (noteZh.isNotEmpty() && modeZh.isNotEmpty()) {
                    val accEn = when (accZh) { "降" -> "-flat"; "升" -> "-sharp"; else -> "" }
                    keyEn = "${noteZh.uppercase(Locale.ROOT)}$accEn ${if (modeZh == "大") "major" else "minor"}"
                    keyZh = "$accZh${noteZh.uppercase(Locale.ROOT)}${modeZh}调"
                }
                val isSpecificInstrumentGenre = genre.zh.length >= 4
                val beforeChar = text.getOrNull(zhM.range.first - 1)
                val isPartOfCompound = ordBefore.isEmpty() && noteZh.isEmpty() && beforeChar != null && beforeChar in '\u3400'..'\u9FFF'
                val isStandaloneBare = allowBareGenre && text.trim() == zhM.value.trim()
                if (!isPartOfCompound && (ordinal != null || keyEn != null || isSpecificInstrumentGenre || isStandaloneBare)) {
                    val remaining = (text.substring(0, zhM.range.first) + " " + text.substring(zhM.range.last + 1))
                        .replace(Regex("""\s+"""), " ")
                        .trim()
                    return ParsedStructuredWork(genre, ordinal, keyEn, keyZh) to remaining
                }
            }
        }

        val stripped = stripDiacritics(text)
        val enM = enGenreRegex.find(stripped)
        if (enM != null) {
            val gKey = CatalogKeys.normalize(enM.groupValues[1])
            val genre = structuredGenres.firstOrNull { gp -> gp.enPatterns.any { CatalogKeys.normalize(it) == gKey } }
            if (genre != null) {
                val ordinal = enM.groupValues[2].toIntOrNull()
                val noteEn = enM.groupValues[3]
                val accEnRaw = enM.groupValues[4].lowercase(Locale.ROOT)
                val modeEn = enM.groupValues[5].lowercase(Locale.ROOT)
                var keyEn: String? = null
                var keyZh: String? = null
                if (noteEn.isNotEmpty() && modeEn.isNotEmpty()) {
                    val accEn = when (accEnRaw) { "flat" -> "-flat"; "sharp" -> "-sharp"; else -> "" }
                    val accZh = when (accEnRaw) { "flat" -> "降"; "sharp" -> "升"; else -> "" }
                    keyEn = "${noteEn.uppercase(Locale.ROOT)}$accEn $modeEn"
                    keyZh = "$accZh${noteEn.uppercase(Locale.ROOT)}${if (modeEn == "major") "大" else "小"}调"
                }
                if (ordinal != null || keyEn != null || genre.en.contains(' ')) {
                    val remaining = (stripped.substring(0, enM.range.first) + " " + stripped.substring(enM.range.last + 1))
                        .replace(Regex("""\s+"""), " ")
                        .trim()
                    return ParsedStructuredWork(genre, ordinal, keyEn, keyZh) to remaining
                }
            }
        }
        return null
    }

    private fun queryDedupeKey(q: String): String {
        val normalizedOrdinals = cnOrdinalReplaceRegex.replace(q) { m ->
            val n = parseChineseOrArabicNumber(m.groupValues[1])
            if (n != null) "第$n" else m.value
        }
        return CatalogKeys.normalize(normalizedOrdinals)
    }

    private fun dedupeQueries(list: List<String>, maxCount: Int): List<String> {
        val out = ArrayList<String>(maxCount)
        val seen = HashSet<String>()
        for (raw in list) {
            val clean = raw.replace(Regex("""\s+"""), " ").trim()
            val norm = queryDedupeKey(clean)
            if (clean.isEmpty() || norm.isEmpty() || !seen.add(norm)) continue
            out += clean
            if (out.size >= maxCount) break
        }
        return out
    }

    private fun joinTerms(vararg parts: String?): String =
        parts.filterNotNull().map(String::trim).filter(String::isNotEmpty).joinToString(" ").replace(Regex("""\s+"""), " ").trim()

    internal fun buildPlan(rawQuery: String, dictionary: Dictionary?): ClassicalSearchPlan {
        val original = rawQuery.trim()
        val emptyList = if (original.isEmpty()) emptyList() else listOf(original)
        val emptyPlan = ClassicalSearchPlan(
            original = original,
            isClassical = false,
            allVariants = emptyList,
            byPlatform = mapOf(
                ClassicalSearchPlatform.BILIBILI to emptyList,
                ClassicalSearchPlatform.NETEASE to emptyList,
                ClassicalSearchPlatform.YOUTUBE to emptyList,
                ClassicalSearchPlatform.QQ to emptyList,
            ),
            relevanceKeys = emptyList(),
            composerKeys = emptyList(),
            workKeys = emptyList(),
            performerKeys = emptyList(),
        )
        if (original.isEmpty()) return emptyPlan

        var working = expandChineseShorthands(original)
        val extractedMvt = extractMovement(working)
        if (extractedMvt != null) {
            working = extractedMvt.remaining
        }
        var matchedComposer: PersonRecord? = null
        var matchedPerformer: PersonRecord? = null
        var matchedPerformerRawZh = ""
        var matchedPerformerAmbiguous = false
        var matchedWork: WorkRecord? = null
        var matchedCatPrefix = ""
        var matchedCatNum = ""
        var matchedCatSub: String? = null
        var matchedCatalogue = ""
        var structuredWork: ParsedStructuredWork? = null

        // Step 1: Extract catalogue number first
        val hobMatch = hobInlineRegex.find(working)
        if (hobMatch != null) {
            matchedCatPrefix = "hob${hobMatch.groupValues[1].lowercase(Locale.ROOT)}"
            matchedCatNum = hobMatch.groupValues[2]
            matchedCatalogue = "Hob. ${hobMatch.groupValues[1].uppercase(Locale.ROOT)}:$matchedCatNum"
            working = (working.substring(0, hobMatch.range.first) + " " + working.substring(hobMatch.range.last + 1))
                .replace(Regex("""\s+"""), " ").trim()
        } else {
            val catMatch = catalogueInlineRegex.find(working)
            if (catMatch != null) {
                matchedCatPrefix = catMatch.groupValues[1]
                matchedCatNum = catMatch.groupValues[2]
                matchedCatSub = catMatch.groupValues[3].takeIf(String::isNotBlank)
                matchedCatalogue = formatPrettyCatalogue(matchedCatPrefix, matchedCatNum, matchedCatSub)
                working = (working.substring(0, catMatch.range.first) + " " + working.substring(catMatch.range.last + 1))
                    .replace(Regex("""\s+"""), " ").trim()
            }
        }

        fun lookupComposerByToken(tok: String): PersonRecord? =
            lookupPeople(tok, dictionary).firstOrNull { it.kind == "composer" }

        // Step 2: Check unambiguous whole-phrase famous work (e.g. "交响练习曲", "哥德堡变奏曲", "Winterreise")
        if (matchedCatalogue.isEmpty() && working.isNotEmpty()) {
            val wKey = CatalogKeys.normalize(working)
            val supUnique = supplementalWorks.firstOrNull { spec ->
                spec.uniqueTitle && (CatalogKeys.normalize(spec.enName) == wKey ||
                    CatalogKeys.normalize(spec.zhName) == wKey ||
                    spec.aliases.any { CatalogKeys.normalize(it) == wKey })
            }
            if (supUnique != null) {
                matchedComposer = supUnique.composerTokens.firstNotNullOfOrNull(::lookupComposerByToken)
                matchedWork = workRecordFromSup(supUnique, matchedComposer?.id)
                if (!supUnique.catalogue.isNullOrBlank()) matchedCatalogue = supUnique.catalogue
            }
        }

        // Step 3: Collect ALL person candidates first, then assign composer/performer roles cleanly
        val unmatchedTokens = ArrayList<String>()
        if (matchedWork == null) {
            val tokens = splitGluedHanTokens(splitSmartTokens(working), dictionary)
            val claimed = BooleanArray(tokens.size)
            val consumed = BooleanArray(tokens.size)

            data class PersonCand(
                val start: Int,
                val span: Int,
                val phrase: String,
                val composer: PersonRecord?,
                val performer: PersonRecord?,
                val ambiguous: Boolean,
            )
            val candidates = ArrayList<PersonCand>()
            for (i in tokens.indices) {
                if (claimed[i]) continue
                for (span in 3 downTo 1) {
                    if (i + span > tokens.size) continue
                    if ((i until i + span).any { claimed[it] }) continue
                    val phrase = tokens.subList(i, i + span).joinToString(" ")
                    val hits = lookupPeople(phrase, dictionary)
                    if (hits.isEmpty()) continue
                    val comp = hits.firstOrNull { it.kind == "composer" }
                    val perf = hits.firstOrNull { it.kind == "performer" }
                    if (comp != null || perf != null) {
                        val distinctNames = hits.map(::canonicalPersonKey).toSet()
                        candidates += PersonCand(i, span, phrase, comp, perf, distinctNames.size > 1)
                        for (k in i until i + span) claimed[k] = true
                        break
                    }
                }
            }

            val used = HashSet<Int>()
            val usedPersonKeys = HashSet<String>()
            fun isCoreComposer(c: PersonRecord?) = c != null && CatalogKeys.normalize(c.enName) in coreComposerKeys

            candidates.forEachIndexed { idx, c ->
                if (matchedComposer == null && c.composer != null && c.performer == null) {
                    matchedComposer = c.composer
                    usedPersonKeys += canonicalPersonKey(c.composer)
                    used += idx
                }
            }
            candidates.forEachIndexed { idx, c ->
                if (idx in used) return@forEachIndexed
                if (matchedComposer == null && isCoreComposer(c.composer)) {
                    matchedComposer = c.composer!!
                    usedPersonKeys += canonicalPersonKey(c.composer)
                    used += idx
                }
            }
            candidates.forEachIndexed { idx, c ->
                if (idx in used) return@forEachIndexed
                if (matchedPerformer == null && c.performer != null) {
                    val pk = canonicalPersonKey(c.performer)
                    if (pk in usedPersonKeys) {
                        used += idx
                        return@forEachIndexed
                    }
                    matchedPerformer = c.performer
                    matchedPerformerAmbiguous = c.ambiguous
                    if (isHanText(c.phrase)) matchedPerformerRawZh = c.phrase
                    usedPersonKeys += pk
                    used += idx
                }
            }
            candidates.forEachIndexed { idx, c ->
                if (idx in used) return@forEachIndexed
                if (matchedComposer == null && c.composer != null) {
                    val ck = canonicalPersonKey(c.composer)
                    if (ck !in usedPersonKeys) {
                        matchedComposer = c.composer
                        usedPersonKeys += ck
                    }
                    used += idx
                }
            }
            candidates.forEachIndexed { idx, c ->
                if (idx in used) return@forEachIndexed
                if (
                    (c.composer != null && canonicalPersonKey(c.composer) in usedPersonKeys) ||
                    (c.performer != null && canonicalPersonKey(c.performer) in usedPersonKeys)
                ) {
                    used += idx
                }
            }
            for (idx in used) {
                val c = candidates[idx]
                for (k in c.start until c.start + c.span) consumed[k] = true
            }

            if (matchedComposer == null && matchedCatPrefix.isNotEmpty()) {
                val base = if (matchedCatPrefix.lowercase(Locale.ROOT).startsWith("hob")) "hob" else matchedCatPrefix.lowercase(Locale.ROOT)
                catalogueOwnerPrefix[base]?.let { matchedComposer = lookupComposerByToken(it) }
            }

            val leftoverTokens = tokens.filterIndexed { idx, _ -> !consumed[idx] }
            val leftoverText = leftoverTokens.joinToString(" ").trim()

            if (leftoverText.isNotEmpty()) {
                fun tryWorkLookup(phrase: String): WorkRecord? {
                    val pk = CatalogKeys.normalize(phrase)
                    if (pk.length < 2) return null
                    // 1. Check supplemental works strictly scoped by matchedComposer if present
                    val supHits = supplementalWorks.filter { spec ->
                        CatalogKeys.normalize(spec.enName) == pk ||
                            CatalogKeys.normalize(spec.zhName) == pk ||
                            spec.aliases.any { CatalogKeys.normalize(it) == pk }
                    }
                    if (supHits.isNotEmpty()) {
                        if (matchedComposer != null) {
                            supHits.firstOrNull { composerMatchesSpec(matchedComposer, it) }?.let {
                                return workRecordFromSup(it, matchedComposer!!.id)
                            }
                            return null
                        }
                        val uniq = supHits.firstOrNull { it.uniqueTitle } ?: supHits.singleOrNull()
                        if (uniq != null) {
                            val cid = uniq.composerTokens.firstNotNullOfOrNull(::lookupComposerByToken)?.id
                            return workRecordFromSup(uniq, cid)
                        }
                        return null
                    }
                    // 2. Check dictionary works strictly scoped by matchedComposer if present
                    if (dictionary != null && dictionary.possible(pk)) {
                        val dictWorks = dictionary.alias(pk)
                            .filter { it.kind == "work" }
                            .mapNotNull { dictionary.work(it.id) }
                        if (dictWorks.isNotEmpty()) {
                            if (matchedComposer != null) {
                                return dictWorks.firstOrNull { it.composerId == matchedComposer!!.id }
                                    ?.let { workRecordFromDict(it, phrase) }
                            }
                            val distinctComposers = dictWorks.mapNotNull { it.composerId }.toSet()
                            if (dictWorks.size == 1 || distinctComposers.size == 1) {
                                return workRecordFromDict(dictWorks.first(), phrase)
                            }
                        }
                    }
                    return null
                }

                val wholeLeftover = tryWorkLookup(leftoverText)
                if (wholeLeftover != null) {
                    matchedWork = wholeLeftover
                } else {
                    val struct = parseStructuredWorkPhrase(leftoverText, allowBareGenre = (matchedComposer != null || matchedPerformer != null))
                    if (struct != null) {
                        structuredWork = struct.first
                        if (struct.second.isNotEmpty()) {
                            val remWork = tryWorkLookup(struct.second)
                            if (remWork != null) matchedWork = remWork
                            else unmatchedTokens += splitSmartTokens(struct.second)
                        }
                    } else {
                        var i = 0
                        while (i < leftoverTokens.size) {
                            var found = false
                            for (span in 3 downTo 1) {
                                if (i + span > leftoverTokens.size) continue
                                val sub = leftoverTokens.subList(i, i + span).joinToString(" ")
                                val w = tryWorkLookup(sub)
                                if (w != null) {
                                    matchedWork = w
                                    i += span - 1
                                    found = true
                                    break
                                }
                            }
                            if (!found) unmatchedTokens += leftoverTokens[i]
                            i += 1
                        }
                    }
                }
            }
        }

        // Step 4: Resolve canonical work from (composer + catalogue) or (composer + structured)
        if (matchedWork == null && matchedComposer != null && matchedCatPrefix.isNotEmpty() && matchedCatNum.isNotEmpty()) {
            matchedWork = lookupWorkByComposerAndCatalogue(matchedComposer!!, matchedCatPrefix, matchedCatNum, matchedCatSub, dictionary)
        }
        if (matchedWork == null && matchedComposer != null && structuredWork != null) {
            matchedWork = lookupWorkByComposerAndStructured(matchedComposer!!, structuredWork!!, dictionary)
        }

        if (matchedWork != null) {
            if (matchedComposer == null && !matchedWork!!.composerId.isNullOrBlank()) {
                val cid = matchedWork!!.composerId!!
                val c = dictionary?.composer(cid)
                if (c != null) {
                    val zh = deriveShortZhPerson(c.name, c.name, "composer")
                    matchedComposer = PersonRecord(
                        id = c.id,
                        kind = "composer",
                        enName = c.name,
                        zhName = zh,
                        enShort = deriveShortEnPerson(c.name),
                        zhShort = zh,
                        keys = setOf(CatalogKeys.normalize(c.name), CatalogKeys.normalize(zh)),
                    )
                }
            }
            if (matchedCatalogue.isEmpty() && !matchedWork!!.catalogue.isNullOrBlank()) {
                val cm = catalogueInlineRegex.find(matchedWork!!.catalogue!!)
                matchedCatalogue = if (cm != null) {
                    formatPrettyCatalogue(cm.groupValues[1], cm.groupValues[2], cm.groupValues[3].takeIf(String::isNotBlank))
                } else {
                    matchedWork!!.catalogue!!
                }
            }
        }

        if (matchedComposer == null && matchedPerformer == null && matchedWork == null && matchedCatalogue.isEmpty() && structuredWork == null) {
            return emptyPlan
        }

        // Step 5: Build concise, platform-tailored search variants
        val isSinglePersonOnly = matchedWork == null && matchedCatalogue.isEmpty() && structuredWork == null &&
            extractedMvt == null && unmatchedTokens.isEmpty() && ((matchedComposer != null) xor (matchedPerformer != null))

        val composerEn = matchedComposer?.let {
            if (isSinglePersonOnly) stripDiacritics(it.enName) else it.enShort
        }.orEmpty()
        val composerZh = matchedComposer?.zhShort.orEmpty()
        val performerEn = matchedPerformer?.let {
            if (isSinglePersonOnly && !matchedPerformerAmbiguous) stripDiacritics(it.enName) else it.enShort
        }.orEmpty()
        val performerZh = matchedPerformer?.let {
            matchedPerformerRawZh.ifEmpty { it.zhShort }
        }.orEmpty()

        val effectiveCat = matchedCatalogue.ifEmpty { matchedWork?.catalogue.orEmpty() }
        val sup = supplementalWorks.firstOrNull { spec ->
            if (matchedComposer != null && !composerMatchesSpec(matchedComposer, spec)) return@firstOrNull false
            val catMatch = effectiveCat.isNotEmpty() && spec.catalogue != null &&
                CatalogKeys.normalize(spec.catalogue) == CatalogKeys.normalize(effectiveCat)
            val nameMatch = matchedWork != null &&
                (CatalogKeys.normalize(spec.enName) == CatalogKeys.normalize(matchedWork!!.enName) ||
                    spec.aliases.any { CatalogKeys.normalize(it) == CatalogKeys.normalize(matchedWork!!.enName) })
            catMatch || nameMatch
        }

        var workEnPrimary = ""
        var workEnAlt = ""
        var workZh = ""
        when {
            sup != null -> {
                workEnPrimary = stripDiacritics(sup.enName)
                workEnAlt = sup.altEnNames.firstOrNull()?.let(::stripDiacritics).orEmpty()
                workZh = sup.zhName
            }
            matchedWork != null -> {
                workEnPrimary = conciseEnWorkTitle(matchedWork!!.enName)
                workZh = if (isHanText(matchedWork!!.zhName)) matchedWork!!.zhName else conciseZhFromEnWorkTitle(matchedWork!!.enName)
            }
            structuredWork != null -> {
                val sw = structuredWork!!
                if (sw.ordinal != null) {
                    workEnPrimary = "${sw.genre.en} No. ${sw.ordinal}"
                    workZh = "第${sw.ordinal}${sw.genre.zh}"
                } else if (sw.keyEn != null && sw.keyZh != null) {
                    workEnPrimary = "${sw.genre.en} in ${sw.keyEn}"
                    workZh = "${sw.keyZh}${sw.genre.zh}"
                } else {
                    workEnPrimary = if (matchedCatalogue.isEmpty()) bareZhGenrePluralEn[sw.genre.zh] ?: sw.genre.en else sw.genre.en
                    workZh = sw.genre.zh
                }
            }
        }

        val isGenericEn = workEnPrimary.isNotEmpty() && genericWorkEnRegex.matches(workEnPrimary.trim())
        val isGenericZh = workZh.isNotEmpty() && genericWorkZhRegex.matches(workZh.trim())
        val extraTail = unmatchedTokens.filterNot { it.matches(Regex("""(?i)^no\.?\s*\d+$""")) }.joinToString(" ")
        val mvtZh = extractedMvt?.movementZh.orEmpty()
        val mvtEn = extractedMvt?.movementEn.orEmpty()

        // Avoid expanding non-classical pop artists from the large dictionary (e.g. "周杰伦 晴天")
        // when no work/catalogue/movement or curated classical entity pair is present.
        fun isCuratedPerson(p: PersonRecord?): Boolean =
            p != null && staticPeople.byKey.values.any { list -> list.any { canonicalPersonKey(it) == canonicalPersonKey(p) } }
        val allowPartialPersonTranslation =
            matchedWork != null || matchedCatalogue.isNotEmpty() || structuredWork != null || extractedMvt != null ||
            (matchedComposer != null && matchedPerformer != null) ||
            isCuratedPerson(matchedComposer) || isCuratedPerson(matchedPerformer)

        val zhTitleQuery = when {
            isSinglePersonOnly -> if (isHanText(original)) "" else joinTerms(composerZh, performerZh)
            workZh.isNotEmpty() -> joinTerms(performerZh, composerZh, workZh, if (isGenericZh) matchedCatalogue else "", mvtZh, extraTail)
            allowPartialPersonTranslation && (composerZh.isNotEmpty() || performerZh.isNotEmpty()) -> joinTerms(performerZh, composerZh, matchedCatalogue, mvtZh, extraTail)
            else -> ""
        }
        val zhCatalogueQuery = if (!isSinglePersonOnly && matchedCatalogue.isNotEmpty() && (composerZh.isNotEmpty() || performerZh.isNotEmpty())) {
            joinTerms(performerZh, composerZh, matchedCatalogue, mvtZh, extraTail)
        } else ""
        val enTitleQuery = when {
            isSinglePersonOnly -> joinTerms(composerEn, performerEn)
            workEnPrimary.isNotEmpty() -> joinTerms(performerEn, composerEn, workEnPrimary, if (isGenericEn) matchedCatalogue else "", mvtEn, extraTail)
            allowPartialPersonTranslation && (composerEn.isNotEmpty() || performerEn.isNotEmpty()) -> joinTerms(performerEn, composerEn, matchedCatalogue, mvtEn, extraTail)
            else -> ""
        }
        val enAltTitleQuery = if (!isSinglePersonOnly && workEnAlt.isNotEmpty()) {
            joinTerms(performerEn, composerEn, workEnAlt, mvtEn, extraTail)
        } else ""
        val enCatalogueQuery = if (!isSinglePersonOnly && matchedCatalogue.isNotEmpty() && (composerEn.isNotEmpty() || performerEn.isNotEmpty())) {
            joinTerms(performerEn, composerEn, matchedCatalogue, mvtEn, extraTail)
        } else ""

        val origIsHan = isHanText(original)
        val biliCandidates = if (origIsHan) {
            listOf(original, zhTitleQuery, enTitleQuery, enCatalogueQuery, zhCatalogueQuery)
        } else {
            listOf(original, zhTitleQuery, enTitleQuery, enCatalogueQuery, enAltTitleQuery)
        }
        val ytEnOnly = dedupeQueries(listOf(enTitleQuery, enAltTitleQuery, enCatalogueQuery), 3)
        val ytCandidates = if (origIsHan) {
            if (ytEnOnly.size >= 2) ytEnOnly else ytEnOnly + original
        } else {
            listOf(original, enTitleQuery, enAltTitleQuery, enCatalogueQuery)
        }
        val neteaseCandidates = if (origIsHan) {
            listOf(original, zhTitleQuery, enTitleQuery, enCatalogueQuery, zhCatalogueQuery)
        } else {
            listOf(original, enTitleQuery, zhTitleQuery, enCatalogueQuery, enAltTitleQuery)
        }

        val bilibili = dedupeQueries(biliCandidates, 3)
        val youtube = dedupeQueries(ytCandidates, 3)
        val netease = dedupeQueries(neteaseCandidates, 3)
        val qq = dedupeQueries(neteaseCandidates, 3)
        val allVariants = dedupeQueries(
            listOf(original, zhTitleQuery, enTitleQuery, enAltTitleQuery, enCatalogueQuery, zhCatalogueQuery),
            6,
        )

        val composerKeys = linkedSetOf<String>()
        matchedComposer?.let { c ->
            composerKeys += c.keys
            if (composerEn.isNotEmpty()) composerKeys += CatalogKeys.normalize(composerEn)
            if (composerZh.isNotEmpty()) composerKeys += CatalogKeys.normalize(composerZh)
        }
        val performerKeys = linkedSetOf<String>()
        matchedPerformer?.let { p ->
            performerKeys += p.keys
            if (performerEn.isNotEmpty()) performerKeys += CatalogKeys.normalize(performerEn)
            if (performerZh.isNotEmpty()) performerKeys += CatalogKeys.normalize(performerZh)
        }
        val workKeys = linkedSetOf<String>()
        matchedWork?.let { workKeys += it.keys }
        sup?.aliases?.forEach { workKeys += CatalogKeys.normalize(it) }
        if (workEnPrimary.isNotEmpty()) workKeys += CatalogKeys.normalize(workEnPrimary)
        if (workEnAlt.isNotEmpty()) workKeys += CatalogKeys.normalize(workEnAlt)
        if (workZh.isNotEmpty()) workKeys += CatalogKeys.normalize(workZh)
        if (matchedCatalogue.isNotEmpty()) workKeys += CatalogKeys.normalize(matchedCatalogue)
        extractedMvt?.movementKey?.let { workKeys += it }

        val cleanCompKeys = composerKeys.filter { it.length >= 2 }
        val cleanPerfKeys = performerKeys.filter { it.length >= 2 }
        val cleanWorkKeys = workKeys.filter { it.length >= 2 }
        val relKeys = (cleanCompKeys + cleanPerfKeys + cleanWorkKeys).distinct()

        return ClassicalSearchPlan(
            original = original,
            isClassical = allVariants.size > 1,
            allVariants = allVariants,
            byPlatform = mapOf(
                ClassicalSearchPlatform.BILIBILI to bilibili,
                ClassicalSearchPlatform.NETEASE to netease,
                ClassicalSearchPlatform.YOUTUBE to youtube,
                ClassicalSearchPlatform.QQ to qq,
            ),
            relevanceKeys = relKeys,
            composerKeys = cleanCompKeys,
            workKeys = cleanWorkKeys,
            performerKeys = cleanPerfKeys,
        )
    }

    private val origTokenSplitRegex = Regex("""[\s,，、；;：:·•/\\|()（）\[\]【】《》「」]+""")

    fun relevanceAdjustment(
        title: String,
        artist: String,
        album: String,
        plan: ClassicalSearchPlan,
        variantIndex: Int,
    ): Int {
        if (!plan.isClassical || plan.relevanceKeys.isEmpty()) return 0
        val haystack = CatalogKeys.normalize("$title $artist $album")
        if (haystack.isEmpty()) return 0
        val orig = plan.original.trim()
        val origKey = CatalogKeys.normalize(orig)
        val hasOriginalWhole = origKey.length >= 2 && haystack.contains(origKey)
        val origTokens = orig.split(origTokenSplitRegex)
            .map(CatalogKeys::normalize)
            .filter { it.length >= 2 }
        val matchedOrigTokens = origTokens.count { haystack.contains(it) }
        val origTokenBonus = (matchedOrigTokens * 16).coerceAtMost(48) +
            if (origTokens.size > 1 && matchedOrigTokens == origTokens.size) 20 else 0

        val hasComposer = plan.composerKeys.any { haystack.contains(it) }
        val hasWork = plan.workKeys.any { haystack.contains(it) }
        val hasPerformer = plan.performerKeys.any { haystack.contains(it) }

        var bonus = maxOf(if (hasOriginalWhole) 36 else 0, origTokenBonus)
        if (hasComposer) bonus += 24
        if (hasWork) bonus += 28
        if (hasPerformer) bonus += 24
        if (!hasComposer && !hasWork && !hasPerformer && !hasOriginalWhole && matchedOrigTokens == 0) {
            // Demote zero-relevance fuzzy recall noise from BOTH primary and expanded queries
            // so genuine classical recordings in expanded variants always outrank unrelated videos.
            bonus -= 180
        }
        return bonus
    }
}
