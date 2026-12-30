// Multilingual Classical Music Search & Platform-Aware Explore Query Expansion.
// - Resolves ANY classical input (composer + opus/BWV/K/D/S/WAB/RV/Hob, Chinese/English/German/French
//   work titles, numbered genres like "第9交响曲"/"拉三"/"贝九", tonal keys like "b小调奏鸣曲",
//   composer/performer combinations like "肯普夫 舒曼op13", or single artists) into a canonical concept
//   backed by BOTH curated repertoire aliases and the full 25k-work / 149k-alias offline catalog.
// - Enforces composer-scoped work disambiguation (never grafts Bartók onto Rachmaninoff or Beethoven onto Mahler).
// - Produces concise, high-recall, platform-tailored query sets for Bilibili, NetEase, and YouTube.

import type { TrackInfo } from '@/stores/player'
import { foldUtf16String, normalizeCatalogKey } from './catalogFold.ts'
import { classicalMetadataPeople } from './metadataPeople.ts'
import { CORE_COMPOSERS_TABLE, applyMetadataLanguage } from './metadataLanguage.ts'
import type { CompiledClassicalCatalog } from './smartPlaylists.ts'
import type { ClassicalDictionary, ClassicalDisplayFields, Work } from './types.ts'
import { extractVideoTitle } from '../playback/biliParts.ts'

export type ExploreSearchPlatform = 'bilibili' | 'netease' | 'youtube' | 'qq' | 'all'

export interface ClassicalSearchConcept {
  id: string
  kind: 'composer' | 'performer' | 'work'
  enName: string
  zhName: string
  enShort?: string
  zhShort?: string
  catalogue?: string
  composerId?: string
  aliases: string[] // display aliases
  keys: Set<string> // normalized catalog keys
}

export interface ExploreClassicalSearchPlan {
  original: string
  isClassical: boolean
  /** All deduplicated canonical variants in display order (starting with original). */
  allVariants: string[]
  /** Platform-optimized query list (concise, high-recall, ordered by platform ecology). */
  byPlatform: Record<'bilibili' | 'netease' | 'youtube' | 'qq', string[]>
  /** Expected normalized entity keys for light relevance scoring/guarding during merge. */
  relevanceKeys: string[]
  composerKeys: string[]
  workKeys: string[]
  performerKeys: string[]
}

interface SupplementalWorkSpec {
  id: string
  enName: string
  /** Alternative concise international titles (e.g. English vs French vs German) for high recall. */
  altEnNames?: string[]
  zhName: string
  catalogue?: string
  composerTokens?: string[]
  /** True when the work's nickname/title alone unambiguously identifies this work without naming the composer. */
  uniqueTitle?: boolean
  aliases: string[]
}

// High-frequency repertoire works with rich multilingual titles (EN / FR / DE / ZH) & nicknames.
// Supplements the 24,999-work offline catalog (which mostly has OpenOpus English titles & limited ZH aliases).
const SUPPLEMENTAL_WORK_CONCEPTS: SupplementalWorkSpec[] = [
  {
    id: 'sup:schumann-op13',
    enName: 'Symphonic Etudes',
    altEnNames: ['Etudes symphoniques', 'Sinfonische Etuden'],
    zhName: '交响练习曲',
    catalogue: 'Op. 13',
    composerTokens: ['schumann', '舒曼'],
    uniqueTitle: true,
    aliases: [
      'Études symphoniques', 'Etudes symphoniques', 'Symphonic Etudes',
      'Symphonic Studies', 'Sinfonische Etüden', 'Sinfonische Etuden',
      '交响练习曲', '交響練習曲',
    ],
  },
  {
    id: 'sup:schumann-op17',
    enName: 'Fantasie in C major',
    altEnNames: ['Fantasy in C'],
    zhName: 'C大调幻想曲',
    catalogue: 'Op. 17',
    composerTokens: ['schumann', '舒曼'],
    aliases: ['Fantasie in C major', 'Fantasy in C', 'C大调幻想曲', '幻想曲'],
  },
  {
    id: 'sup:schumann-op15',
    enName: 'Kinderszenen',
    altEnNames: ['Scenes from Childhood'],
    zhName: '童年情景',
    catalogue: 'Op. 15',
    composerTokens: ['schumann', '舒曼'],
    uniqueTitle: true,
    aliases: ['Kinderszenen', 'Scenes from Childhood', '童年情景', '梦幻曲', 'Träumerei', 'Traumerei'],
  },
  {
    id: 'sup:schumann-op16',
    enName: 'Kreisleriana',
    zhName: '克莱斯勒偶记',
    catalogue: 'Op. 16',
    composerTokens: ['schumann', '舒曼'],
    uniqueTitle: true,
    aliases: ['Kreisleriana', '克莱斯勒偶记', '克莱斯勒偶记'],
  },
  {
    id: 'sup:schumann-op18',
    enName: 'Arabeske',
    altEnNames: ['Arabesque'],
    zhName: '阿拉伯风格曲',
    catalogue: 'Op. 18',
    composerTokens: ['schumann', '舒曼'],
    aliases: ['Arabeske', 'Arabesque', '阿拉伯风格曲', '阿拉伯风'],
  },
  {
    id: 'sup:schumann-op9',
    enName: 'Carnaval',
    zhName: '狂欢节',
    catalogue: 'Op. 9',
    composerTokens: ['schumann', '舒曼'],
    aliases: ['Carnaval', '狂欢节'],
  },
  {
    id: 'sup:schumann-op12',
    enName: 'Fantasiestucke',
    altEnNames: ['Fantasy Pieces'],
    zhName: '幻想曲集',
    catalogue: 'Op. 12',
    composerTokens: ['schumann', '舒曼'],
    aliases: ['Fantasiestücke', 'Fantasiestucke', 'Fantasy Pieces', '幻想曲集'],
  },
  {
    id: 'sup:schumann-op6',
    enName: 'Davidsbundlertanze',
    zhName: '大卫同盟舞曲',
    catalogue: 'Op. 6',
    composerTokens: ['schumann', '舒曼'],
    uniqueTitle: true,
    aliases: ['Davidsbündlertänze', 'Davidsbundlertanze', '大卫同盟舞曲'],
  },
  {
    id: 'sup:schumann-op48',
    enName: 'Dichterliebe',
    zhName: '诗人之恋',
    catalogue: 'Op. 48',
    composerTokens: ['schumann', '舒曼'],
    uniqueTitle: true,
    aliases: ['Dichterliebe', '诗人之恋'],
  },
  {
    id: 'sup:schumann-op54',
    enName: 'Piano Concerto',
    altEnNames: ['Piano Concerto in A minor'],
    zhName: '钢琴协奏曲',
    catalogue: 'Op. 54',
    composerTokens: ['schumann', '舒曼'],
    aliases: ['Piano Concerto', 'Piano Concerto in A minor', '钢琴协奏曲', 'A小调钢琴协奏曲'],
  },
  {
    id: 'sup:bach-bwv232',
    enName: 'Mass in B minor',
    altEnNames: ['Messe in h-Moll'],
    zhName: 'B小调弥撒',
    catalogue: 'BWV 232',
    composerTokens: ['bach', '巴赫'],
    uniqueTitle: true,
    aliases: ['Mass in B minor', 'Messe in h-Moll', 'Messe h-moll', 'B小调弥撒', 'B小调弥撒曲', 'b小调弥撒'],
  },
  {
    id: 'sup:bach-bwv244',
    enName: 'St Matthew Passion',
    altEnNames: ['Matthaus-Passion'],
    zhName: '马太受难曲',
    catalogue: 'BWV 244',
    composerTokens: ['bach', '巴赫'],
    uniqueTitle: true,
    aliases: ['St Matthew Passion', 'St. Matthew Passion', 'Matthäus-Passion', 'Matthaus-Passion', '马太受难曲'],
  },
  {
    id: 'sup:bach-bwv988',
    enName: 'Goldberg Variations',
    altEnNames: ['Goldberg-Variationen'],
    zhName: '哥德堡变奏曲',
    catalogue: 'BWV 988',
    composerTokens: ['bach', '巴赫'],
    uniqueTitle: true,
    aliases: ['Goldberg Variations', 'Goldberg-Variationen', '哥德堡变奏曲', '戈德堡变奏曲', '哥德堡'],
  },
  {
    id: 'sup:bach-bwv1004',
    enName: 'Partita No. 2',
    altEnNames: ['Chaconne'],
    zhName: '恰空',
    catalogue: 'BWV 1004',
    composerTokens: ['bach', '巴赫'],
    aliases: ['Partita No. 2', 'Partita in D minor', 'Chaconne', '恰空', '恰空舞曲', '第二无伴奏小提琴帕蒂塔'],
  },
  {
    id: 'sup:bach-bwv1080',
    enName: 'The Art of Fugue',
    altEnNames: ['Die Kunst der Fuge'],
    zhName: '赋格的艺术',
    catalogue: 'BWV 1080',
    composerTokens: ['bach', '巴赫'],
    uniqueTitle: true,
    aliases: ['The Art of Fugue', 'Art of Fugue', 'Die Kunst der Fuge', '赋格的艺术'],
  },
  {
    id: 'sup:bach-wtc',
    enName: 'Well-Tempered Clavier',
    altEnNames: ['Wohltemperierte Klavier'],
    zhName: '平均律',
    catalogue: 'BWV 846',
    composerTokens: ['bach', '巴赫'],
    uniqueTitle: true,
    aliases: ['Well-Tempered Clavier', 'The Well-Tempered Clavier', 'Das Wohltemperierte Klavier', 'WTC', '平均律', '平均律钢琴曲集', '平均律键盘曲集'],
  },
  {
    id: 'sup:beethoven-op125',
    enName: 'Symphony No. 9',
    altEnNames: ['Symphony No. 9 Choral'],
    zhName: '第九交响曲',
    catalogue: 'Op. 125',
    composerTokens: ['beethoven', '贝多芬'],
    aliases: ['Symphony No. 9', 'Choral Symphony', '第九交响曲', '第9交响曲', '合唱交响曲', '欢乐颂'],
  },
  {
    id: 'sup:beethoven-op106',
    enName: 'Hammerklavier',
    altEnNames: ['Piano Sonata No. 29'],
    zhName: '槌子键琴奏鸣曲',
    catalogue: 'Op. 106',
    composerTokens: ['beethoven', '贝多芬'],
    uniqueTitle: true,
    aliases: ['Hammerklavier', '槌子键琴', '槌子键琴奏鸣曲', '第29钢琴奏鸣曲', '第二十九钢琴奏鸣曲', 'Piano Sonata No. 29'],
  },
  {
    id: 'sup:beethoven-op111',
    enName: 'Piano Sonata No. 32',
    zhName: '第32钢琴奏鸣曲',
    catalogue: 'Op. 111',
    composerTokens: ['beethoven', '贝多芬'],
    aliases: ['Piano Sonata No. 32', '第32钢琴奏鸣曲', '第三十二钢琴奏鸣曲'],
  },
  {
    id: 'sup:beethoven-op53',
    enName: 'Waldstein Sonata',
    altEnNames: ['Piano Sonata No. 21'],
    zhName: '华尔斯坦奏鸣曲',
    catalogue: 'Op. 53',
    composerTokens: ['beethoven', '贝多芬'],
    uniqueTitle: true,
    aliases: ['Waldstein', 'Waldstein Sonata', '黎明', '黎明奏鸣曲', '华尔斯坦', '华尔斯坦奏鸣曲', '瓦尔德施泰因', '第21钢琴奏鸣曲', 'Piano Sonata No. 21'],
  },
  {
    id: 'sup:beethoven-op57',
    enName: 'Appassionata',
    altEnNames: ['Piano Sonata No. 23'],
    zhName: '热情奏鸣曲',
    catalogue: 'Op. 57',
    composerTokens: ['beethoven', '贝多芬'],
    uniqueTitle: true,
    aliases: ['Appassionata', '热情', '热情奏鸣曲', '第23钢琴奏鸣曲', 'Piano Sonata No. 23'],
  },
  {
    id: 'sup:beethoven-op27-2',
    enName: 'Moonlight Sonata',
    altEnNames: ['Piano Sonata No. 14'],
    zhName: '月光奏鸣曲',
    catalogue: 'Op. 27 No. 2',
    composerTokens: ['beethoven', '贝多芬'],
    aliases: ['Moonlight', 'Moonlight Sonata', 'Mondschein', '月光', '月光奏鸣曲', '第14钢琴奏鸣曲', '第十四钢琴奏鸣曲', 'Piano Sonata No. 14'],
  },
  {
    id: 'sup:beethoven-op13',
    enName: 'Pathetique Sonata',
    altEnNames: ['Piano Sonata No. 8'],
    zhName: '悲怆奏鸣曲',
    catalogue: 'Op. 13',
    composerTokens: ['beethoven', '贝多芬'],
    aliases: ['Pathétique', 'Pathetique', 'Pathetique Sonata', '悲怆', '悲怆奏鸣曲', '第8钢琴奏鸣曲', '第八钢琴奏鸣曲', 'Piano Sonata No. 8'],
  },
  {
    id: 'sup:beethoven-op73',
    enName: 'Emperor Concerto',
    altEnNames: ['Piano Concerto No. 5'],
    zhName: '皇帝钢琴协奏曲',
    catalogue: 'Op. 73',
    composerTokens: ['beethoven', '贝多芬'],
    aliases: ['Emperor', 'Emperor Concerto', '皇帝', '皇帝协奏曲', '皇帝钢琴协奏曲', '第五钢琴协奏曲', '第5钢琴协奏曲', 'Piano Concerto No. 5'],
  },
  {
    id: 'sup:beethoven-op120',
    enName: 'Diabelli Variations',
    zhName: '迪亚贝利变奏曲',
    catalogue: 'Op. 120',
    composerTokens: ['beethoven', '贝多芬'],
    uniqueTitle: true,
    aliases: ['Diabelli Variations', 'Diabelli-Variationen', '迪亚贝利变奏曲', '迪亚贝利'],
  },
  {
    id: 'sup:debussy-clair',
    enName: 'Clair de lune',
    zhName: '月光',
    catalogue: 'L. 75',
    composerTokens: ['debussy', '德彪西'],
    aliases: ['Clair de lune', '月光', '贝加莫组曲', 'Suite bergamasque'],
  },
  {
    id: 'sup:debussy-lamer',
    enName: 'La Mer',
    zhName: '大海',
    catalogue: 'L. 109',
    composerTokens: ['debussy', '德彪西'],
    aliases: ['La Mer', '大海'],
  },
  {
    id: 'sup:debussy-faune',
    enName: 'Prelude a l apres-midi d un faune',
    zhName: '牧神午后前奏曲',
    catalogue: 'L. 86',
    composerTokens: ['debussy', '德彪西'],
    uniqueTitle: true,
    aliases: ['牧神午后', '牧神午后前奏曲', 'Prélude à l’après-midi d’un faune', 'Prelude to the Afternoon of a Faun'],
  },
  {
    id: 'sup:ravel-gaspard',
    enName: 'Gaspard de la nuit',
    zhName: '夜之幽灵',
    zhShort: '夜之幽灵',
    composerTokens: ['ravel', '拉威尔'],
    uniqueTitle: true,
    aliases: ['Gaspard de la nuit', '夜之幽灵', '加斯帕德之夜'],
  } as SupplementalWorkSpec,
  {
    id: 'sup:schubert-d960',
    enName: 'Piano Sonata No. 21',
    altEnNames: ['Piano Sonata in B-flat major'],
    zhName: '降B大调钢琴奏鸣曲',
    catalogue: 'D. 960',
    composerTokens: ['schubert', '舒伯特'],
    aliases: ['Piano Sonata No. 21', 'Piano Sonata in B-flat major', '降B大调钢琴奏鸣曲', '第21钢琴奏鸣曲'],
  },
  {
    id: 'sup:schubert-d959',
    enName: 'Piano Sonata No. 20',
    altEnNames: ['Piano Sonata in A major'],
    zhName: 'A大调钢琴奏鸣曲',
    catalogue: 'D. 959',
    composerTokens: ['schubert', '舒伯特'],
    aliases: ['Piano Sonata No. 20', 'Piano Sonata in A major', 'A大调钢琴奏鸣曲', '第20钢琴奏鸣曲'],
  },
  {
    id: 'sup:schubert-d911',
    enName: 'Winterreise',
    altEnNames: ['Winter Journey'],
    zhName: '冬之旅',
    catalogue: 'D. 911',
    composerTokens: ['schubert', '舒伯特'],
    uniqueTitle: true,
    aliases: ['Winterreise', 'Winter Journey', '冬之旅'],
  },
  {
    id: 'sup:schubert-d795',
    enName: 'Die schone Mullerin',
    zhName: '美丽的磨坊女',
    catalogue: 'D. 795',
    composerTokens: ['schubert', '舒伯特'],
    uniqueTitle: true,
    aliases: ['Die schöne Müllerin', 'Die schone Mullerin', '美丽的磨坊女'],
  },
  {
    id: 'sup:schubert-d810',
    enName: 'Death and the Maiden',
    altEnNames: ['String Quartet No. 14'],
    zhName: '死神与少女',
    catalogue: 'D. 810',
    composerTokens: ['schubert', '舒伯特'],
    uniqueTitle: true,
    aliases: ['Death and the Maiden', 'Der Tod und das Mädchen', '死神与少女'],
  },
  {
    id: 'sup:chopin-op23',
    enName: 'Ballade No. 1',
    zhName: '第一叙事曲',
    catalogue: 'Op. 23',
    composerTokens: ['chopin', '肖邦'],
    aliases: ['Ballade No. 1', '第一叙事曲', '第1叙事曲', 'G小调第一叙事曲'],
  },
  {
    id: 'sup:chopin-op52',
    enName: 'Ballade No. 4',
    zhName: '第四叙事曲',
    catalogue: 'Op. 52',
    composerTokens: ['chopin', '肖邦'],
    aliases: ['Ballade No. 4', '第四叙事曲', '第4叙事曲'],
  },
  {
    id: 'sup:chopin-op27',
    enName: 'Nocturnes',
    zhName: '夜曲',
    catalogue: 'Op. 27',
    composerTokens: ['chopin', '肖邦'],
    aliases: ['Nocturnes Op. 27', 'Nocturne Op. 27'],
  },
  {
    id: 'sup:chopin-op53',
    enName: 'Heroic Polonaise',
    altEnNames: ['Polonaise in A-flat major'],
    zhName: '英雄波兰舞曲',
    catalogue: 'Op. 53',
    composerTokens: ['chopin', '肖邦'],
    uniqueTitle: true,
    aliases: ['Heroic Polonaise', '英雄波兰舞曲'],
  },
  {
    id: 'sup:brahms-op77',
    enName: 'Violin Concerto',
    zhName: '小提琴协奏曲',
    catalogue: 'Op. 77',
    composerTokens: ['brahms', '勃拉姆斯'],
    aliases: ['Violin Concerto', 'Violin Concerto in D major', '小提琴协奏曲'],
  },
  {
    id: 'sup:brahms-op118',
    enName: 'Klavierstucke',
    altEnNames: ['Six Pieces for Piano'],
    zhName: '钢琴小品',
    catalogue: 'Op. 118',
    composerTokens: ['brahms', '勃拉姆斯'],
    aliases: ['Klavierstücke', 'Klavierstucke', '钢琴小品', '六首钢琴小品'],
  },
  {
    id: 'sup:brahms-op45',
    enName: 'Ein deutsches Requiem',
    altEnNames: ['German Requiem'],
    zhName: '德意志安魂曲',
    catalogue: 'Op. 45',
    composerTokens: ['brahms', '勃拉姆斯'],
    uniqueTitle: true,
    aliases: ['Ein deutsches Requiem', 'German Requiem', 'A German Requiem', '德意志安魂曲'],
  },
  {
    id: 'sup:liszt-s178',
    enName: 'Piano Sonata in B minor',
    altEnNames: ['Sonata in B minor'],
    zhName: 'b小调钢琴奏鸣曲',
    catalogue: 'S. 178',
    composerTokens: ['liszt', '李斯特'],
    aliases: ['Piano Sonata in B minor', 'Sonata in B minor', 'b小调奏鸣曲', 'b小调钢琴奏鸣曲', 'B小调奏鸣曲', 'B小调钢琴奏鸣曲'],
  },
  {
    id: 'sup:liszt-s141-3',
    enName: 'La Campanella',
    zhName: '钟',
    catalogue: 'S. 141 No. 3',
    composerTokens: ['liszt', '李斯特'],
    uniqueTitle: true,
    aliases: ['La Campanella', '钟'],
  },
  {
    id: 'sup:rachmaninoff-op30',
    enName: 'Piano Concerto No. 3',
    zhName: '第三钢琴协奏曲',
    catalogue: 'Op. 30',
    composerTokens: ['rachmaninoff', '拉赫玛尼诺夫'],
    aliases: ['Piano Concerto No. 3', '第三钢琴协奏曲', '第3钢琴协奏曲', '拉三'],
  },
  {
    id: 'sup:rachmaninoff-op18',
    enName: 'Piano Concerto No. 2',
    zhName: '第二钢琴协奏曲',
    catalogue: 'Op. 18',
    composerTokens: ['rachmaninoff', '拉赫玛尼诺夫'],
    aliases: ['Piano Concerto No. 2', '第二钢琴协奏曲', '第2钢琴协奏曲', '拉二'],
  },
  {
    id: 'sup:dvorak-op95',
    enName: 'Symphony No. 9',
    altEnNames: ['New World Symphony'],
    zhName: '自新大陆交响曲',
    catalogue: 'Op. 95',
    composerTokens: ['dvorak', '德沃夏克'],
    uniqueTitle: true,
    aliases: ['New World Symphony', 'From the New World', '自新大陆', '新世界交响曲', '自新大陆交响曲'],
  },
  {
    id: 'sup:dvorak-op104',
    enName: 'Cello Concerto',
    zhName: '大提琴协奏曲',
    catalogue: 'Op. 104',
    composerTokens: ['dvorak', '德沃夏克'],
    aliases: ['Cello Concerto', 'Cello Concerto in B minor', '大提琴协奏曲'],
  },
  {
    id: 'sup:tchaikovsky-op23',
    enName: 'Piano Concerto No. 1',
    zhName: '第一钢琴协奏曲',
    catalogue: 'Op. 23',
    composerTokens: ['tchaikovsky', '柴可夫斯基'],
    aliases: ['Piano Concerto No. 1', '第一钢琴协奏曲', '第1钢琴协奏曲'],
  },
  {
    id: 'sup:tchaikovsky-op35',
    enName: 'Violin Concerto',
    zhName: '小提琴协奏曲',
    catalogue: 'Op. 35',
    composerTokens: ['tchaikovsky', '柴可夫斯基'],
    aliases: ['Violin Concerto', 'Violin Concerto in D major', '小提琴协奏曲'],
  },
  {
    id: 'sup:tchaikovsky-op74',
    enName: 'Symphony No. 6',
    altEnNames: ['Pathetique Symphony'],
    zhName: '悲怆交响曲',
    catalogue: 'Op. 74',
    composerTokens: ['tchaikovsky', '柴可夫斯基'],
    aliases: ['Symphony No. 6', 'Pathétique Symphony', 'Pathetique Symphony', '第六交响曲', '悲怆交响曲'],
  },
  {
    id: 'sup:mahler-sym9',
    enName: 'Symphony No. 9',
    zhName: '第九交响曲',
    composerTokens: ['mahler', '马勒'],
    aliases: ['Symphony No. 9', '第九交响曲', '第9交响曲'],
  },
  {
    id: 'sup:mahler-lied',
    enName: 'Das Lied von der Erde',
    altEnNames: ['The Song of the Earth'],
    zhName: '大地之歌',
    composerTokens: ['mahler', '马勒'],
    uniqueTitle: true,
    aliases: ['Das Lied von der Erde', 'Song of the Earth', '大地之歌'],
  },
  {
    id: 'sup:stravinsky-rite',
    enName: 'The Rite of Spring',
    altEnNames: ['Le Sacre du printemps'],
    zhName: '春之祭',
    composerTokens: ['stravinsky', '斯特拉文斯基'],
    uniqueTitle: true,
    aliases: ['The Rite of Spring', 'Rite of Spring', 'Le Sacre du printemps', '春之祭'],
  },
  {
    id: 'sup:mussorgsky-pictures',
    enName: 'Pictures at an Exhibition',
    zhName: '图画展览会',
    composerTokens: ['mussorgsky', '穆索尔斯基'],
    uniqueTitle: true,
    aliases: ['Pictures at an Exhibition', '图画展览会', '展览会之画'],
  },
  {
    id: 'sup:vivaldi-seasons',
    enName: 'The Four Seasons',
    altEnNames: ['Le quattro stagioni'],
    zhName: '四季',
    catalogue: 'Op. 8',
    composerTokens: ['vivaldi', '维瓦尔第'],
    aliases: ['The Four Seasons', 'Four Seasons', 'Le quattro stagioni', '四季', '四季小提琴协奏曲'],
  },
  {
    id: 'sup:mendelssohn-op64',
    enName: 'Violin Concerto',
    zhName: '小提琴协奏曲',
    catalogue: 'Op. 64',
    composerTokens: ['mendelssohn', '门德尔松'],
    aliases: ['Violin Concerto', 'Violin Concerto in E minor', '小提琴协奏曲'],
  },
  {
    id: 'sup:mozart-k626',
    enName: 'Requiem',
    zhName: '安魂曲',
    catalogue: 'K. 626',
    composerTokens: ['mozart', '莫扎特'],
    aliases: ['Requiem', '安魂曲'],
  },
  {
    id: 'sup:shostakovich-op47',
    enName: 'Symphony No. 5',
    zhName: '第五交响曲',
    catalogue: 'Op. 47',
    composerTokens: ['shostakovich', '肖斯塔科维奇'],
    aliases: ['Symphony No. 5', '第五交响曲', '第5交响曲'],
  },
]

