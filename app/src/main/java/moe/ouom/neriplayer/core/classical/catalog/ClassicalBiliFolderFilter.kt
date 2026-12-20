package moe.ouom.neriplayer.core.classical.catalog

/**
 * Heuristic filter that excludes Bilibili favorite folders clearly unrelated to classical music
 * (e.g., gaming, anime, cooking, coding, tech, fitness, vlogs) while preserving classical,
 * general music, or ambiguous folders unless their cached contents have zero classical signal.
 */
internal object ClassicalBiliFolderFilter {
    private val positiveKeywords = Regex(
        """(?i)(古典|交响|交響|钢琴|鋼琴|小提琴|大提琴|中提琴|长笛|長笛|双簧管|單簧管|单簧管|圆号|管风琴|羽管键琴|协奏|協奏|奏鸣|奏鳴|室内乐|室內樂|四重奏|三重奏|五重奏|歌剧|歌劇|合唱|艺术歌曲|藝術歌曲|弥撒|彌撒|安魂曲|康塔塔|赋格|賦格|前奏曲|夜曲|练习曲|練習曲|狂想曲|幻想曲|变奏曲|變奏曲|组曲|組曲|序曲|弦乐|弦樂|管弦|爱乐|愛樂|乐团|樂團|指挥|指揮|独奏|獨奏|音乐|音樂|乐谱|樂譜|录音|錄音|唱片|音乐会|音樂會|现场|現場|演奏|演繹|演绎|曲目|曲库|巴赫|贝多芬|貝多芬|莫扎特|莫札特|肖邦|蕭邦|勃拉姆斯|布拉姆斯|马勒|馬勒|舒伯特|舒曼|李斯特|柴可夫斯基|老柴|拉赫|德彪西|拉威尔|拉威爾|瓦格纳|瓦格納|海顿|海頓|亨德尔|韓德爾|维瓦尔第|韋瓦第|门德尔松|德沃夏克|西贝柳斯|肖斯塔科维奇|肖斯|普罗科菲耶夫|斯特拉文斯基|布鲁克纳|施特劳斯|威尔第|普契尼|斯卡拉蒂|福雷|斯克里亚宾|巴托克|格里格|埃尔加|施纳贝尔|菲舍尔|古尔德|霍洛维茨|里赫特|吉利尔斯|肯普夫|阿劳|鲁宾斯坦|富特文格勒|卡拉扬|托斯卡尼尼|伯恩斯坦|切利比达克|穆拉文斯基|海菲兹|奥伊斯特拉赫|梅纽因|卡萨尔斯|罗斯特罗波维奇|\b(?:classical|piano|violin|cello|viola|symphony|concerto|sonata|quartet|trio|quintet|chamber|opera|choir|chorus|requiem|mass|cantata|fugue|prelude|nocturne|etude|rhapsody|fantasia|suite|overture|orchestra|philharmonic|conductor|recital|recording|music|score|bach|beethoven|mozart|chopin|brahms|mahler|schubert|schumann|liszt|tchaikovsky|rachmanin|debussy|ravel|wagner|haydn|handel|vivaldi|mendelssohn|dvorak|sibelius|shostakovich|prokofiev|stravinsky|bruckner|strauss|verdi|puccini|scarlatti|faure|scriabin|bartok|grieg|elgar|fischer|schnabel|gould|horowitz|richter|gilels|kempff|arrau|rubinstein|furtwangler|karajan|toscanini|bernstein|heifetz|oistrakh|casals|rostropovich)\b)"""
    )

    // Some entertainment series use only character names in their folder titles.
    private val entertainmentSeries = Regex(
        """(?i)(?:道道子|理理美|道理公寓|是[，, ]*(?:首相|大臣)|[读讀][书書][会會]|v圈|虚拟主播|虛擬主播)"""
    )