// Preferred Mainland Simplified Chinese short search names for major composers (prevents 台译 "巴哈" or 16-char full names)
const COMPOSER_ZH_SHORT_OVERRIDES: Record<string, string> = {
  'johann sebastian bach': '巴赫',
  'ludwig van beethoven': '贝多芬',
  'johannes brahms': '勃拉姆斯',
  'wolfgang amadeus mozart': '莫扎特',
  'franz schubert': '舒伯特',
  'robert schumann': '舒曼',
  'frederic chopin': '肖邦',
  'joseph haydn': '海顿',
  'george frideric handel': '亨德尔',
  'franz liszt': '李斯特',
  'richard wagner': '瓦格纳',
  'gustav mahler': '马勒',
  'claude debussy': '德彪西',
  'maurice ravel': '拉威尔',
  'pyotr ilyich tchaikovsky': '柴可夫斯基',
  'sergei rachmaninoff': '拉赫玛尼诺夫',
  'jean sibelius': '西贝柳斯',
  'antonio vivaldi': '维瓦尔第',
  'anton bruckner': '布鲁克纳',
  'antonin dvorak': '德沃夏克',
  'edvard grieg': '格里格',
  'sergei prokofiev': '普罗科菲耶夫',
  'dmitri shostakovich': '肖斯塔科维奇',
  'felix mendelssohn': '门德尔松',
  'alexander scriabin': '斯克里亚宾',
  'igor stravinsky': '斯特拉文斯基',
  'bela bartok': '巴托克',
  'camille saint-saens': '圣桑',
  'gabriel faure': '福雷',
  'edward elgar': '埃尔加',
  'richard strauss': '理查施特劳斯',
  'modest mussorgsky': '穆索尔斯基',
  'percy grainger': '格兰杰',
  'domenico scarlatti': '斯卡拉蒂',
  'niccolo paganini': '帕格尼尼',
  'hector berlioz': '柏辽兹',
  'giuseppe verdi': '威尔第',
  'giacomo puccini': '普契尼',
  'cesar franck': '弗兰克',
}

// Common Chinese classical shorthands (e.g. "贝九", "拉三", "马九", "肖五", "布八", "柴六", "勃小协")
const CHINESE_SHORTHAND_EXPANSIONS: Array<[RegExp, string]> = [
  [/(?:^|(?<=[\s,，]))贝(?:多芬)?\s*(?:9|九)(?=$|[\s,，])/gu, '贝多芬 第9交响曲'],
  [/(?:^|(?<=[\s,，]))贝(?:多芬)?\s*(?:5|五)(?=$|[\s,，])/gu, '贝多芬 第5交响曲'],
  [/(?:^|(?<=[\s,，]))贝(?:多芬)?\s*(?:7|七)(?=$|[\s,，])/gu, '贝多芬 第7交响曲'],
  [/(?:^|(?<=[\s,，]))贝(?:多芬)?\s*(?:3|三)(?=$|[\s,，])/gu, '贝多芬 第3交响曲'],
  [/(?:^|(?<=[\s,，]))贝(?:多芬)?\s*(?:6|六)(?=$|[\s,，])/gu, '贝多芬 第6交响曲'],
  [/(?:^|(?<=[\s,，]))贝五钢协(?=$|[\s,，])/gu, '贝多芬 第5钢琴协奏曲'],
  [/(?:^|(?<=[\s,，]))贝四钢协(?=$|[\s,，])/gu, '贝多芬 第4钢琴协奏曲'],
  [/(?:^|(?<=[\s,，]))拉(?:赫)?\s*(?:3|三)(?=$|[\s,，])/gu, '拉赫玛尼诺夫 第3钢琴协奏曲'],
  [/(?:^|(?<=[\s,，]))拉(?:赫)?\s*(?:2|二)(?=$|[\s,，])/gu, '拉赫玛尼诺夫 第2钢琴协奏曲'],
  [/(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:9|九)(?=$|[\s,，])/gu, '马勒 第9交响曲'],
  [/(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:5|五)(?=$|[\s,，])/gu, '马勒 第5交响曲'],
  [/(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:2|二)(?=$|[\s,，])/gu, '马勒 第2交响曲'],
  [/(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:1|一)(?=$|[\s,，])/gu, '马勒 第1交响曲'],
  [/(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:6|六)(?=$|[\s,，])/gu, '马勒 第6交响曲'],
  [/(?:^|(?<=[\s,，]))马(?:勒)?\s*(?:8|八)(?=$|[\s,，])/gu, '马勒 第8交响曲'],
  [/(?:^|(?<=[\s,，]))柴(?:可夫斯基)?\s*(?:1|一)(?=$|[\s,，])/gu, '柴可夫斯基 第1钢琴协奏曲'],
  [/(?:^|(?<=[\s,，]))柴(?:可夫斯基)?\s*(?:6|六)(?=$|[\s,，])/gu, '柴可夫斯基 第6交响曲'],
  [/(?:^|(?<=[\s,，]))柴(?:可夫斯基)?\s*(?:5|五)(?=$|[\s,，])/gu, '柴可夫斯基 第5交响曲'],
  [/(?:^|(?<=[\s,，]))柴(?:可夫斯基)?\s*(?:4|四)(?=$|[\s,，])/gu, '柴可夫斯基 第4交响曲'],
  [/(?:^|(?<=[\s,，]))柴小协(?=$|[\s,，])/gu, '柴可夫斯基 小提琴协奏曲'],
  [/(?:^|(?<=[\s,，]))布(?:鲁克纳)?\s*(?:8|八)(?=$|[\s,，])/gu, '布鲁克纳 第8交响曲'],
  [/(?:^|(?<=[\s,，]))布(?:鲁克纳)?\s*(?:9|九)(?=$|[\s,，])/gu, '布鲁克纳 第9交响曲'],
  [/(?:^|(?<=[\s,，]))布(?:鲁克纳)?\s*(?:7|七)(?=$|[\s,，])/gu, '布鲁克纳 第7交响曲'],
  [/(?:^|(?<=[\s,，]))布(?:鲁克纳)?\s*(?:4|四)(?=$|[\s,，])/gu, '布鲁克纳 第4交响曲'],
  [/(?:^|(?<=[\s,，]))肖(?:斯塔科维奇)?\s*(?:5|五)(?=$|[\s,，])/gu, '肖斯塔科维奇 第5交响曲'],
  [/(?:^|(?<=[\s,，]))肖(?:斯塔科维奇)?\s*(?:7|七)(?=$|[\s,，])/gu, '肖斯塔科维奇 第7交响曲'],
  [/(?:^|(?<=[\s,，]))肖(?:斯塔科维奇)?\s*(?:10|十)(?=$|[\s,，])/gu, '肖斯塔科维奇 第10交响曲'],
  [/(?:^|(?<=[\s,，]))肖一叙(?=$|[\s,，])/gu, '肖邦 第1叙事曲'],
  [/(?:^|(?<=[\s,，]))肖四叙(?=$|[\s,，])/gu, '肖邦 第4叙事曲'],
  [/(?:^|(?<=[\s,，]))勃(?:拉姆斯)?\s*(?:4|四)(?=$|[\s,，])/gu, '勃拉姆斯 第4交响曲'],
  [/(?:^|(?<=[\s,，]))勃(?:拉姆斯)?\s*(?:1|一)(?=$|[\s,，])/gu, '勃拉姆斯 第1交响曲'],
  [/(?:^|(?<=[\s,，]))勃小协(?=$|[\s,，])/gu, '勃拉姆斯 小提琴协奏曲'],
  [/(?:^|(?<=[\s,，]))德(?:沃夏克)?\s*(?:9|九)(?=$|[\s,，])/gu, '德沃夏克 第9交响曲'],
  [/(?:^|(?<=[\s,，]))门小协(?=$|[\s,，])/gu, '门德尔松 小提琴协奏曲'],
  [/(?:^|(?<=[\s,，]))钢协(?=$|[\s,，])/gu, '钢琴协奏曲'],
  [/(?:^|(?<=[\s,，]))小协(?=$|[\s,，])/gu, '小提琴协奏曲'],
  [/(?:^|(?<=[\s,，]))大协(?=$|[\s,，])/gu, '大提琴协奏曲'],
  [/(?:^|(?<=[\s,，]))钢奏(?=$|[\s,，])/gu, '钢琴奏鸣曲'],
  [/(?:^|(?<=[\s,，]))小奏(?=$|[\s,，])/gu, '小提琴奏鸣曲'],
  [/(?:^|(?<=[\s,，]))大奏(?=$|[\s,，])/gu, '大提琴奏鸣曲'],
  [/(?:^|(?<=[\s,，]))弦四(?=$|[\s,，])/gu, '弦乐四重奏'],
  [/\b(beethoven)\s+([1-9])(?=$|[\s,，.;:!?])/giu, '$1 Symphony No. $2'],
  [/\b(mahler)\s+([1-9])(?=$|[\s,，.;:!?])/giu, '$1 Symphony No. $2'],
  [/\b(bruckner)\s+([1-9])(?=$|[\s,，.;:!?])/giu, '$1 Symphony No. $2'],
  [/\b(brahms)\s+([1-4])(?=$|[\s,，.;:!?])/giu, '$1 Symphony No. $2'],
  [/\b(tchaikovsky)\s+([4-6])(?=$|[\s,，.;:!?])/giu, '$1 Symphony No. $2'],
  [/\b(dvorak)\s+(9)(?=$|[\s,，.;:!?])/giu, '$1 Symphony No. $2'],
  [/\b(shostakovich)\s+(5|7|10)(?=$|[\s,，.;:!?])/giu, '$1 Symphony No. $2'],
  [/\b(rachmaninoff|rachmaninov|rach)\s+([23])(?=$|[\s,，.;:!?])/giu, 'Rachmaninoff Piano Concerto No. $2'],
]

// Bare genre / ensemble words that must NEVER resolve as an orchestra/person on their own
// (e.g. "Vienna Symphony" registers surname "Symphony", which otherwise hijacks "Beethoven Symphony No. 9").
const GENERIC_GENRE_OR_ENSEMBLE_KEYS = new Set<string>([
  'symphony', 'symphonie', 'sinfonie', 'symphonies',
  'concerto', 'konzert', 'concertos',
  'sonata', 'sonate', 'sonatas',
  'quartet', 'quartett', 'quartets',
  'trio', 'trios', 'quintet', 'quintets',
  'orchestra', 'orchester', 'orchestre',
  'philharmonic', 'philharmonia', 'philharmoniker',
  'ensemble', 'choir', 'chorus', 'chor', 'academy', 'consort', 'players',
  'suite', 'suites', 'partita', 'partitas',
  'etude', 'etudes', 'etuden', 'prelude', 'preludes', 'fugue', 'fuge',
  'waltz', 'waltzes', 'valse', 'nocturne', 'nocturnes',
  'ballade', 'ballades', 'scherzo', 'scherzos', 'impromptu', 'impromptus',
  'mazurka', 'mazurkas', 'polonaise', 'polonaises',
  'intermezzo', 'intermezzi', 'rhapsody', 'rhapsodie',
  'fantasia', 'fantasie', 'fantasy', 'variations', 'variationen',
  'requiem', 'mass', 'messe', 'opera', 'overture', 'cantata', 'passion', 'chaconne',
])

const BARE_ZH_GENRE_PLURAL_EN: Record<string, string> = {
  圆舞曲: 'Waltzes',
  夜曲: 'Nocturnes',
  练习曲: 'Etudes',
  前奏曲: 'Preludes',
  叙事曲: 'Ballades',
  谐谑曲: 'Scherzos',
  诙谐曲: 'Scherzos',
  即兴曲: 'Impromptus',
  玛祖卡: 'Mazurkas',
  马祖卡: 'Mazurkas',
  波兰舞曲: 'Polonaises',
  间奏曲: 'Intermezzi',
  奏鸣曲: 'Sonatas',
  交响曲: 'Symphonies',
  协奏曲: 'Concertos',
  弦乐四重奏: 'String Quartets',
  组曲: 'Suites',
  变奏曲: 'Variations',
  狂想曲: 'Rhapsodies',
}

const ENSEMBLE_NAME_RE = /\b(?:Orchestra|Orchester|Orchestre|Philharmonic|Philharmonia|Philharmoniker|Symphony|Quartet|Quartett|Trio|Quintet|Ensemble|Choir|Chorus|Consort|Academy|Players)\b/i

const MOVEMENT_ZH_RE = /第\s*([0-9一二两三四五六七八九十]{1,3})\s*乐章/u
const MOVEMENT_EN_RE = /\b(?:movement|mvt\.?|mov\.?)\s*([0-9]{1,2}|[ivx]{1,4})\b/iu
const ROMAN_TO_INT: Record<string, number> = {
  i: 1, ii: 2, iii: 3, iv: 4, v: 5, vi: 6, vii: 7, viii: 8, ix: 9, x: 10,
}

function extractMovement(text: string): { movementZh: string; movementEn: string; movementKey: string; remaining: string } | null {
  const zm = text.match(MOVEMENT_ZH_RE)
  if (zm) {
    const n = parseChineseOrArabicNumber(zm[1])
    if (n !== null && n >= 1 && n <= 30) {
      const originalMvt = zm[0].replace(/\s+/g, '')
      const remaining = (text.slice(0, zm.index) + ' ' + text.slice((zm.index || 0) + zm[0].length)).replace(/\s+/g, ' ').trim()
      return {
        movementZh: originalMvt,
        movementEn: `Movement ${n}`,
        movementKey: normalizeCatalogKey(originalMvt),
        remaining,
      }
    }
  }
  const em = text.match(MOVEMENT_EN_RE)
  if (em) {
    const raw = em[1].toLowerCase()
    const n = /^\d+$/.test(raw) ? Number(raw) : (ROMAN_TO_INT[raw] ?? null)
    if (n !== null && n >= 1 && n <= 30) {
      const remaining = (text.slice(0, em.index) + ' ' + text.slice((em.index || 0) + em[0].length)).replace(/\s+/g, ' ').trim()
      return {
        movementZh: `第${n}乐章`,
        movementEn: `Movement ${n}`,
        movementKey: normalizeCatalogKey(`movement${n}`),
        remaining,
      }
    }
  }
  return null
}

function isEnsembleName(name: string): boolean {
  return ENSEMBLE_NAME_RE.test(stripDiacritics(name)) || /(?:乐团|乐队|四重奏|三重奏|五重奏|合唱团|室内乐|合奏团|爱乐)$/.test(name)
}

function canonicalPersonKey(c: ClassicalSearchConcept): string {
  return normalizeCatalogKey(stripDiacritics(c.enName))
}

function isKnownPersonToken(phrase: string, index: ClassicalSearchIndex): boolean {
  const key = normalizeCatalogKey(phrase)
  if (!key || key.length < 2 || GENERIC_GENRE_OR_ENSEMBLE_KEYS.has(key)) return false
  const direct = index.conceptsByKey.get(key)
  if (direct?.some(c => c.kind === 'composer' || c.kind === 'performer')) return true
  if (index.dictionary && index.dictionary.possible(key)) {
    const refs = index.dictionary.alias(key)
    if (refs.some(r => r.kind === 'composer' || r.kind === 'performer')) return true
  }
  return false
}

function isResolvableHanRemainder(rem: string, index: ClassicalSearchIndex): boolean {
  if (!rem) return false
  const expanded = expandChineseShorthands(rem)
  if (parseStructuredWorkPhrase(expanded, true)) return true
  if (lookupExactConcepts(expanded, index).length > 0) return true
  if (isKnownPersonToken(rem, index)) return true
  // Also allow recursive check for multi-entity glued Han like "李帕蒂肖邦圆舞曲"
  if (/^[\u3400-\u9fff]{4,}$/u.test(rem)) {
    for (let len = Math.min(rem.length - 2, 8); len >= 2; len--) {
      if (isKnownPersonToken(rem.slice(0, len), index) && isResolvableHanRemainder(rem.slice(len), index)) {
        return true
      }
    }
  }
  return false
}

/**
 * Splits glued Han tokens such as "贝多芬第七交响曲", "肖邦圆舞曲", "李帕蒂肖邦圆舞曲"
 * ONLY when the leading prefix is a known composer/performer and the remainder is a valid
 * structured work, genre, known entity, or recursively splittable phrase.
 */
function splitGluedHanTokens(tokens: string[], index: ClassicalSearchIndex): string[] {
  const out: string[] = []
  for (const tok of tokens) {
    const wholeStruct = parseStructuredWorkPhrase(tok)
    if (!/^[\u3400-\u9fff]{4,}$/u.test(tok) || lookupExactConcepts(tok, index).length > 0 || (wholeStruct && !wholeStruct.remaining)) {
      out.push(tok)
      continue
    }
    let splitParts: string[] | null = null
    for (let len = Math.min(tok.length - 2, 8); len >= 2; len--) {
      const head = tok.slice(0, len)
      const tail = tok.slice(len)
      if (isKnownPersonToken(head, index) && isResolvableHanRemainder(tail, index)) {
        splitParts = [head, ...splitGluedHanTokens([tail], index)]
        break
      }
    }
    if (splitParts) out.push(...splitParts)
    else out.push(tok)
  }
  return out
}

const GENRE_SYNONYM_GROUPS: string[][] = [
  ['symphony', 'symphonie', 'sinfonie', '交响曲', '交响'],
  ['piano sonata', 'klaviersonate', '钢琴奏鸣曲', '钢奏'],
  ['violin sonata', 'violinsonate', '小提琴奏鸣曲', '小奏'],
  ['cello sonata', 'cellosonate', '大提琴奏鸣曲', '大奏'],
  ['piano concerto', 'klavierkonzert', '钢琴协奏曲', '钢协'],
  ['violin concerto', 'violinkonzert', '小提琴协奏曲', '小协'],
  ['cello concerto', 'cellokonzert', '大提琴协奏曲', '大协'],
  ['string quartet', 'streichquartett', '弦乐四重奏', '四重奏'],
  ['piano trio', 'klaviertrio', '钢琴三重奏'],
  ['sonata', 'sonate', '奏鸣曲'],
  ['concerto', 'konzert', '协奏曲'],
  ['etude', 'etudes', 'etuden', '练习曲'],
  ['variations', 'variationen', '变奏曲'],
  ['prelude', 'preludes', 'praludium', '前奏曲'],
  ['fugue', 'fuge', '赋格'],
  ['nocturne', 'nocturnes', '夜曲'],
  ['ballade', 'ballades', '叙事曲'],
  ['scherzo', 'scherzos', '谐谑曲', '诙谐曲'],
  ['impromptu', 'impromptus', '即兴曲'],
  ['fantasie', 'fantasy', 'fantasia', '幻想曲'],
  ['mass', 'messe', '弥撒', '弥撒曲'],
  ['requiem', '安魂曲'],
  ['suite', 'suites', '组曲'],
  ['partita', 'partitas', '帕蒂塔', '古组曲'],
  ['overture', 'ouvertüre', '序曲'],
  ['waltz', 'waltzes', 'valse', '圆舞曲'],
  ['mazurka', 'mazurkas', '玛祖卡', '马祖卡'],
  ['polonaise', 'polonaises', '波兰舞曲'],
  ['intermezzo', 'intermezzi', '间奏曲'],
  ['rhapsody', 'rhapsodie', '狂想曲'],
  ['chaconne', '恰空'],
  ['cantata', 'kantate', '康塔塔'],
  ['passion', '受难曲'],
]