    private val negativeFolderKeywords = Regex(
        """(?i)(游戏|遊戲|电竞|電競|实况|實況|攻略|通关|通關|速通|动漫|動漫|番剧|番劇|二次元|国创|國創|鬼畜|搞笑|沙雕|整活|美食|做饭|做飯|菜谱|菜譜|烘焙|探店|吃播|下厨|料理|教程|编程|編程|代码|代碼|开发|開發|算法|前端|后端|全栈|运维|开源|開源|软件|軟件|硬件|数码|數碼|科技|评测|評測|开箱|開箱|装机|裝機|极客|極客|手机|手機|电脑|電腦|摄影|攝影|剪辑|剪輯|后期|设计|設計|影视|影視|电影|電影|剧集|劇集|美剧|日剧|韩剧|解说|解說|综艺|綜藝|相声|相聲|小品|脱口秀|体育|體育|足球|篮球|籃球|羽毛球|网球|乒乓|健身|运动|運動|减脂|瑜伽|跑步|旅游|旅遊|旅行|出行|自驾|穿搭|美妆|美妝|护肤|護膚|发型|购物|購物|好物|种草|種草|拔草|测评|萌宠|萌寵|猫咪|貓咪|吸猫|狗狗|宠物|寵物|汽车|汽車|机车|機車|骑行|装修|裝修|家居|收纳|生活|日常|职场|職場|面试|面試|简历|考研|考公|考证|英语|英語|日语|日語|法语|德语|学习|學習|网课|科普|新闻|新聞|时政|财经|財經|理财|理財|股票|基金|投资|医学|醫學|养生|養生|法律|小说|小說|漫画|漫畫|绘画|繪畫|画画|板绘|手工|模型|手办|高达|舞蹈|宅舞|翻跳|街舞|素材|壁纸|壁紙|表情包|工具|资源|資源|软件分享|备份|備份|买买买|剁手|原神|崩铁|星铁|绝区零|明日方舟|王者|英雄联盟|和平精英|我的世界|塞尔达|宝可梦|老头环|黑神话|博德之门|\b(?:game|gaming|esports|anime|manga|acg|food|cooking|recipe|coding|programming|python|java|rust|golang|linux|windows|android|ios|tech|gadget|review|vlog|fitness|workout|gym|travel|fashion|makeup|beauty|shopping|pets|cat|dog|car|movie|film|drama|comedy|news|finance|stock|study|english|japanese|tutorial|diy|minecraft|genshin|lol|dota|csgo|valorant|steam|switch|ps5|xbox|asmr|wallpaper)\b)"""
    )

    private val videoClassicalHint = Regex(
        """(?i)(古典|交响|交響|钢琴|鋼琴|小提琴|大提琴|协奏|協奏|奏鸣|奏鳴|室内乐|四重奏|歌剧|歌劇|弥撒|安魂曲|赋格|前奏曲|夜曲|练习曲|变奏曲|组曲|序曲|弦乐|管弦|爱乐|乐团|指挥|独奏|录音|唱片|音乐会|巴赫|贝多芬|莫扎特|肖邦|勃拉姆斯|马勒|舒伯特|舒曼|李斯特|柴可夫斯基|拉赫|德彪西|拉威尔|瓦格纳|海顿|亨德尔|维瓦尔第|门德尔松|德沃夏克|西贝柳斯|肖斯塔科维奇|普罗科菲耶夫|斯特拉文斯基|布鲁克纳|施特劳斯|(?<![a-z])(?:op\.?\s*\d|bwv\s*\d|kv?\.?\s*\d|hob\.|d\.?\s*\d{2,4})|\b(?:symphony|concerto|sonata|quartet|trio|quintet|opera|requiem|cantata|fugue|prelude|nocturne|etude|rhapsody|suite|overture|orchestra|philharmonic|piano|violin|cello|classical|bach|beethoven|mozart|chopin|brahms|mahler|schubert|schumann|liszt|tchaikovsky|rachmanin|debussy|ravel|wagner|haydn|handel|vivaldi|mendelssohn|dvorak|sibelius|shostakovich|prokofiev|bruckner|strauss)\b)"""
    )

    fun isObviouslyNonClassical(
        folderTitle: String,
        cachedVideoTitles: List<String> = emptyList(),
    ): Boolean {
        val title = folderTitle.trim()
        if (title.isEmpty()) return false
        if (positiveKeywords.containsMatchIn(title)) return false
        if (entertainmentSeries.containsMatchIn(title) || negativeFolderKeywords.containsMatchIn(title)) {
            return cachedVideoTitles.none { videoClassicalHint.containsMatchIn(it) }
        }
        // For neutral/generic folder titles (e.g., "默认收藏夹", "稍后再看", "收藏"), only exclude
        // if we have enough cached items (>= 6) and none of them have any classical music signal.
        if (cachedVideoTitles.size >= 6) {
            val hasClassical = cachedVideoTitles.any { videoClassicalHint.containsMatchIn(it) }
            if (!hasClassical) return true
        }
        return false
    }
}