interface GenrePair {
  en: string
  zh: string
  zhPatterns: string[]
  enPatterns: string[]
}

const STRUCTURED_GENRES: GenrePair[] = [
  { en: 'Piano Concerto', zh: '钢琴协奏曲', zhPatterns: ['钢琴协奏曲', '钢协'], enPatterns: ['piano concerto', 'klavierkonzert'] },
  { en: 'Violin Concerto', zh: '小提琴协奏曲', zhPatterns: ['小提琴协奏曲', '小协'], enPatterns: ['violin concerto', 'violinkonzert'] },
  { en: 'Cello Concerto', zh: '大提琴协奏曲', zhPatterns: ['大提琴协奏曲', '大协'], enPatterns: ['cello concerto', 'cellokonzert'] },
  { en: 'Piano Sonata', zh: '钢琴奏鸣曲', zhPatterns: ['钢琴奏鸣曲', '钢奏'], enPatterns: ['piano sonata', 'klaviersonate'] },
  { en: 'Violin Sonata', zh: '小提琴奏鸣曲', zhPatterns: ['小提琴奏鸣曲', '小奏'], enPatterns: ['violin sonata', 'violinsonate'] },
  { en: 'Cello Sonata', zh: '大提琴奏鸣曲', zhPatterns: ['大提琴奏鸣曲', '大奏'], enPatterns: ['cello sonata', 'cellosonate'] },
  { en: 'String Quartet', zh: '弦乐四重奏', zhPatterns: ['弦乐四重奏', '四重奏'], enPatterns: ['string quartet', 'streichquartett'] },
  { en: 'Piano Trio', zh: '钢琴三重奏', zhPatterns: ['钢琴三重奏'], enPatterns: ['piano trio', 'klaviertrio'] },
  { en: 'Cello Suite', zh: '无伴奏大提琴组曲', zhPatterns: ['无伴奏大提琴组曲', '大提琴组曲'], enPatterns: ['cello suite'] },
  { en: 'Brandenburg Concerto', zh: '勃兰登堡协奏曲', zhPatterns: ['勃兰登堡协奏曲'], enPatterns: ['brandenburg concerto'] },
  { en: 'Symphony', zh: '交响曲', zhPatterns: ['交响曲', '交响'], enPatterns: ['symphony', 'symphonie', 'sinfonie'] },
  { en: 'Concerto', zh: '协奏曲', zhPatterns: ['协奏曲'], enPatterns: ['concerto', 'konzert'] },
  { en: 'Sonata', zh: '奏鸣曲', zhPatterns: ['奏鸣曲'], enPatterns: ['sonata', 'sonate'] },
  { en: 'Ballade', zh: '叙事曲', zhPatterns: ['叙事曲'], enPatterns: ['ballade', 'ballades'] },
  { en: 'Nocturne', zh: '夜曲', zhPatterns: ['夜曲'], enPatterns: ['nocturne', 'nocturnes'] },
  { en: 'Scherzo', zh: '谐谑曲', zhPatterns: ['谐谑曲', '诙谐曲'], enPatterns: ['scherzo', 'scherzos'] },
  { en: 'Impromptu', zh: '即兴曲', zhPatterns: ['即兴曲'], enPatterns: ['impromptu', 'impromptus'] },
  { en: 'Partita', zh: '帕蒂塔', zhPatterns: ['帕蒂塔'], enPatterns: ['partita', 'partitas'] },
  { en: 'Suite', zh: '组曲', zhPatterns: ['组曲'], enPatterns: ['suite', 'suites'] },
  { en: 'Etude', zh: '练习曲', zhPatterns: ['练习曲'], enPatterns: ['etude', 'etudes', 'etuden'] },
  { en: 'Prelude', zh: '前奏曲', zhPatterns: ['前奏曲'], enPatterns: ['prelude', 'preludes'] },
  { en: 'Waltz', zh: '圆舞曲', zhPatterns: ['圆舞曲'], enPatterns: ['waltz', 'waltzes', 'valse'] },
  { en: 'Mazurka', zh: '玛祖卡', zhPatterns: ['玛祖卡', '马祖卡'], enPatterns: ['mazurka', 'mazurkas'] },
  { en: 'Polonaise', zh: '波兰舞曲', zhPatterns: ['波兰舞曲'], enPatterns: ['polonaise', 'polonaises'] },
  { en: 'Rhapsody', zh: '狂想曲', zhPatterns: ['狂想曲'], enPatterns: ['rhapsody', 'rhapsodie'] },
  { en: 'Intermezzo', zh: '间奏曲', zhPatterns: ['间奏曲'], enPatterns: ['intermezzo', 'intermezzi', 'intermezzos'] },
  { en: 'Fantasia', zh: '幻想曲', zhPatterns: ['幻想曲'], enPatterns: ['fantasia', 'fantasie', 'fantasy'] },
  { en: 'Variations', zh: '变奏曲', zhPatterns: ['变奏曲'], enPatterns: ['variations', 'variationen'] },
  { en: 'Klavierstucke', zh: '钢琴小品', zhPatterns: ['钢琴小品'], enPatterns: ['klavierstucke', 'klavierstücke', 'pieces for piano'] },
  { en: 'Requiem', zh: '安魂曲', zhPatterns: ['安魂曲'], enPatterns: ['requiem'] },
  { en: 'Mass', zh: '弥撒', zhPatterns: ['弥撒曲', '弥撒'], enPatterns: ['mass', 'messe'] },
]

const CATALOGUE_TOKEN_RE = /^(bwv|op|kv|k|d|hob|rv|woo|wab|s|hwv|twv|wq|mwv|sz|trv|fp|l)\.?\s*(\d+[a-z]?)(?:\s*(?:no|nr)\.?\s*(\d+))?$/iu
const CATALOGUE_HOB_INLINE_RE = /\bhob\.?\s*([ivxlcdm]{1,6})\s*[:/\s-]+\s*(\d+[a-z]?)\b/iu
const CATALOGUE_INLINE_RE = /\b(bwv|op|kv|k|d|hob|rv|woo|wab|hwv|twv|s)\.?\s*(\d+[a-z]?)(?:\s*(?:no|nr)\.?\s*(\d+))?\b/iu
const CATALOGUE_OWNER_PREFIX: Record<string, string> = {
  bwv: 'bach',
  kv: 'mozart',
  wab: 'bruckner',
  rv: 'vivaldi',
  hob: 'haydn',
  hwv: 'handel',
}

function isHanText(s: string): boolean {
  return /[\u3400-\u9fff]/.test(s)
}

function stripDiacritics(s: string): string {
  return s.normalize('NFD').replace(/[\u0300-\u036f]/g, '')
}

function parseChineseOrArabicNumber(raw: string): number | null {
  const s = raw.trim()
  if (!s) return null
  if (/^\d+$/.test(s)) {
    const n = Number(s)
    return n >= 1 && n <= 999 ? n : null
  }
  const map: Record<string, number> = {
    零: 0, 〇: 0, 一: 1, 二: 2, 两: 2, 三: 3, 四: 4, 五: 5, 六: 6, 七: 7, 八: 8, 九: 9,
  }
  let acc = 0
  let cur = 0
  for (const ch of s) {
    if (ch === '百') {
      acc += (cur || 1) * 100
      cur = 0
    } else if (ch === '十') {
      acc += (cur || 1) * 10
      cur = 0
    } else if (map[ch] !== undefined) {
      cur = map[ch]
    } else {
      return null
    }
  }
  const total = acc + cur
  return total >= 1 && total <= 999 ? total : null
}

function deriveShortZhPerson(
  zhName: string,
  enName: string,
  _kind: 'composer' | 'performer',
  aliases: readonly string[] = [],
): string {
  const enNorm = stripDiacritics(enName).toLowerCase().trim()
  if (COMPOSER_ZH_SHORT_OVERRIDES[enNorm]) {
    return COMPOSER_ZH_SHORT_OVERRIDES[enNorm]
  }
  if (!isHanText(zhName)) {
    return deriveShortEnPerson(enName)
  }
  // Keep orchestras / ensembles intact (e.g. "柏林爱乐乐团", "阿玛迪斯四重奏")
  if (/(?:乐团|乐队|四重奏|三重奏|五重奏|合唱团|室内乐|合奏团|爱乐)$/.test(zhName)) {
    return zhName
  }
  const parts = zhName.split(/[·・\s]+/).filter(Boolean)
  if (parts.length >= 2) {
    const first = parts[0]
    const last = parts[parts.length - 1]
    if (aliases.length > 0 && first.length >= 2) {
      const aliasKeys = new Set(aliases.map(normalizeCatalogKey))
      if (aliasKeys.has(normalizeCatalogKey(first)) && !aliasKeys.has(normalizeCatalogKey(last))) {
        return first
      }
    }
    if (last.length >= 2) return last
  }
  return zhName
}

function deriveShortEnPerson(enName: string): string {
  const clean = stripDiacritics(enName).trim()
  if (/\b(?:Orchestra|Philharmonic|Philharmoniker|Quartet|Quartett|Trio|Quintet|Ensemble|Choir|Chorus|Consort|Academy|Players)\b/i.test(clean)) {
    return clean
  }
  if (/^richard strauss$/i.test(clean)) return 'Richard Strauss'
  if (/^johann strauss/i.test(clean)) return 'Johann Strauss'
  if (/^clara schumann$/i.test(clean)) return 'Clara Schumann'
  if (/^carl philipp emanuel bach$/i.test(clean)) return 'C.P.E. Bach'
  const parts = clean.split(/\s+/).filter(Boolean)
  if (parts.length >= 2) {
    const last = parts[parts.length - 1]
    if (last.length >= 3) return last
  }
  return clean
}

function expandChineseShorthands(raw: string): string {
  let text = raw
  for (const [re, repl] of CHINESE_SHORTHAND_EXPANSIONS) {
    text = text.replace(re, repl)
  }
  return text
}

function splitSmartTokens(raw: string): string[] {
  const folded = foldUtf16String(raw).trim()
  if (!folded) return []
  // Insert spaces between Han <-> Latin/Digits while keeping Chinese ordinals ("第9交响曲")
  // and tonal keys ("b小调", "降B大调") unbroken!
  const spaced = folded
    .replace(/([a-z0-9])([\u3400-\u9fff])/giu, (match, left, right, offset, full) => {
      // Keep "b小调" / "C大调" / "第9交响曲" glued
      if (/^[a-g]$/i.test(left) && (right === '大' || right === '小') && full[offset + 2] === '调') {
        return match
      }
      if (/^\d$/.test(left) && offset > 0 && full[offset - 1] === '第') {
        return match
      }
      return `${left} ${right}`
    })
    .replace(/([\u3400-\u9fff])([a-z0-9])/giu, (match, left, right) => {
      // Keep "第9", "升c", "降B" glued
      if (left === '第' && /\d/.test(right)) return match
      if ((left === '升' || left === '降') && /[a-g]/i.test(right)) return match
      return `${left} ${right}`
    })
    .replace(/\b(bwv|op|kv|k|d|hob|rv|woo|wab|hwv|twv|s)\.\s*(\d)/giu, '$1 $2')
    .replace(/\b(bwv|op|kv|k|d|hob|rv|woo|wab|hwv|twv)(\d)/giu, '$1 $2')
    .replace(/[，,、；;：:·•/\\|()（）\[\]【】《》「」"'`]+/gu, ' ')
    .trim()

  const rawParts = spaced.split(/\s+/).filter(Boolean)
  // Re-glue catalogue prefix + number (and optional No. N, e.g. ["op", "27", "no", "2"] -> ["op 27 no 2"])
  const merged: string[] = []
  for (let i = 0; i < rawParts.length; i++) {
    const cur = rawParts[i]
    const next = rawParts[i + 1]
    if (
      next &&
      /^(bwv|op|kv|k|d|hob|rv|woo|wab|hwv|twv|s|no|nr)$/i.test(cur) &&
      /^\d+[a-z]?$/i.test(next)
    ) {
      let glued = `${cur} ${next}`
      i += 1
      if (
        rawParts[i + 1] &&
        rawParts[i + 2] &&
        /^(no|nr)\.?$/i.test(rawParts[i + 1]) &&
        /^\d+$/i.test(rawParts[i + 2])
      ) {
        glued += ` no ${rawParts[i + 2]}`
        i += 2
      }
      merged.push(glued)
    } else {
      merged.push(cur)
    }
  }
  return merged
}

export interface ClassicalSearchIndex {
  conceptsByKey: Map<string, ClassicalSearchConcept[]>
  conceptsById: Map<string, ClassicalSearchConcept>
  genreSynonyms: Map<string, string[]>
  allConcepts: ClassicalSearchConcept[]
  supplementalWorks: SupplementalWorkSpec[]
  coreComposerKeys: Set<string>
  dictionary: ClassicalDictionary | null
}

const conceptTables = new WeakMap<object, Omit<ClassicalSearchIndex, "dictionary">>()
const indexCache = new WeakMap<CompiledClassicalCatalog, ClassicalSearchIndex>()
let fallbackIndex: ClassicalSearchIndex | null = null

function addConceptToMap(map: Map<string, ClassicalSearchConcept[]>, key: string, concept: ClassicalSearchConcept) {
  if (!key || key.length < 2) return
  let list = map.get(key)
  if (!list) {
    list = []
    map.set(key, list)
  }
  if (!list.includes(concept)) list.push(concept)
}

export function getClassicalSearchIndex(compiled: CompiledClassicalCatalog | null): ClassicalSearchIndex {
  if (compiled) {
    const cached = indexCache.get(compiled)
    if (cached) return cached
    // The full dictionary reuses the same bootstrap concepts but has more aliases.
    const shared = conceptTables.get(compiled.raw)
    if (shared) {
      const index = { ...shared, dictionary: compiled.dictionary }
      indexCache.set(compiled, index)
      return index
    }
  } else if (fallbackIndex) {
    return fallbackIndex
  }

  const conceptsByKey = new Map<string, ClassicalSearchConcept[]>()
  const conceptsById = new Map<string, ClassicalSearchConcept>()
  const allConcepts: ClassicalSearchConcept[] = []

  const registerConcept = (concept: ClassicalSearchConcept, registerCatalogueGlobally = false) => {
    conceptsById.set(concept.id, concept)
    allConcepts.push(concept)
    for (const a of concept.aliases) {
      const k = normalizeCatalogKey(a)
      if (k) {
        concept.keys.add(k)
        addConceptToMap(conceptsByKey, k, concept)
      }
    }
    if (concept.catalogue) {
      const ck = normalizeCatalogKey(concept.catalogue)
      if (ck) {
        concept.keys.add(ck)
        if (registerCatalogueGlobally || /^(bwv|kv|hob|rv|wab|woo)\d+/i.test(ck)) {
          addConceptToMap(conceptsByKey, ck, concept)
        }
      }
    }
  }

  // 1. Load bootstrap.json composers, performers, works, and aliases
  if (compiled?.raw) {
    const raw = compiled.raw
    const aliasByEntity = new Map<string, string[]>()
    for (const [aliasText, refs] of Object.entries(raw.alias || {})) {
      const name = aliasText.trim()
      if (!name || !Array.isArray(refs)) continue
      for (const ref of refs) {
        const eid = ref?.id
        if (!eid) continue
        let list = aliasByEntity.get(eid)
        if (!list) {
          list = []
          aliasByEntity.set(eid, list)
        }
        list.push(name)
      }
    }

    for (const c of Object.values(raw.composer || {})) {
      const aliases = Array.from(new Set([c.name, ...(aliasByEntity.get(c.id) || [])].filter(Boolean)))
      const enNorm = stripDiacritics(c.name).toLowerCase()
      const zhName = COMPOSER_ZH_SHORT_OVERRIDES[enNorm] || aliases.find(isHanText) || c.name
      const surname = c.name.trim().split(/\s+/).pop() || ''
      if (surname.length >= 4 && !aliases.includes(surname)) aliases.push(surname)
      registerConcept({
        id: c.id,
        kind: 'composer',
        enName: c.name,
        zhName,
        enShort: deriveShortEnPerson(c.name),
        zhShort: deriveShortZhPerson(zhName, c.name, 'composer', aliases),
        aliases,
        keys: new Set(),
      })
    }

    for (const p of Object.values(raw.performer || {})) {
      const aliases = Array.from(new Set([p.name, ...(aliasByEntity.get(p.id) || [])].filter(Boolean)))
      const zhName = aliases.find(isHanText) || p.name
      if (!isEnsembleName(p.name)) {
        const surname = p.name.trim().split(/\s+/).pop() || ''
        if (surname.length >= 4 && !GENERIC_GENRE_OR_ENSEMBLE_KEYS.has(normalizeCatalogKey(surname)) && !aliases.includes(surname)) {
          aliases.push(surname)
        }
      }
      registerConcept({
        id: p.id,
        kind: 'performer',
        enName: p.name,
        zhName,
        enShort: deriveShortEnPerson(p.name),
        zhShort: deriveShortZhPerson(zhName, p.name, 'performer', aliases),
        aliases,
        keys: new Set(),
      })
    }

    for (const w of Object.values(raw.work || {})) {
      const aliases = Array.from(new Set([w.name, ...(aliasByEntity.get(w.id) || [])].filter(Boolean)))
      const zhName = aliases.find(isHanText) || w.name
      registerConcept({
        id: w.id,
        kind: 'work',
        enName: w.name,
        zhName,
        catalogue: w.catalog || undefined,
        composerId: w.composer_id || undefined,
        aliases,
        keys: new Set(),
      })
    }
  }

  // 2. Merge CORE_COMPOSERS_TABLE & classicalMetadataPeople (Simplified Chinese takes priority!)
  const mergePeopleTable = (table: string, defaultKind: 'composer' | 'performer', preferShortZh: boolean) => {
    for (const line of table.split(/\r?\n/)) {
      const names = line.split('|').map(s => s.trim()).filter(Boolean)
      if (names.length < 2) continue
      const enName = names[0]
      const enKey = normalizeCatalogKey(enName)
      const zhFull = names[1] && isHanText(names[1]) ? names[1] : (names.find(isHanText) || enName)
      const existing = conceptsByKey.get(enKey)?.find(c => c.kind === defaultKind)
        || conceptsByKey.get(enKey)?.[0]
      const effectiveKind: 'composer' | 'performer' = existing?.kind === 'composer' ? 'composer' : defaultKind
      const zhShort = deriveShortZhPerson(zhFull, enName, effectiveKind, names)
      if (existing) {
        if (preferShortZh || !isHanText(existing.zhName)) {
          existing.zhName = zhFull
          existing.zhShort = zhShort
        }
        existing.enShort = deriveShortEnPerson(existing.enName)
        for (const n of names) {
          if (!existing.aliases.includes(n)) existing.aliases.push(n)
          const k = normalizeCatalogKey(n)
          if (k) {
            existing.keys.add(k)
            addConceptToMap(conceptsByKey, k, existing)
          }
        }
      } else {
        const aliases = [...names]
        if (!isEnsembleName(enName)) {
          const surname = enName.split(/\s+/).pop() || ''
          if (surname.length >= 4 && !GENERIC_GENRE_OR_ENSEMBLE_KEYS.has(normalizeCatalogKey(surname)) && !aliases.includes(surname)) {
            aliases.push(surname)
          }
        }
        registerConcept({
          id: `${defaultKind}:${enKey}`,
          kind: defaultKind,
          enName,
          zhName: zhFull,
          enShort: deriveShortEnPerson(enName),
          zhShort,
          aliases,
          keys: new Set(),
        })
      }
    }
  }
  mergePeopleTable(classicalMetadataPeople, 'performer', true)
  mergePeopleTable(CORE_COMPOSERS_TABLE, 'composer', true)

  // 3. Register supplemental famous classical works
  for (const sw of SUPPLEMENTAL_WORK_CONCEPTS) {
    let composerId: string | undefined
    for (const ct of sw.composerTokens || []) {
      const hit = conceptsByKey.get(normalizeCatalogKey(ct))?.find(c => c.kind === 'composer')
      if (hit) {
        composerId = hit.id
        break
      }
    }
    registerConcept({
      id: sw.id,
      kind: 'work',
      enName: sw.enName,
      zhName: sw.zhName,
      catalogue: sw.catalogue,
      composerId,
      aliases: sw.aliases,
      keys: new Set(),
    })
  }

  // 4. Build genre synonym map
  const genreSynonyms = new Map<string, string[]>()
  for (const group of GENRE_SYNONYM_GROUPS) {
    const normKeys = Array.from(new Set(group.map(normalizeCatalogKey).filter(Boolean)))
    for (const k of normKeys) {
      genreSynonyms.set(k, normKeys)
    }
  }

  const coreComposerKeys = new Set<string>()
  for (const line of CORE_COMPOSERS_TABLE.split(/\r?\n/)) {
    const first = line.split('|')[0]?.trim()
    if (first) coreComposerKeys.add(normalizeCatalogKey(first))
  }
  for (const key of Object.keys(COMPOSER_ZH_SHORT_OVERRIDES)) {
    coreComposerKeys.add(normalizeCatalogKey(key))
  }

  const built: ClassicalSearchIndex = {
    conceptsByKey,
    conceptsById,
    genreSynonyms,
    allConcepts,
    supplementalWorks: SUPPLEMENTAL_WORK_CONCEPTS,
    coreComposerKeys,
    dictionary: compiled?.dictionary ?? null,
  }
  if (compiled) {
    indexCache.set(compiled, built)
    const { dictionary: _, ...tables } = built
    if (compiled.raw) conceptTables.set(compiled.raw, tables)
  } else fallbackIndex = built
  return built
}

function conceptFromDictionaryWork(w: Work, token: string): ClassicalSearchConcept {
  const keys = new Set<string>([normalizeCatalogKey(w.name)])
  if (token) keys.add(normalizeCatalogKey(token))
  if (w.catalogue) keys.add(normalizeCatalogKey(w.catalogue))
  keys.delete('')
  return {
    id: w.id,
    kind: 'work',
    enName: w.name,
    zhName: isHanText(token) ? token : w.name,
    catalogue: w.catalogue || undefined,
    composerId: w.composerId || undefined,
    aliases: [w.name, ...(token ? [token] : [])],
    keys,
  }
}

function lookupExactConcepts(token: string, index: ClassicalSearchIndex, allowGenericSingle = false): ClassicalSearchConcept[] {
  const key = normalizeCatalogKey(token)
  if (!key || key.length < 2) return []
  const isBlockedGeneric = !allowGenericSingle && GENERIC_GENRE_OR_ENSEMBLE_KEYS.has(key)
  const direct = index.conceptsByKey.get(key)
  if (direct?.length) {
    const filtered = isBlockedGeneric ? direct.filter(c => c.kind === 'work') : direct
    if (filtered.length) return filtered
  }

  // Fall back to full offline catalog dictionary (18.6k composers, 62k performers, 25k works, 149k aliases)
  if (index.dictionary && index.dictionary.possible(key)) {
    const refs = index.dictionary.alias(key)
    if (refs.length > 0) {
      const fromDict: ClassicalSearchConcept[] = []
      const seen = new Set<string>()
      for (const ref of refs) {
        if (isBlockedGeneric && (ref.kind === 'composer' || ref.kind === 'performer')) continue
        if (seen.has(`${ref.kind}:${ref.id}`)) continue
        seen.add(`${ref.kind}:${ref.id}`)
        if (ref.kind === 'composer') {
          const c = index.dictionary.composer(ref.id)
          if (c) {
            const zhName = isHanText(token) ? token : c.name
            fromDict.push({
              id: c.id,
              kind: 'composer',
              enName: c.name,
              zhName,
              enShort: deriveShortEnPerson(c.name),
              zhShort: deriveShortZhPerson(zhName, c.name, 'composer'),
              aliases: [c.name, token],
              keys: new Set([key, normalizeCatalogKey(c.name)].filter(Boolean)),
            })
          }
        } else if (ref.kind === 'performer') {
          const p = index.dictionary.performer(ref.id)
          if (p) {
            const zhName = isHanText(token) ? token : p.name
            fromDict.push({
              id: p.id,
              kind: 'performer',
              enName: p.name,
              zhName,
              enShort: deriveShortEnPerson(p.name),
              zhShort: deriveShortZhPerson(zhName, p.name, 'performer'),
              aliases: [p.name, token],
              keys: new Set([key, normalizeCatalogKey(p.name)].filter(Boolean)),
            })
          }
        } else if (ref.kind === 'work') {
          const w = index.dictionary.work(ref.id)
          if (w) fromDict.push(conceptFromDictionaryWork(w, token))
        }
        if (fromDict.length >= 12) break
      }
      if (fromDict.length > 0) return fromDict
    }
  }
  return []
}

function findConceptsForToken(token: string, index: ClassicalSearchIndex): ClassicalSearchConcept[] {
  const exact = lookupExactConcepts(token, index)
  if (exact.length) return exact
  const key = normalizeCatalogKey(token)
  if (!key || key.length < 2) return []

  if (key.length >= 3) {
    const hits: ClassicalSearchConcept[] = []
    for (const c of index.allConcepts) {
      for (const ck of c.keys) {
        if (ck.includes(key) || (key.length >= 5 && key.includes(ck) && ck.length >= 4)) {
          hits.push(c)
          break
        }
      }
      if (hits.length >= 6) break
    }
    return hits
  }
  return []
}

function tokenEquivalenceKeys(
  token: string,
  allQueryTokens: string[],
  index: ClassicalSearchIndex,
): string[] {
  const key = normalizeCatalogKey(token)
  if (!key) return []
  const out = new Set<string>([key])

  const queryComposerIds = new Set<string>()
  for (const qt of allQueryTokens) {
    if (qt === token) continue
    for (const c of findConceptsForToken(qt, index)) {
      if (c.kind === 'composer') queryComposerIds.add(c.id)
    }
  }

  const catMatch = token.match(CATALOGUE_TOKEN_RE)
  if (catMatch) {
    const catKey = normalizeCatalogKey(`${catMatch[1]}${catMatch[2]}`)
    out.add(catKey)
    if (queryComposerIds.size > 0) {
      for (const cid of queryComposerIds) {
        const w = lookupWorkByComposerAndCatalogue(cid, catMatch[1], catMatch[2], catMatch[3], index)
        if (w) {
          for (const wk of w.keys) out.add(wk)
        }
      }
    }
  }

  const genreHit = index.genreSynonyms.get(key)
  if (genreHit) {
    for (const g of genreHit) out.add(g)
  }

  const concepts = findConceptsForToken(token, index)
  for (const c of concepts) {
    if (c.kind === 'work' && queryComposerIds.size > 0 && c.composerId && !queryComposerIds.has(c.composerId)) {
      continue
    }
    for (const ck of c.keys) {
      if (ck.length >= 2) out.add(ck)
    }
    if (c.catalogue) {
      const ck = normalizeCatalogKey(c.catalogue)
      if (ck) out.add(ck)
    }
  }

  return Array.from(out)
}

/**
 * Matches a user search query against a track using multilingual classical normalization:
 * - "交响练习曲", "舒曼op13", "etudes symphoniques", "symphonic etudes", "肯普夫" all match!
 * - Preserves plain substring & folded-text matching for non-classical tracks.
 */
export function matchesClassicalTrackQuery(
  rawQuery: string,
  track: TrackInfo,
  display: ClassicalDisplayFields | null,
  compiled: CompiledClassicalCatalog | null,
  extraTexts: Array<string | null | undefined> = [],
): boolean {
  const trimmed = rawQuery.trim()
  if (!trimmed) return true

  return compileTrackQuery(trimmed, compiled)(trackSearchText(track, display, extraTexts))
}

export function trackSearchText(
  track: TrackInfo, display: ClassicalDisplayFields | null,
  extraTexts: Array<string | null | undefined>,
): string {
  const enDisplay = display ? applyMetadataLanguage(display, 'en') : null
  const zhDisplay = display ? applyMetadataLanguage(display, 'zh') : null
  const parentTitle = extractVideoTitle(track)

  const haystackParts = [
    track.title,
    track.artist,
    track.album,
    parentTitle !== track.title ? parentTitle : '',
    display?.composer,
    display?.headline,
    display?.catalogue,
    display?.performer,
    display?.recordingDate,
    display?.note,
    enDisplay?.composer,
    enDisplay?.headline,
    enDisplay?.performer,
    zhDisplay?.composer,
    zhDisplay?.headline,
    zhDisplay?.performer,
    ...extraTexts,
  ].filter((s): s is string => Boolean(s && s.trim()))

  return normalizeCatalogKey(haystackParts.join(' '))
}

export function compileTrackQuery(query: string, compiled: CompiledClassicalCatalog | null) {
  const trimmed = query.trim()
  const whole = normalizeCatalogKey(trimmed)
  const expanded = expandChineseShorthands(trimmed)
  const tokens = splitSmartTokens(expanded)
  if (!tokens.length) return (_text: string) => true
  const index = getClassicalSearchIndex(compiled)
  const phrases = tokens.length >= 2
    ? findConceptsForToken(expanded, index).flatMap(c => [...c.keys].filter(k => k.length >= 2))
    : []
  const groups = tokens.map(token => tokenEquivalenceKeys(token, tokens, index).filter(Boolean))
  return (text: string) =>
    (!!whole && text.includes(whole)) ||
    phrases.some(k => text.includes(k)) ||
    groups.every(keys => keys.some(k => text.includes(k)))
}

// --- Canonical Work Resolution & Clean Title Helpers ---

interface ParsedStructuredWork {
  genre: GenrePair
  ordinal: number | null
  keyEn: string | null // e.g. "B minor", "C major", "B-flat major"
  keyZh: string | null // e.g. "B小调", "降B大调"
}

function formatPrettyCatalogue(prefixRaw: string, numRaw: string, subRaw?: string): string {
  const pLower = prefixRaw.toLowerCase()
  if (pLower.startsWith('hob') && pLower.length > 3) {
    const roman = prefixRaw.slice(3).toUpperCase()
    return `Hob. ${roman}:${numRaw}`
  }
  const prefix =
    pLower === 'op' ? 'Op.'
    : pLower === 'k' ? 'K.'
    : pLower === 'd' ? 'D.'
    : pLower === 's' ? 'S.'
    : pLower === 'l' ? 'L.'
    : pLower === 'hob' ? 'Hob.'
    : pLower === 'woo' ? 'WoO'
    : prefixRaw.toUpperCase()
  const base = `${prefix} ${numRaw}`
  return subRaw ? `${base} No. ${subRaw}` : base
}

/**
 * Strips verbose OpenOpus key/catalogue/orchestration suffixes so search queries stay concise and high-recall:
 * - "String Quartet no. 14 in C sharp minor, op. 131" -> "String Quartet No. 14"
 * - "Partita no. 2 for Solo Violin in D minor, BWV.1004" -> "Partita No. 2"
 * - "Piano Sonata in B minor, S.178" -> "Piano Sonata in B minor" (keeps key when there is NO ordinal!)
 * - "Arabesque, op. 18" -> "Arabesque"
 * - "Symphony no. 9 in D minor, op. 125, \"Choral\"" -> "Symphony No. 9"
 */
function conciseEnWorkTitle(rawName: string): string {
  let s = stripDiacritics(rawName).trim()
  // Remove trailing catalogue clause (e.g. ", op. 131", ", BWV.1004", ", K.488", ", D.959", ", S.178", ", BB127, Sz.119")
  s = s.replace(/,\s*(?:op\.?|bwv\.?|kv?\.?|d\.?|s\.?|wab\.?|rv\.?|hob\.?|woo|bb\.?|sz\.?|hwv\.?|twv\.?|l\.?)\s*[\w.:-]+.*$/i, '')
  s = s.replace(/\s+(?:op\.?|bwv\.?|kv?\.?|d\.?|s\.?|wab\.?|rv\.?|hob\.?|woo)\s*\d+[\w.-]*$/i, '')
  // Remove quoted nickname tails if already preceded by numbered form (keep nickname separately when useful)
  s = s.replace(/,\s*["“][^"”]+["”]\s*$/u, '')
  // Normalize "no. 14" -> "No. 14"
  s = s.replace(/\bno\.?\s*(\d+)/gi, 'No. $1')
  // For numbered standard forms, strip verbose "for Solo Violin" and "in C sharp minor"
  if (/\bNo\.\s*\d+\b/i.test(s)) {
    s = s.replace(/\s+for\s+Solo\s+\w+/gi, '')
    s = s.replace(/\s+in\s+[A-G](?:\s*[-]?\s*(?:flat|sharp))?\s+(?:major|minor)\b/gi, '')
  } else {
    // For unnumbered works like "Violin Concerto in D major", keep key ONLY for bare "Sonata" / "Fantasia" / "Mass" / "Prelude"
    const needsKey = /\b(?:Sonata|Fantasia|Fantasie|Fantasy|Mass|Messe|Prelude|Fugue|Toccata)\b/i.test(s)
    if (!needsKey) {
      s = s.replace(/\s+in\s+[A-G](?:\s*[-]?\s*(?:flat|sharp))?\s+(?:major|minor)\b/gi, '')
    }
  }
  return s.replace(/[\s,;:-]+$/g, '').replace(/\s+/g, ' ').trim()
}

/**
 * Derives a natural concise Simplified Chinese search title from an English canonical work title
 * when the work isn't in the curated Chinese nickname list.
 */
function conciseZhFromEnWorkTitle(enName: string): string {
  const clean = conciseEnWorkTitle(enName)
  // Exact numbered genre pattern: "Piano Sonata No. 32" -> "第32钢琴奏鸣曲"
  const numMatch = clean.match(/^(.+?)\s+No\.\s*(\d+)$/i)
  if (numMatch) {
    const genreKey = normalizeCatalogKey(numMatch[1])
    const g = STRUCTURED_GENRES.find(gp => normalizeCatalogKey(gp.en) === genreKey)
    if (g) return `第${numMatch[2]}${g.zh}`
  }
  // Key + genre: "Piano Sonata in B minor" -> "B小调钢琴奏鸣曲"
  const keyMatch = clean.match(/^(.+?)\s+in\s+([A-G])(?:\s*[-]?\s*(flat|sharp))?\s+(major|minor)$/i)
  if (keyMatch) {
    const genreKey = normalizeCatalogKey(keyMatch[1])
    const g = STRUCTURED_GENRES.find(gp => normalizeCatalogKey(gp.en) === genreKey)
    if (g) {
      const acc = keyMatch[3]?.toLowerCase() === 'flat' ? '降' : keyMatch[3]?.toLowerCase() === 'sharp' ? '升' : ''
      const mode = keyMatch[4].toLowerCase() === 'major' ? '大' : '小'
      return `${acc}${keyMatch[2].toUpperCase()}${mode}调${g.zh}`
    }
  }
  // Bare genre (also handles counted sets like "4 Impromptus" -> "即兴曲", "Three Intermezzos" -> "间奏曲")
  const strippedCount = clean.replace(/^(?:\d+|two|three|four|five|six|seven|eight|nine|ten|twelve|twenty[- ]four)\s+/i, '')
  const cleanKey = normalizeCatalogKey(strippedCount)
  const bare = STRUCTURED_GENRES.find(
    gp => gp.enPatterns.some(p => normalizeCatalogKey(p) === cleanKey) || normalizeCatalogKey(gp.en) === cleanKey,
  )
  if (bare) return bare.zh
  return ''
}

function findSupplementalForWork(
  composerId: string | undefined,
  catalogue: string | undefined,
  workName: string | undefined,
  index: ClassicalSearchIndex,
): SupplementalWorkSpec | null {
  const catKey = catalogue ? normalizeCatalogKey(catalogue) : ''
  const nameKey = workName ? normalizeCatalogKey(workName) : ''
  for (const sw of index.supplementalWorks) {
    const swConcept = index.conceptsById.get(sw.id)
    if (composerId && swConcept?.composerId && swConcept.composerId !== composerId) continue
    if (catKey && sw.catalogue && normalizeCatalogKey(sw.catalogue) === catKey) return sw
    if (nameKey && sw.aliases.some(a => normalizeCatalogKey(a) === nameKey)) return sw
  }
  return null
}

function lookupWorkByComposerAndCatalogue(
  composerId: string,
  catPrefix: string,
  catNum: string,
  catSub: string | undefined,
  index: ClassicalSearchIndex,
): ClassicalSearchConcept | null {
  const fullTag = `${catPrefix}${catNum}${catSub ? `no${catSub}` : ''}`
  const baseTag = `${catPrefix}${catNum}`
  const fullCatKey = normalizeCatalogKey(fullTag)
  const baseCatKey = normalizeCatalogKey(baseTag)

  // 1. Check supplemental works first (richest ZH + multilingual aliases)
  for (const sw of index.supplementalWorks) {
    const c = index.conceptsById.get(sw.id)
    if (!c || c.composerId !== composerId || !sw.catalogue) continue
    const swCatKey = normalizeCatalogKey(sw.catalogue)
    if (swCatKey === fullCatKey || (!catSub && swCatKey === baseCatKey)) return c
  }

  // 2. Check full 24,999-work offline dictionary O(1) via `${composerId}|${tag}${num}`!
  if (index.dictionary) {
    const tryKeys = catSub
      ? [normalizeCatalogKey(`${composerId}|${fullTag}`), normalizeCatalogKey(`${composerId}|${baseTag}`)]
      : [normalizeCatalogKey(`${composerId}|${baseTag}`)]
    for (const lookupKey of tryKeys) {
      if (!index.dictionary.possible(lookupKey)) continue
      const refs = index.dictionary.alias(lookupKey).filter(r => r.kind === 'work')
      for (const ref of refs) {
        const w = index.dictionary.work(ref.id)
        if (w && w.composerId === composerId) {
          return conceptFromDictionaryWork(w, '')
        }
      }
    }
  }

  // 3. Fallback: scan bootstrap concepts
  return (
    index.allConcepts.find(
      c =>
        c.kind === 'work' &&
        c.composerId === composerId &&
        c.catalogue &&
        (normalizeCatalogKey(c.catalogue) === fullCatKey || normalizeCatalogKey(c.catalogue) === baseCatKey),
    ) ?? null
  )
}

function lookupWorkByComposerAndStructured(
  composerId: string,
  parsed: ParsedStructuredWork,
  index: ClassicalSearchIndex,
): ClassicalSearchConcept | null {
  // 1. Numbered genre (e.g. Symphony No. 9, Piano Concerto No. 3, Ballade No. 1)
  if (parsed.ordinal !== null) {
    const genreCandidates =
      parsed.genre.en === 'Sonata'
        ? ['Piano Sonata', 'Violin Sonata', 'Cello Sonata', 'Sonata']
        : parsed.genre.en === 'Concerto'
          ? ['Piano Concerto', 'Violin Concerto', 'Cello Concerto', 'Concerto']
          : [parsed.genre.en]

    for (const gEn of genreCandidates) {
      const aliasKey = normalizeCatalogKey(`${gEn}No${parsed.ordinal}`)
      // Check supplemental first
      for (const sw of index.supplementalWorks) {
        const c = index.conceptsById.get(sw.id)
        if (c && c.composerId === composerId && c.keys.has(aliasKey)) return c
      }
      // Check full dictionary filtered strictly by composerId!
      if (index.dictionary && index.dictionary.possible(aliasKey)) {
        const hits = index.dictionary
          .alias(aliasKey)
          .filter(r => r.kind === 'work')
          .map(r => index.dictionary!.work(r.id))
          .filter((w): w is Work => Boolean(w && w.composerId === composerId))
        if (hits.length > 0) {
          // Prefer non-title canonical work with a catalogue or matching key
          const best =
            (parsed.keyEn ? hits.find(w => w.name.toLowerCase().includes(parsed.keyEn!.toLowerCase())) : null)
            || hits.find(w => Boolean(w.catalogue))
            || hits[0]
          return conceptFromDictionaryWork(best, '')
        }
      }
      // Check bootstrap
      const bootHit = index.allConcepts.find(
        c => c.kind === 'work' && c.composerId === composerId && c.keys.has(aliasKey),
      )
      if (bootHit) return bootHit
    }
    return null
  }

  // 2. Unnumbered genre (+ optional key), e.g. "Liszt Piano Sonata in B minor" or "Brahms Violin Concerto"
  for (const sw of index.supplementalWorks) {
    const c = index.conceptsById.get(sw.id)
    if (!c || c.composerId !== composerId) continue
    const swEnLower = stripDiacritics(sw.enName).toLowerCase()
    const genreMatches =
      swEnLower.includes(parsed.genre.en.toLowerCase()) ||
      (parsed.genre.en === 'Sonata' && swEnLower.includes('sonata')) ||
      (parsed.genre.en === 'Concerto' && swEnLower.includes('concerto'))
    if (!genreMatches) continue
    if (parsed.keyEn && !swEnLower.includes(parsed.keyEn.toLowerCase())) continue
    return c
  }

  // Check full dictionary for composer + genre (+ key) via standard title alias
  if (index.dictionary) {
    const tryAliases: string[] = []
    if (parsed.keyEn) {
      const forms = parsed.genre.en === 'Sonata' ? ['Piano Sonata', 'Sonata', 'Violin Sonata', 'Cello Sonata'] : [parsed.genre.en]
      for (const f of forms) tryAliases.push(`${f} in ${parsed.keyEn}`)
    }
    tryAliases.push(parsed.genre.en)
    for (const a of tryAliases) {
      const k = normalizeCatalogKey(a)
      if (!index.dictionary.possible(k)) continue
      const hits = index.dictionary
        .alias(k)
        .filter(r => r.kind === 'work')
        .map(r => index.dictionary!.work(r.id))
        .filter((w): w is Work => Boolean(w && w.composerId === composerId))
      if (hits.length === 1) return conceptFromDictionaryWork(hits[0], '')
    }
  }
  return null
}

function parseStructuredWorkPhrase(text: string, allowBareGenre = false): { parsed: ParsedStructuredWork; remaining: string } | null {
  // 1. Chinese key + ordinal + genre: e.g. "降B大调第21钢琴奏鸣曲", "b小调奏鸣曲", "第9交响曲", "第三钢琴协奏曲", "小提琴协奏曲"
  const zhGenreAlt = STRUCTURED_GENRES.flatMap(g => g.zhPatterns)
    .sort((a, b) => b.length - a.length)
    .join('|')
  const zhRe = new RegExp(
    `(?:(升|降)?([A-Ga-g])\\s*([大小])调\\s*)?(?:第\\s*([0-9一二两三四五六七八九十百]{1,4})\\s*(?:号|首)?)?(${zhGenreAlt})(?:\\s*(?:第?\\s*([0-9一二两三四五六七八九十]{1,3})))?`,
    'u',
  )
  const zhM = text.match(zhRe)
  if (zhM) {
    const [, accZh, noteZh, modeZh, ordBefore, genreStr, ordAfter] = zhM
    const genre = STRUCTURED_GENRES.find(g => g.zhPatterns.includes(genreStr))
    if (genre) {
      const ordStr = ordBefore || ordAfter || ''
      const ordinal = ordStr ? parseChineseOrArabicNumber(ordStr) : null
      let keyEn: string | null = null
      let keyZh: string | null = null
      if (noteZh && modeZh) {
        const accEn = accZh === '降' ? '-flat' : accZh === '升' ? '-sharp' : ''
        keyEn = `${noteZh.toUpperCase()}${accEn} ${modeZh === '大' ? 'major' : 'minor'}`
        keyZh = `${accZh || ''}${noteZh.toUpperCase()}${modeZh}调`
      }
      // Require either ordinal, key, specific instrument+genre (like 小提琴协奏曲), or standalone bare genre when allowed
      const isSpecificInstrumentGenre = genre.zh.length >= 4
      const fullMatch = zhM[0]
      const beforeChar = zhM.index && zhM.index > 0 ? text[zhM.index - 1] : ''
      const isPartOfCompoundTitle = !ordBefore && !noteZh && /[\u3400-\u9fff]/.test(beforeChar)
      const isStandaloneBareGenre = allowBareGenre && text.trim() === fullMatch.trim()
      if (!isPartOfCompoundTitle && (ordinal !== null || keyEn !== null || isSpecificInstrumentGenre || isStandaloneBareGenre)) {
        const remaining = (text.slice(0, zhM.index) + ' ' + text.slice((zhM.index || 0) + fullMatch.length))
          .replace(/\s+/g, ' ')
          .trim()
        return { parsed: { genre, ordinal, keyEn, keyZh }, remaining }
      }
    }
  }

  // 2. English genre + ordinal + key: e.g. "Symphony No. 9", "Piano Concerto 3", "Piano Sonata in B minor", "Violin Concerto"
  const enGenreAlt = STRUCTURED_GENRES.flatMap(g => g.enPatterns)
    .sort((a, b) => b.length - a.length)
    .map(p => p.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'))
    .join('|')
  const enRe = new RegExp(
    `\\b(${enGenreAlt})(?:\\s+(?:no\\.?|nr\\.?)?\\s*(\\d{1,3}))?(?:\\s+in\\s+([A-G])(?:\\s*[- ]?\\s*(flat|sharp))?\\s+(major|minor))?\\b`,
    'iu',
  )
  const enM = stripDiacritics(text).match(enRe)
  if (enM) {
    const [, genreRaw, ordRaw, noteEn, accEnRaw, modeEn] = enM
    const gKey = normalizeCatalogKey(genreRaw)
    const genre = STRUCTURED_GENRES.find(g => g.enPatterns.some(p => normalizeCatalogKey(p) === gKey))
    if (genre) {
      const ordinal = ordRaw ? Number(ordRaw) : null
      let keyEn: string | null = null
      let keyZh: string | null = null
      if (noteEn && modeEn) {
        const accEn = accEnRaw?.toLowerCase() === 'flat' ? '-flat' : accEnRaw?.toLowerCase() === 'sharp' ? '-sharp' : ''
        const accZh = accEnRaw?.toLowerCase() === 'flat' ? '降' : accEnRaw?.toLowerCase() === 'sharp' ? '升' : ''
        keyEn = `${noteEn.toUpperCase()}${accEn} ${modeEn.toLowerCase()}`
        keyZh = `${accZh}${noteEn.toUpperCase()}${modeEn.toLowerCase() === 'major' ? '大' : '小'}调`
      }
      const isSpecific = genre.en.includes(' ')
      if (ordinal !== null || keyEn !== null || isSpecific) {
        const start = enM.index || 0
        const remaining = (text.slice(0, start) + ' ' + text.slice(start + enM[0].length))
          .replace(/\s+/g, ' ')
          .trim()
        return { parsed: { genre, ordinal, keyEn, keyZh }, remaining }
      }
    }
  }
  return null
}

function queryDedupeKey(q: string): string {
  // Collapse Chinese vs Arabic numerals in ordinals ("第9交响曲" == "第九交响曲") so we don't waste a slot
  const normalizedOrdinals = q.replace(/第\s*([一二两三四五六七八九十百]{1,4})/gu, (_, cn) => {
    const n = parseChineseOrArabicNumber(cn)
    return n !== null ? `第${n}` : `第${cn}`
  })
  return normalizeCatalogKey(normalizedOrdinals)
}

function dedupeQueries(list: string[], maxCount: number): string[] {
  const out: string[] = []
  const seen = new Set<string>()
  for (const raw of list) {
    const clean = raw.replace(/\s+/g, ' ').trim()
    const norm = queryDedupeKey(clean)
    if (!clean || !norm || seen.has(norm)) continue
    seen.add(norm)
    out.push(clean)
    if (out.length >= maxCount) break
  }
  return out
}

/**
 * Builds a complete, platform-aware classical search plan for ANY user query.
 * - Maps shorthand / opus / Chinese nickname / foreign title / performer combos to a cohesive set of
 *   concise, high-recall queries tailored to Bilibili, NetEase, and YouTube.
 * - Non-classical queries return `[original]` everywhere (zero extra API calls).
 */
export function buildExploreClassicalSearchPlan(
  rawQuery: string,
  compiled: CompiledClassicalCatalog | null,
): ExploreClassicalSearchPlan {
  const original = rawQuery.trim()
  const emptyPlan: ExploreClassicalSearchPlan = {
    original,
    isClassical: false,
    allVariants: original ? [original] : [],
    byPlatform: {
      bilibili: original ? [original] : [],
      netease: original ? [original] : [],
      youtube: original ? [original] : [],
      qq: original ? [original] : [],
    },
    relevanceKeys: [],
    composerKeys: [],
    workKeys: [],
    performerKeys: [],
  }
  if (!original) return emptyPlan

  const index = getClassicalSearchIndex(compiled)
  const expandedInput = expandChineseShorthands(original)

  let matchedComposer: ClassicalSearchConcept | null = null
  let matchedPerformer: ClassicalSearchConcept | null = null
  let matchedWork: ClassicalSearchConcept | null = null
  let matchedCatPrefix = ''
  let matchedCatNum = ''
  let matchedCatSub: string | undefined
  let matchedCatalogue = ''
  let structuredWork: ParsedStructuredWork | null = null

  // Step 0: Extract explicit movement clause first so unspaced inputs like
  // "贝多芬第一交响曲第二乐章" never lose "第二" during parsing or expansion.
  let working = expandedInput
  const extractedMvt = extractMovement(working)
  if (extractedMvt) {
    working = extractedMvt.remaining
  }

  // Step 1: Extract catalogue number first if present anywhere (e.g. "Op. 13", "BWV 1004", "K. 488", "Hob. XVI:52", "Op. 27 No. 2")
  const hobCat = working.match(CATALOGUE_HOB_INLINE_RE)
  if (hobCat) {
    matchedCatPrefix = `hob${hobCat[1].toLowerCase()}`
    matchedCatNum = hobCat[2]
    matchedCatalogue = `Hob. ${hobCat[1].toUpperCase()}:${hobCat[2]}`
    working = (working.slice(0, hobCat.index) + ' ' + working.slice((hobCat.index || 0) + hobCat[0].length))
      .replace(/\s+/g, ' ')
      .trim()
  } else {
    const inlineCat = working.match(CATALOGUE_INLINE_RE)
    if (inlineCat) {
      matchedCatPrefix = inlineCat[1]
      matchedCatNum = inlineCat[2]
      matchedCatSub = inlineCat[3]
      matchedCatalogue = formatPrettyCatalogue(matchedCatPrefix, matchedCatNum, matchedCatSub)
      working = (working.slice(0, inlineCat.index) + ' ' + working.slice((inlineCat.index || 0) + inlineCat[0].length))
        .replace(/\s+/g, ' ')
        .trim()
    }
  }

  // Step 2: Try whole-phrase unambiguous work match ONLY if there is no catalogue/person split needed
  const wholeHits = lookupExactConcepts(working, index)
  const wholeUniqueWork = wholeHits.find(c => {
    if (c.kind !== 'work') return false
    const sup = index.supplementalWorks.find(s => s.id === c.id)
    if (sup?.uniqueTitle) return true
    // Unambiguous single work in dictionary (non-generic)
    return wholeHits.filter(h => h.kind === 'work').length === 1 && !STRUCTURED_GENRES.some(g => normalizeCatalogKey(g.zh) === normalizeCatalogKey(working) || normalizeCatalogKey(g.en) === normalizeCatalogKey(working))
  })
  if (wholeUniqueWork && !matchedCatalogue) {
    matchedWork = wholeUniqueWork
    if (wholeUniqueWork.catalogue) matchedCatalogue = wholeUniqueWork.catalogue
    if (wholeUniqueWork.composerId) {
      matchedComposer = index.conceptsById.get(wholeUniqueWork.composerId) ?? null
    }
  }

  // Step 3: Parse tokens for composer & performer FIRST (so work disambiguation ALWAYS knows the composer!)
  let matchedPerformerRawZh = ''
  let matchedPerformerAmbiguous = false
  const unmatchedTokens: string[] = []
  const deferredWorkTokens: string[] = []
  if (!matchedWork) {
    // Check if there is a structured genre/ordinal/key phrase first, but ONLY strip it after we peek at tokens
    const tokens = splitGluedHanTokens(splitSmartTokens(working), index)
    const claimed = new Array<boolean>(tokens.length).fill(false)
    const consumed = new Array<boolean>(tokens.length).fill(false)

    // Pass A: Collect ALL person candidates first so dual-role artists (Furtwängler, Bernstein, etc.)
    // never steal the composer slot from the actual composer (e.g. "富特文格勒 贝九" -> perf=Furtwängler, comp=Beethoven)!
    const personCandidates: Array<{
      start: number
      span: number
      phrase: string
      composer: ClassicalSearchConcept | null
      performer: ClassicalSearchConcept | null
      ambiguous: boolean
    }> = []
    for (let i = 0; i < tokens.length; i++) {
      if (claimed[i]) continue
      for (const span of [3, 2, 1]) {
        if (i + span > tokens.length) continue
        if (claimed.slice(i, i + span).some(Boolean)) continue
        const phrase = tokens.slice(i, i + span).join(' ')
        const hits = lookupExactConcepts(phrase, index)
        if (!hits.length) continue
        const comp = hits.find(c => c.kind === 'composer') ?? null
        const perf = hits.find(c => c.kind === 'performer') ?? null
        if (comp || perf) {
          const distinctNames = new Set(hits.filter(c => c.kind === 'composer' || c.kind === 'performer').map(canonicalPersonKey))
          personCandidates.push({ start: i, span, phrase, composer: comp, performer: perf, ambiguous: distinctNames.size > 1 })
          for (let k = i; k < i + span; k++) claimed[k] = true
          break
        }
      }
    }

    // Assign roles: pure composers first -> core composers -> pure performers -> remaining dual-role
    // Never assign the SAME canonical person to both composer and performer (e.g. "拉赫玛尼诺夫 拉三").
    const usedCand = new Set<number>()
    const usedPersonKeys = new Set<string>()
    const isCoreComposer = (c: ClassicalSearchConcept | null) =>
      Boolean(c && index.coreComposerKeys.has(normalizeCatalogKey(c.enName)))

    // 1. Pure composers (no performer role)
    for (let idx = 0; idx < personCandidates.length; idx++) {
      const cand = personCandidates[idx]
      if (!matchedComposer && cand.composer && !cand.performer) {
        matchedComposer = cand.composer
        usedPersonKeys.add(canonicalPersonKey(cand.composer))
        usedCand.add(idx)
      }
    }
    // 2. Core composers (e.g. Rachmaninoff, Mahler, Liszt) if still no composer
    for (let idx = 0; idx < personCandidates.length; idx++) {
      if (usedCand.has(idx)) continue
      const cand = personCandidates[idx]
      if (!matchedComposer && cand.composer && isCoreComposer(cand.composer)) {
        matchedComposer = cand.composer
        usedPersonKeys.add(canonicalPersonKey(cand.composer))
        usedCand.add(idx)
      }
    }
    // 3. Performers (including dual-role conductors like Furtwängler / Bernstein / Klemperer)
    for (let idx = 0; idx < personCandidates.length; idx++) {
      if (usedCand.has(idx)) continue
      const cand = personCandidates[idx]
      if (!matchedPerformer && cand.performer) {
        const pKey = canonicalPersonKey(cand.performer)
        if (usedPersonKeys.has(pKey)) {
          usedCand.add(idx)
          continue
        }
        matchedPerformer = cand.performer
        matchedPerformerAmbiguous = cand.ambiguous
        if (isHanText(cand.phrase)) matchedPerformerRawZh = cand.phrase
        usedPersonKeys.add(pKey)
        usedCand.add(idx)
      }
    }
    // 4. Any remaining composer candidate
    for (let idx = 0; idx < personCandidates.length; idx++) {
      if (usedCand.has(idx)) continue
      const cand = personCandidates[idx]
      if (!matchedComposer && cand.composer) {
        const cKey = canonicalPersonKey(cand.composer)
        if (!usedPersonKeys.has(cKey)) {
          matchedComposer = cand.composer
          usedPersonKeys.add(cKey)
        }
        usedCand.add(idx)
      }
    }
    // Also consume duplicate mentions of an already-assigned person, while leaving any other
    // unassigned tokens unconsumed so they are never silently dropped from expanded queries.
    for (let idx = 0; idx < personCandidates.length; idx++) {
      if (usedCand.has(idx)) continue
      const cand = personCandidates[idx]
      if (
        (cand.composer && usedPersonKeys.has(canonicalPersonKey(cand.composer))) ||
        (cand.performer && usedPersonKeys.has(canonicalPersonKey(cand.performer)))
      ) {
        usedCand.add(idx)
      }
    }
    for (const idx of usedCand) {
      const cand = personCandidates[idx]
      for (let k = cand.start; k < cand.start + cand.span; k++) consumed[k] = true
    }

    // Infer composer from unambiguous catalogue prefix (BWV -> Bach, KV -> Mozart, WAB -> Bruckner, RV -> Vivaldi, Hob -> Haydn)
    if (!matchedComposer && matchedCatPrefix) {
      const catBase = matchedCatPrefix.toLowerCase().startsWith('hob') ? 'hob' : matchedCatPrefix.toLowerCase()
      const ownerToken = CATALOGUE_OWNER_PREFIX[catBase]
      if (ownerToken) {
        matchedComposer = lookupExactConcepts(ownerToken, index).find(c => c.kind === 'composer') ?? null
      }
    }

    // Reconstruct leftover text (after removing matched composer/performer) for work resolution!
    const leftoverTokens = tokens.filter((_, idx) => !consumed[idx])
    const leftoverText = leftoverTokens.join(' ').trim()

    // Pass B: Try exact work match on leftover phrase / sub-phrases (STRICTLY constrained by matchedComposer!)
    if (leftoverText) {
      const tryWorkLookup = (phrase: string): ClassicalSearchConcept | null => {
        const hits = lookupExactConcepts(phrase, index).filter(c => c.kind === 'work')
        if (!hits.length) return null
        if (matchedComposer) {
          const scoped = hits.filter(w => w.composerId === matchedComposer!.id)
          if (scoped.length > 0) return scoped[0]
          // NEVER accept another composer's work when composer is known!
          return null
        }
        // Without a composer, only accept if unambiguous (single work or uniqueTitle supplemental)
        const uniqueSup = hits.find(h => index.supplementalWorks.some(s => s.id === h.id && s.uniqueTitle))
        if (uniqueSup) return uniqueSup
        const distinctComposers = new Set(hits.map(h => h.composerId).filter(Boolean))
        if (hits.length === 1 || distinctComposers.size === 1) return hits[0]
        return null
      }

      const wholeLeftoverWork = tryWorkLookup(leftoverText)
      if (wholeLeftoverWork) {
        matchedWork = wholeLeftoverWork
      } else {
        // Parse structured genre + ordinal + key (e.g. "第9交响曲", "第三钢琴协奏曲", "b小调奏鸣曲", "Symphony No. 9", or bare "圆舞曲" alongside a composer/performer)
        const allowBare = Boolean(matchedComposer || matchedPerformer)
        const struct = parseStructuredWorkPhrase(leftoverText, allowBare)
        if (struct) {
          structuredWork = struct.parsed
          if (struct.remaining) {
            const remWork = tryWorkLookup(struct.remaining)
            if (remWork) matchedWork = remWork
            else unmatchedTokens.push(...splitSmartTokens(struct.remaining))
          }
        } else {
          // Try n-gram work lookup in leftoverTokens
          for (let i = 0; i < leftoverTokens.length; i++) {
            let found = false
            for (const span of [3, 2, 1]) {
              if (i + span > leftoverTokens.length) continue
              const sub = leftoverTokens.slice(i, i + span).join(' ')
              const w = tryWorkLookup(sub)
              if (w) {
                matchedWork = w
                i += span - 1
                found = true
                break
              }
            }
            if (!found) deferredWorkTokens.push(leftoverTokens[i])
          }
          unmatchedTokens.push(...deferredWorkTokens)
        }
      }
    }
  }

  // Step 4: Resolve canonical work from (composer + catalogue) or (composer + structured genre/ordinal/key)
  if (!matchedWork && matchedComposer && matchedCatPrefix && matchedCatNum) {
    matchedWork = lookupWorkByComposerAndCatalogue(
      matchedComposer.id,
      matchedCatPrefix,
      matchedCatNum,
      matchedCatSub,
      index,
    )
  }
  if (!matchedWork && matchedComposer && structuredWork) {
    matchedWork = lookupWorkByComposerAndStructured(matchedComposer.id, structuredWork, index)
  }

  // Auto-fill composer & catalogue from resolved work
  if (matchedWork) {
    if (!matchedComposer && matchedWork.composerId) {
      const fromMap = index.conceptsById.get(matchedWork.composerId)
      if (fromMap) {
        matchedComposer = fromMap
      } else if (index.dictionary) {
        const dc = index.dictionary.composer(matchedWork.composerId)
        if (dc) {
          matchedComposer = {
            id: dc.id,
            kind: 'composer',
            enName: dc.name,
            zhName: deriveShortZhPerson(dc.name, dc.name, 'composer'),
            enShort: deriveShortEnPerson(dc.name),
            zhShort: deriveShortZhPerson(dc.name, dc.name, 'composer'),
            aliases: [dc.name],
            keys: new Set([normalizeCatalogKey(dc.name)]),
          }
        }
      }
    }
    if (!matchedCatalogue && matchedWork.catalogue) {
      const cm = matchedWork.catalogue.match(CATALOGUE_INLINE_RE)
      matchedCatalogue = cm ? formatPrettyCatalogue(cm[1], cm[2], cm[3]) : matchedWork.catalogue
    }
  }

  // Not a classical query -> return [original] with zero extra API calls!
  if (!matchedComposer && !matchedPerformer && !matchedWork && !matchedCatalogue && !structuredWork) {
    return emptyPlan
  }

  // Step 5: Build concise, clean terms for ZH and EN/International query variants
  const isSinglePersonOnly =
    !matchedWork &&
    !matchedCatalogue &&
    !structuredWork &&
    !extractedMvt &&
    unmatchedTokens.length === 0 &&
    ((matchedComposer && !matchedPerformer) || (!matchedComposer && matchedPerformer))

  const composerEn = matchedComposer
    ? (isSinglePersonOnly ? stripDiacritics(matchedComposer.enName) : (matchedComposer.enShort || deriveShortEnPerson(matchedComposer.enName)))
    : ''
  const composerZh = matchedComposer
    ? (matchedComposer.zhShort || deriveShortZhPerson(matchedComposer.zhName, matchedComposer.enName, 'composer'))
    : ''
  const performerEn = matchedPerformer
    ? (isSinglePersonOnly && !matchedPerformerAmbiguous
        ? stripDiacritics(matchedPerformer.enName)
        : (matchedPerformer.enShort || deriveShortEnPerson(matchedPerformer.enName)))
    : ''
  const performerZh = matchedPerformer
    ? (matchedPerformerRawZh || matchedPerformer.zhShort || deriveShortZhPerson(matchedPerformer.zhName, matchedPerformer.enName, 'performer'))
    : ''

  // Derive concise work titles (primary EN, alt EN/FR/DE, concise ZH)
  const sup = findSupplementalForWork(
    matchedComposer?.id,
    matchedCatalogue || matchedWork?.catalogue,
    matchedWork?.enName,
    index,
  )

  let workEnPrimary = ''
  let workEnAlt = ''
  let workZh = ''

  if (sup) {
    workEnPrimary = stripDiacritics(sup.enName)
    workEnAlt = sup.altEnNames?.[0] ? stripDiacritics(sup.altEnNames[0]) : ''
    workZh = sup.zhName
  } else if (matchedWork) {
    workEnPrimary = conciseEnWorkTitle(matchedWork.enName)
    const zhCandidate = isHanText(matchedWork.zhName)
      ? matchedWork.zhName
      : conciseZhFromEnWorkTitle(matchedWork.enName)
    workZh = zhCandidate
  } else if (structuredWork) {
    const g = structuredWork.genre
    if (structuredWork.ordinal !== null) {
      workEnPrimary = `${g.en} No. ${structuredWork.ordinal}`
      workZh = `第${structuredWork.ordinal}${g.zh}`
    } else if (structuredWork.keyEn && structuredWork.keyZh) {
      workEnPrimary = `${g.en} in ${structuredWork.keyEn}`
      workZh = `${structuredWork.keyZh}${g.zh}`
    } else {
      workEnPrimary = (!matchedCatalogue && BARE_ZH_GENRE_PLURAL_EN[g.zh]) || g.en
      workZh = g.zh
    }
  }

  // If the EN work title is generic (like "Nocturnes" or "Klavierstucke" or "Etudes") and we have a catalogue, attach catalogue so it isn't overly broad!
  const isGenericWorkEn =
    Boolean(workEnPrimary) &&
    /^(?:\d+\s+)?(?:Nocturnes?|Etudes?|Preludes?|Waltzes?|Mazurkas?|Polonaises?|Impromptus?|Klavierstucke|Intermezzos?|Intermezzi|Variations|Sonata|Concerto|Symphony|Suite|Partita)$/i.test(
      workEnPrimary.trim(),
    )
  const isGenericWorkZh =
    Boolean(workZh) &&
    /^(?:夜曲|练习曲|前奏曲|圆舞曲|玛祖卡|波兰舞曲|即兴曲|钢琴小品|间奏曲|变奏曲|奏鸣曲|协奏曲|交响曲|组曲|帕蒂塔)$/.test(
      workZh.trim(),
    )

  const extraTail = unmatchedTokens.filter(t => !/^no\.?\s*\d+$/i.test(t)).join(' ')
  const mvtZh = extractedMvt?.movementZh ?? ''
  const mvtEn = extractedMvt?.movementEn ?? ''
  const joinTerms = (...parts: Array<string | undefined | null>) =>
    parts.filter((p): p is string => Boolean(p && p.trim())).join(' ').replace(/\s+/g, ' ').trim()

  // Avoid expanding non-classical pop artists from the large Wikidata dump (e.g. "周杰伦 晴天")
  // when neither a classical work/catalogue/movement nor a curated classical entity pair is present.
  const hasCuratedPerson = (c: ClassicalSearchConcept | null) =>
    Boolean(c && index.conceptsById.has(c.id))
  const allowPartialPersonTranslation =
    Boolean(matchedWork || matchedCatalogue || structuredWork || extractedMvt) ||
    (Boolean(matchedComposer) && Boolean(matchedPerformer)) ||
    hasCuratedPerson(matchedComposer) ||
    hasCuratedPerson(matchedPerformer)

  // Build canonical complementary query variants:
  // 1. zhTitleQuery: concise Chinese work name WITHOUT forcing Op. (except when work title is generic like "夜曲" -> "肖邦 夜曲 Op. 27")
  const zhTitleQuery = isSinglePersonOnly
    ? (isHanText(original) ? '' : joinTerms(composerZh, performerZh))
    : workZh
      ? joinTerms(performerZh, composerZh, workZh, isGenericWorkZh ? matchedCatalogue : '', mvtZh, extraTail)
      : (allowPartialPersonTranslation && (composerZh || performerZh))
        ? joinTerms(performerZh, composerZh, matchedCatalogue, mvtZh, extraTail)
        : ''

  // 2. zhCatalogueQuery: concise Chinese composer + catalogue (useful when user searched by title like "舒曼 交响练习曲" -> also search "舒曼 Op. 13")
  const zhCatalogueQuery = !isSinglePersonOnly && matchedCatalogue && (composerZh || performerZh)
    ? joinTerms(performerZh, composerZh, matchedCatalogue, mvtZh, extraTail)
    : ''

  // 3. enTitleQuery: concise international work title (e.g. "Schumann Symphonic Etudes" or "Kempff Schumann Symphonic Etudes")
  const enTitleQuery = isSinglePersonOnly
    ? joinTerms(composerEn, performerEn)
    : workEnPrimary
      ? joinTerms(performerEn, composerEn, workEnPrimary, isGenericWorkEn ? matchedCatalogue : '', mvtEn, extraTail)
      : (allowPartialPersonTranslation && (composerEn || performerEn))
        ? joinTerms(performerEn, composerEn, matchedCatalogue, mvtEn, extraTail)
        : ''

  // 4. enAltTitleQuery: alternative French/German/English title (e.g. "Schumann Etudes symphoniques", "Bach Chaconne BWV 1004")
  const enAltTitleQuery = !isSinglePersonOnly && workEnAlt
    ? joinTerms(performerEn, composerEn, workEnAlt, mvtEn, extraTail)
    : ''

  // 5. enCatalogueQuery: concise EN composer + catalogue (e.g. "Schumann Op. 13", "Bach BWV 1004", "Mozart K. 488")
  const enCatalogueQuery = !isSinglePersonOnly && matchedCatalogue && (composerEn || performerEn)
    ? joinTerms(performerEn, composerEn, matchedCatalogue, mvtEn, extraTail)
    : ''

  // Platform-tailored ordering:
  // - Bilibili: original -> concise Chinese title -> concise EN title (or EN catalogue) -> ZH catalogue (max 3 staggered)
  const biliCandidates = isHanText(original)
    ? [original, zhTitleQuery, enTitleQuery, enCatalogueQuery, zhCatalogueQuery]
    : [original, zhTitleQuery, enTitleQuery, enCatalogueQuery, enAltTitleQuery]

  // - YouTube: prioritize international/English variants first; when >= 2 EN variants exist for a Chinese query,
  //   skip sending the raw Chinese query to YouTube so all slots produce high-recall international results!
  const ytEnOnly = dedupeQueries([enTitleQuery, enAltTitleQuery, enCatalogueQuery], 3)
  const ytCandidates = isHanText(original)
    ? (ytEnOnly.length >= 2 ? ytEnOnly : [...ytEnOnly, original])
    : [original, enTitleQuery, enAltTitleQuery, enCatalogueQuery]

  // - NetEase / QQ: bilingual mix (original + concise ZH title + concise EN title / catalogue)
  const neteaseCandidates = isHanText(original)
    ? [original, zhTitleQuery, enTitleQuery, enCatalogueQuery, zhCatalogueQuery]
    : [original, enTitleQuery, zhTitleQuery, enCatalogueQuery, enAltTitleQuery]

  const bilibili = dedupeQueries(biliCandidates, 3)
  const youtube = dedupeQueries(ytCandidates, 3)
  const netease = dedupeQueries(neteaseCandidates, 3)
  const qq = dedupeQueries(neteaseCandidates, 3)

  const allVariants = dedupeQueries(
    [original, zhTitleQuery, enTitleQuery, enAltTitleQuery, enCatalogueQuery, zhCatalogueQuery],
    6,
  )

  // Build entity key sets for lightweight merge relevance validation
  const composerKeys = new Set<string>()
  if (matchedComposer) {
    for (const k of matchedComposer.keys) if (k.length >= 2) composerKeys.add(k)
    if (composerEn) composerKeys.add(normalizeCatalogKey(composerEn))
    if (composerZh) composerKeys.add(normalizeCatalogKey(composerZh))
  }
  const performerKeys = new Set<string>()
  if (matchedPerformer) {
    for (const k of matchedPerformer.keys) if (k.length >= 2) performerKeys.add(k)
    if (performerEn) performerKeys.add(normalizeCatalogKey(performerEn))
    if (performerZh) performerKeys.add(normalizeCatalogKey(performerZh))
  }
  const workKeys = new Set<string>()
  if (matchedWork) {
    for (const k of matchedWork.keys) if (k.length >= 2) workKeys.add(k)
  }
  if (sup) {
    for (const a of sup.aliases) {
      const k = normalizeCatalogKey(a)
      if (k.length >= 2) workKeys.add(k)
    }
  }
  if (workEnPrimary) workKeys.add(normalizeCatalogKey(workEnPrimary))
  if (workEnAlt) workKeys.add(normalizeCatalogKey(workEnAlt))
  if (workZh) workKeys.add(normalizeCatalogKey(workZh))
  if (matchedCatalogue) workKeys.add(normalizeCatalogKey(matchedCatalogue))
  if (extractedMvt?.movementKey) workKeys.add(extractedMvt.movementKey)

  const relevanceKeys = Array.from(new Set([...composerKeys, ...performerKeys, ...workKeys])).filter(k => k.length >= 2)

  return {
    original,
    isClassical: allVariants.length > 1,
    allVariants,
    byPlatform: { bilibili, netease, youtube, qq },
    relevanceKeys,
    composerKeys: Array.from(composerKeys),
    workKeys: Array.from(workKeys),
    performerKeys: Array.from(performerKeys),
  }
}

/**
 * Backward-compatible wrapper returning 1..maxQueries expanded variants.
 */
export function expandExploreClassicalQueries(
  rawQuery: string,
  compiled: CompiledClassicalCatalog | null,
  maxQueries = 3,
  platform?: ExploreSearchPlatform,
): string[] {
  const plan = buildExploreClassicalSearchPlan(rawQuery, compiled)
  if (platform && platform !== 'all' && plan.byPlatform[platform]) {
    return plan.byPlatform[platform].slice(0, maxQueries)
  }
  return plan.allVariants.slice(0, maxQueries)
}
