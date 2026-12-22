// Comprehensive 1:1 parity test suite ported from Android's classical test suite:
// - ClassicalDisplayNormalizerTest.kt
// - ClassicalMetadataLanguageTest.kt
// - ClassicalPlayerTitleTest.kt
// - BiliVideoPartsPresentationTest.kt
// - RecentRecordingTextTest.kt
// - ClassicalListeningRows / HistoryTopics / ClassicalPresentation

import assert from 'node:assert/strict'
import fs from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { normalizeCatalogKey } from '../src/modules/classical/catalogFold.ts'
import { biliPartCatalogue } from '../src/modules/classical/biliCredits.ts'
import {
  BootstrapDictionary,
  RecognitionEngine,
  extractYears,
} from '../src/modules/classical/recognitionEngine.ts'
import {
  ClassicalDisplayNormalizer,
  createDisplayFields,
  displayListTitle,
  displaySecondaryLine,
  isNormalizedDisplay,
} from '../src/modules/classical/displayNormalizer.ts'
import {
  classicalListeningRows,
  classicalPlayerTitle,
  classicalRecentWorks,
  createBiliVideoPartPresentation,
  inferNaturalPartOrder,
  recentRecordingText,
  unescapeRecordingText,
} from '../src/modules/classical/presentation.ts'

const __dirname = path.dirname(fileURLToPath(import.meta.url))
const catalogPath = path.resolve(__dirname, '../public/classical/bootstrap.json')
const rawCatalog = JSON.parse(fs.readFileSync(catalogPath, 'utf8'))
const seed = new BootstrapDictionary(rawCatalog)
const engine = new RecognitionEngine(seed)

function src(title, parent = '', index = 1, extra) {
  return {
    id: `bili:test:${index}`,
    groupId: 'bili:test',
    parentTitle: parent,
    partTitle: title,
    uploader: '',
    description: '',
    artistCredit: '',
    partIndex: index,
    partCatalogue: '',
    ...extra,
  }
}

// --- 1. OpenCC CatalogFold + CatalogKeys.normalize ---
assert.equal(normalizeCatalogKey('貝多芬 · 鋼琴奏鳴曲'), '贝多芬钢琴奏鸣曲')
assert.equal(normalizeCatalogKey('Frédéric Chopin'), 'fredericchopin')
assert.equal(normalizeCatalogKey('約翰·塞巴斯蒂安·巴赫'), '约翰塞巴斯蒂安巴赫')

// --- 2. recommendationPrefixDoesNotReject32CatalogueIdentifiedParts ---
{
  const parent = '【版本挑选】巴赫全集 Vol.3 Part.5——键盘作品：奏鸣曲、协奏曲、变奏曲和其他 (BWV963-994)'
  for (let bwv = 963; bwv <= 994; bwv++) {
    const idx = bwv - 962
    const title = bwv === 966 ? 'BWV966 Sonata (S. Richter)' : `BWV${bwv}`
    const result = engine.recognize(src(title, parent, idx))
    assert.equal(result.kind, 'PERFORMANCE', title)
    assert.equal(result.composer?.id, 'local:bach', title)
    assert.equal(result.source.partTitle, title, title)
  }
  assert.equal(engine.recognize(src('Part1', parent)).kind, 'LECTURE')
  assert.equal(engine.recognize(src('教学 即兴演奏 勃二钢协片段')).kind, 'LECTURE')
  assert.equal(engine.recognize(src('BWV966 Sonata', '巴赫作品赏析')).kind, 'LECTURE')
  assert.notEqual(engine.recognize(src('Bach BWV966', '版本推荐')).kind, 'LECTURE')
  assert.notEqual(engine.recognize(src('演奏实录：巴赫', '唱片推荐')).kind, 'LECTURE')
}

// --- 3. dateAndTempoWordsCannotBecomeWorkAliases ---
{
  const dict = {
    publishedSets: (g, c) => seed.publishedSets(g, c),
    possible: k => k === 'august' || k === 'un' || seed.possible(k),
    alias: k => (k === 'august' || k === 'un' ? [{ id: k, kind: 'work' }] : seed.alias(k)),
    work: id =>
      id === 'august' || id === 'un'
        ? { id, name: id[0].toUpperCase() + id.slice(1), composerId: 'local:ives' }
        : seed.work(id),
    composer: id => (id === 'local:ives' ? { id, name: 'Charles Ives' } : seed.composer(id)),
    performer: id => seed.performer(id),
    recordings: w => seed.recordings(w),
  }
  const customEngine = new RecognitionEngine(dict)
  assert.equal(customEngine.recognize(src('August 2, 1949')).works.length, 0)
  assert.equal(customEngine.recognize(src('1st mvt. - Un poco sostenuto - Allegro')).works.length, 0)
  assert.equal(customEngine.recognize(src('Charles Ives: August')).works[0]?.id, 'august')
}

// --- 4. adjacentMovementsInheritOnlyAContiguousCatalogue ---
{
  const pages = {
    4: 'Beethoven Piano Sonata No. 32, Op. 111 – 1st mvt.',
    5: '2nd mvt. Arietta',
    6: 'III. Allegro',
  }
  assert.equal(biliPartCatalogue(pages[5], 5, () => pages), 'Op. 111')
  assert.equal(biliPartCatalogue(pages[6], 6, () => pages), 'Op. 111')
  assert.equal(biliPartCatalogue(pages[6], 6, () => ({ 4: pages[4], 6: pages[6] })), '')
  assert.equal(biliPartCatalogue('I. New work', 6, () => pages), '')
  assert.equal(biliPartCatalogue(pages[6], 6, () => ({ ...pages, 5: 'II. Op. 109' })), '')
  assert.equal(biliPartCatalogue(pages[6], 6, () => ({ ...pages, 5: '第一乐章 Allegro' })), '')
  assert.equal(biliPartCatalogue('第二乐章', 2, () => ({ 1: 'BWV 966 Sonata' })), 'BWV 966')
  assert.equal(biliPartCatalogue('II.', 2, () => ({ 1: 'Bach BWV963-994' })), '')
  assert.equal(biliPartCatalogue('II.', 2, () => ({ 1: 'Brahms Op. 116/117/118' })), '')
  assert.equal(biliPartCatalogue('II.', 2, () => ({ 1: 'Beethoven Op. 111 – II. Arietta' })), '')
  assert.equal(biliPartCatalogue('II. Prestissimo', 7, () => ({ ...pages, 6: 'I. Beethoven Op. 109' })), 'Op. 109')
  assert.equal(biliPartCatalogue('II.', 2, () => ({ 1: 'I. Brahms Op. 116 No. 1' })), 'Op. 116 No. 1')
}

// --- 5. fischerRetainsDistinctDatesAndUncertaintyAndTrustsMatchingVerifiedCredit ---
{
  const may = 'Piano Sonata No. 32 in C minor, Op. 111 1954.5.18-20'
  const july = 'Piano Sonata No. 32 In C Minor, Op. 111 1954.7.28'
  const paper = '纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?)'
  const a = ClassicalDisplayNormalizer.normalize(may)
  const b = ClassicalDisplayNormalizer.normalize(july)
  assert.equal(a.catalogue, 'Op. 111')
  assert.equal(a.recordingDate, '1954.5.18-20')
  assert.equal(b.recordingDate, '1954.7.28')
  assert.notDeepEqual(a, b)
  assert.equal(ClassicalDisplayNormalizer.normalize(paper).recordingDate, '1923(1909?)')
  assert.equal(ClassicalDisplayNormalizer.normalize('Historical Recording 1931-1939').recordingDate, '1931-1939')
  assert.equal(a.performer, null)
  assert.equal(a.rawTitle, may)
  const foreign = {
    kind: 'PERFORMANCE',
    source: src(july),
    composer: null,
    works: [],
    performers: [{ id: 'p', name: 'Edwin Fischer', roles: new Set() }],
    performanceCluster: null,
    unknownOrchestra: false,
    candidates: [],
    arrangers: [],
    years: [],
    catalogueIssues: new Set(),
    programComposers: [],
  }
  assert.equal(ClassicalDisplayNormalizer.normalize(may, foreign).performer, null)
  assert.equal(
    ClassicalDisplayNormalizer.normalize(may, { ...foreign, source: src(may, 'Edwin Fischer 1948') }).performer,
    'Edwin Fischer',
  )
}

// --- 6. realTitlesProjectEveryDisplayFieldWithoutReplacingRawText ---
{
  const cases = [
    {
      raw: 'Ferdinand Grossmann指挥莫扎特《安魂曲》 (1957)',
      headline: '安魂曲',
      composer: '莫扎特',
      performer: 'Ferdinand Grossmann 指挥',
      date: '1957',
    },
    {
      raw: '【汉斯·施密特-伊塞尔施泰特/NDR】巴赫：B小调弥撒 | 1950 tahra',
      headline: 'B小调弥撒',
      composer: '巴赫',
      performer: '汉斯·施密特-伊塞尔施泰特/NDR',
      date: '1950',
      note: 'tahra',
    },
    {
      raw: 'Busch Quartet, Serkin--Brahms Chamber Works(op.25,26,34,115,40,51-1,67,78,100)',
      headline: 'Chamber Works',
      composer: 'Brahms',
      catalogue: 'Op. 25, 26, 34, 115, 40, 51-1, 67, 78, 100',
      performer: 'Busch Quartet, Serkin',
    },
    {
      raw: '【企鹅三星带花#041】贝多芬: 弦乐四重奏 等 布施四重奏 Busch Quartet 演奏 舒伯特...',
      headline: '弦乐四重奏 等',
      composer: '贝多芬',
      performer: '布施四重奏 / Busch Quartet',
      note: '企鹅三星带花 #041',
    },
    {
      raw: '【勃一/神演】从黑暗与阵痛中爆发——Furtwängler, NWDR Sinfonie Orchester...',
      headline: '从黑暗与阵痛中爆发',
      performer: 'Furtwängler, NWDR Sinfonie Orchester',
      note: '【勃一】',
    },
    {
      raw: 'Piano Sonata No. 32 in C minor, Op. 111 1954.5.18-20',
      headline: 'Piano Sonata No. 32 in C minor',
      catalogue: 'Op. 111',
      date: '1954.5.18-20',
    },
    {
      raw: '纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?)',
      headline: 'Sonate Nr. 31 As-Dur',
      catalogue: 'Op. 110',
      date: '1923(1909?)',
      note: '纸带',
    },
    {
      raw: '4th mvt. - Adagio - Allegro non troppo, ma con brio.wav',
      headline: '4th mvt. - Adagio - Allegro non troppo, ma con brio',
    },
    {
      raw: '星河鹭起，画图难足 Carl Friedberg 演奏选集',
      headline: '星河鹭起，画图难足 Carl Friedberg 演奏选集',
      performer: 'Carl Friedberg',
    },
    {
      raw: '【版本挑选】[中字] 巴赫：【高音质】奏鸣曲 BWV966 【CD 自抓】',
      headline: '奏鸣曲',
      composer: '巴赫',
      catalogue: 'BWV 966',
      note: 'CD 自抓',
    },
    {
      raw: '【1920s-40s历史录音】Brahms: Piano Sonata Op. 5 1931–1939',
      headline: 'Piano Sonata',
      composer: 'Brahms',
      catalogue: 'Op. 5',
      date: '1931–1939',
      note: '1920s-40s 历史录音',
    },
  ]
  for (const c of cases) {
    const actual = ClassicalDisplayNormalizer.normalize(c.raw)
    assert.equal(actual.rawTitle, c.raw, c.raw)
    assert.equal(actual.headline, c.headline, c.raw)
    assert.equal(actual.composer, c.composer ?? null, c.raw)
    assert.equal(actual.catalogue, c.catalogue ?? null, c.raw)
    assert.equal(actual.performer, c.performer ?? null, c.raw)
    assert.equal(actual.recordingDate, c.date ?? null, c.raw)
    assert.equal(actual.note, c.note ?? null, c.raw)
    assert.equal(isNormalizedDisplay(actual), true, c.raw)
  }
}

// --- 7. BWV 982 with No. 11 keeps No. 11 in headline and BWV 982 as catalogue ---
{
  const raw = 'BWV982 Concerto No. 11 (Katsaris)'
  const rec = engine.recognize(src(raw))
  const display = ClassicalDisplayNormalizer.normalize(raw, rec)
  assert.equal(display.catalogue, 'BWV 982')
  assert.ok(display.headline.includes('11'), `expected No. 11 in headline: ${display.headline}`)
  assert.ok(display.performer?.includes('Katsaris'))
}

// --- 8. review04DisambiguatesCreationLifetimesAndReissuesFromRecordingDates ---
{
  const negatives = [
    '贝多芬 - 第一钢琴奏鸣曲 Op. 2 No. 1（1795）',
    '贝多芬 - 第三十二钢琴奏鸣曲 Op. 111（1821-1822）',
    '肖邦 · 升F大调船歌 （1845-46） · Alfred Hoehn · Op. 60 · 1845',
    '珍稀录音 Frieder Weissmann（1893-1984）晚年指挥贝多芬第九交响曲 · 1893-1984',
    '斯克里亚宾 - 第九钢琴奏鸣曲（黑弥撒） Op. 68（1912-1913）',
    '斯克里亚宾 - 2首乐曲 Op. 57（1908）',
    'Bach: Capriccio BWV 992 (1704)',
    'Mozart: Piano Sonata K. 332 (1783)',
    'Schubert: Symphony No. 8 D. 759 (1822)',
    '瓦尔特：录音集（2019 Remastered）',
    'Piano Sonata Op. 110 remastered 2024',
    'Bach: BWV 1055 (2000-1954)',
  ]
  for (const raw of negatives) {
    assert.equal(ClassicalDisplayNormalizer.normalize(raw).recordingDate, null, raw)
  }
  const positives = [
    ['Piano Concerto No. 3 in C Minor, Op. 37 1954.5', '1954.5'],
    ['Piano Sonata No. 23 In F Minor, Op. 57 1935.2.11/6.3', '1935.2.11/6.3'],
    ['Kathleen Ferrier - Brahms & Mahler - Tuxen & Barbirolli - 1949, 1952', '1949, 1952'],
    ['纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?)', '1923(1909?)'],
    ['Keyboard Concerto BWV1055 1948.10.25', '1948.10.25'],
    ['Bach: BWV 1055 (1948.10.25)', '1948.10.25'],
    ['Bach: BWV 1055 recorded (1948)', '1948'],
    ['Bach: Keyboard Concerto BWV 1055 (1948)', '1948'],
    ['珍贵錄音 Alfred Cortot plays Chopin- 24 Préludes, Op.28 (1955)', '1955'],
    ['Historical Recording 1931-1939', '1931-1939'],
    ['Ferdinand Grossmann指挥莫扎特《安魂曲》 (1957)', '1957'],
  ]
  for (const [raw, date] of positives) {
    assert.equal(ClassicalDisplayNormalizer.normalize(raw).recordingDate, date, raw)
  }
  assert.deepEqual(extractYears('Op. 68（1912-1913）', 1915), [
    { year: 1912, kind: 'COMPOSITION' },
    { year: 1913, kind: 'COMPOSITION' },
  ])
}

// --- 9. review04ResolvesGermanSubOpusAndKeepsIndividualLieder ---
{
  const parent = '埃德温·费雪演奏贝多芬 Edwin Fischer plays Beethoven'
  const oldTitle = '纸带 Sonate Nr. 7 D-Dur op. 10, 3 1923(1909?)'
  for (const scope of [parent, '']) {
    const result = engine.recognize(src(oldTitle, scope))
    const display = ClassicalDisplayNormalizer.normalize(oldTitle, result)
    assert.equal(result.works[0]?.id, 'local:beethoven-op10sub3')
    assert.ok(display.headline.toLowerCase().includes('sonata no. 7'))
    assert.equal(display.catalogue, 'Op. 10 No. 3')
    assert.equal(display.recordingDate, '1923(1909?)')
  }
  for (const [title, name, catalogue] of [
    ['Neue Liebe, neues Leben Op. 75-2 1954.2.11', 'Neue Liebe, neues Leben', 'Op. 75 No. 2'],
    ['Mit einem gemalten Band, op. 83-3 1954.2.11', 'Mit einem gemalten Band', 'Op. 83 No. 3'],
  ]) {
    const result = engine.recognize(src(title, parent))
    assert.equal(result.works[0]?.name, name)
    const display = ClassicalDisplayNormalizer.normalize(title, result)
    assert.equal(display.headline, name)
    assert.equal(display.catalogue, catalogue)
    assert.equal(display.recordingDate, '1954.2.11')
  }
}

// --- 10. doesNotMiscreditWalterLudwigOrGenericPhilharmonic ---
{
  const mass = src('【汉斯·施密特-伊塞尔施泰特/NDR】巴赫：B小调弥撒 | 1950 tahra', '', 1, {
    description: '指挥：Hans Schmidt-Isserstedt\n乐团：北德广播爱乐乐团\nTenor: Walter Ludwig\nBass: Josef Greindl',
  })
  const result = engine.recognize(mass)
  const names = result.performers.map(p => p.name)
  assert.ok(!names.some(n => n.includes('Bruno Walter')), `Unexpected Bruno Walter in ${names}`)
  assert.ok(!names.some(n => n.includes('Philharmonia')), `Unexpected Philharmonia in ${names}`)
}

// --- 11. preservesIndividualPiecesInBrahmsOp116To119Sets ---
{
  const parent = '【威廉·肯普夫】勃拉姆斯：晚期钢琴小品集 - Brahms: Late Piano Pieces, Op.116-119 - Wilhelm Kempff'
  const cases = [
    ['Four Piano Pieces, Op. 119 No. 1, Intermezzo in B Minor', '', 'Intermezzo in B Minor', 'Op. 119 No. 1'],
    ['No. 2, Intermezzo in E Minor', 'Op. 119', 'Intermezzo in E Minor', 'Op. 119 No. 2'],
    ['No. 4, Rhapsody in E-Flat Major', 'Op. 119', 'Rhapsody in E-Flat Major', 'Op. 119 No. 4'],
    ['Fantasias (Seven Piano Pieces), Op. 116 No. 1, Capriccio in D Minor', '', 'Capriccio in D Minor', 'Op. 116 No. 1'],
    ['No. 2, Intermezzo in A Minor', 'Op. 116', 'Intermezzo in A Minor', 'Op. 116 No. 2'],
  ]
  for (const [partTitle, partCat, expHeadline, expCat] of cases) {
    const rec = engine.recognize(src(partTitle, parent, 1, { partCatalogue: partCat }))
    const display = ClassicalDisplayNormalizer.normalize(partTitle, rec)
    assert.equal(display.headline, expHeadline, partTitle)
    assert.equal(display.catalogue, expCat, partTitle)
    assert.equal(display.composer, 'Johannes Brahms', partTitle)
  }
}

// --- 12. preservesSongCycleTrackTitlesAfterCatalogueNumber ---
{
  const parent = 'Schubert: Schwanengesang, D. 957 - Dietrich Fischer-Dieskau, Gerald Moore'
  const rec1 = engine.recognize(src('Schwanengesang, D. 957 - 1. Liebesbotschaft', parent, 1))
  const d1 = ClassicalDisplayNormalizer.normalize('Schwanengesang, D. 957 - 1. Liebesbotschaft', rec1)
  assert.equal(d1.headline, '1. Liebesbotschaft')
  assert.equal(d1.catalogue, 'D. 957')

  const rec2 = engine.recognize(src('Dietrich Fischer-Dieskau - 2. Kriegers Ahnung', parent, 2))
  const d2 = ClassicalDisplayNormalizer.normalize('Dietrich Fischer-Dieskau - 2. Kriegers Ahnung', rec2)
  assert.equal(d2.headline, '2. Kriegers Ahnung')
  assert.equal(d2.catalogue, 'D. 957')
}

// --- 13. ClassicalMetadataLanguageTest ---
{
  const sourceText = 'Wilhelm Furtwängler | Beethoven: Symphony no. 9 in D minor, Op. 125 “Choral”'
  const fields = ClassicalDisplayNormalizer.normalize(sourceText)
  assert.equal(fields.catalogue, 'Op. 125')
  const zh = ClassicalDisplayNormalizer.localized(fields, 'zh')
  assert.equal(zh.composer, '路德维希·范·贝多芬')
  assert.equal(zh.headline, 'D 小调第九交响曲「合唱」')
  assert.equal(zh.performer, '威廉·富特文格勒')
  assert.equal(zh.rawTitle, sourceText)
  assert.equal(zh.catalogue, 'Op. 125')
  assert.equal(displaySecondaryLine(zh, 'Franz-van-Chopin', false).split(' · ').pop(), 'Franz-van-Chopin')

  const cnFields = createDisplayFields({
    composer: '巴赫',
    headline: '第四键盘协奏曲',
    performer: '阿马德乌斯四重奏',
    catalogue: 'BWV 1055',
    rawTitle: '投稿原题',
    recordingDate: '1948.10.25',
    note: '现场',
    level: 'CREDITED',
  })
  const en = ClassicalDisplayNormalizer.localized(cnFields, 'en')
  assert.equal(en.composer, 'Johann Sebastian Bach')
  assert.equal(en.headline, 'Keyboard Concerto No. 4')
  assert.equal(en.performer, 'Amadeus Quartet')
  assert.equal(en.recordingDate, '1948.10.25')
}

// --- 14. ClassicalPlayerTitleTest ---
{
  const title = classicalPlayerTitle(
    createDisplayFields({
      headline: 'Piano Sonata No. 32 in C minor',
      rawTitle: 'original title',
      composer: 'Ludwig van Beethoven',
      performer: 'Edwin Fischer',
    }),
  )
  assert.equal(title.composer, 'LUDWIG VAN BEETHOVEN')
  assert.equal(title.headline, 'Piano Sonata No. 32 in C minor')
  assert.equal(title.performer, 'Edwin Fischer')
  assert.equal(title.details, null)

  const noDup = classicalPlayerTitle(
    createDisplayFields({
      headline: 'Symphony No. 9 in D minor “Choral”, Op.125',
      rawTitle: 'B站投稿原题',
      catalogue: 'op. 125',
    }),
  )
  assert.equal(noDup.headline, 'Symphony No. 9 in D minor “Choral”, Op.125')
}

// --- 15. BiliVideoPartsPresentationTest ---
{
  const raw = '纸带 Sonate Nr. 31 As-Dur op. 110 1923(1909?)'
  const part = createBiliVideoPartPresentation(
    16,
    raw,
    createDisplayFields({
      headline: 'Piano Sonata No. 31 in A-flat major',
      catalogue: 'Op. 110',
      performer: 'Edwin Fischer',
      note: '纸带',
      recordingDate: '1923(1909?)',
      rawTitle: raw,
    }),
  )
  assert.equal(part.title, 'Piano Sonata No. 31 in A-flat major, Op. 110')
  assert.equal(part.hasDistinctRawTitle, true)
  assert.equal(part.details, '1923(1909?) · 纸带')
  assert.equal(part.matches('  Piano sonata  '), true)
  assert.equal(part.matches('PIANO Fischer'), true)
  assert.equal(part.matches('Sonate Nr. 31'), true)
  assert.equal(part.matches('纸带'), true)
  assert.equal(part.matches('Tureck'), false)

  const p3 = createBiliVideoPartPresentation(
    3,
    'BWV965 Sonata (Sokolov)',
    createDisplayFields({
      headline: 'Sonata',
      catalogue: 'BWV 965',
      performer: 'Sokolov',
      rawTitle: 'BWV965 Sonata (Sokolov)',
    }),
  )
  assert.equal(p3.matches('P 3'), true)
  assert.equal(p3.matches('p3'), true)
  assert.equal(p3.matches('Ｐ３'), true)
  assert.equal(p3.matches('3'), true)
  assert.equal(p3.matches('BWV965'), true)
  assert.equal(p3.matches('BWV 965'), true)
  assert.equal(p3.matches('P30'), false)
}

// --- 16. RecentRecordingTextTest & classicalRecentWorks dedup + currentTrack exclusion ---
{
  const track = {
    id: 'bilibili:BV1test12345',
    title: 'Concerto No.6',
    artist: 'Uploader',
    album: 'Bilibili|1001|BV1test12345|Keyboard concertos',
    durationMs: 408000,
    coverUrl: '',
    audioUrl: '',
    source: 'bilibili',
  }
  const trackPart2 = {
    ...track,
    title: 'Concerto No.7',
    album: 'Bilibili|1002|BV1test12345|Keyboard concertos',
  }
  const otherTrack = {
    id: 'bilibili:BV1other9999',
    title: '视频',
    artist: 'Uploader2',
    album: 'Bilibili|2001|BV1other9999|Keyboard concertos',
    durationMs: 300000,
    coverUrl: '',
    audioUrl: '',
    source: 'bilibili',
  }
  // Excludes currently playing BVID even if played part differs!
  const recent = classicalRecentWorks([track, trackPart2, otherTrack], trackPart2)
  assert.equal(recent.length, 1)
  assert.equal(recent[0].track.id, 'bilibili:BV1other9999')

  const text = recentRecordingText(
    {
      key: 'work',
      title: 'Keyboard concertos',
      lastPartTitle: 'Concerto No.6',
      source: 'BILIBILI',
      track,
      groupTracks: [track],
    },
    createDisplayFields({
      headline: 'Concerto No.6',
      catalogue: 'BWV 977',
      composer: 'Johann Sebastian Bach',
      performer: 'Katsaris',
      rawTitle: 'Concerto No.6',
    }),
    'en',
  )
  assert.deepEqual(text, {
    title: 'Concerto No.6, BWV 977',
    subtitle: 'Johann Sebastian Bach · Katsaris',
  })

  const placeholderText = recentRecordingText(
    {
      key: 'work',
      title: 'Keyboard concertos',
      lastPartTitle: '视频',
      source: 'BILIBILI',
      track: otherTrack,
      groupTracks: [otherTrack],
    },
    createDisplayFields({ headline: '视频', rawTitle: '视频' }),
    'en',
  )
  assert.deepEqual(placeholderText, { title: 'Keyboard concertos', subtitle: '' })
  assert.equal(unescapeRecordingText('A &amp; B &quot;Live&quot; <1954>'), 'A & B "Live" <1954>')
}

// --- 17. Natural part ordering (Act/Scene + Chinese numerals) ---
assert.equal(inferNaturalPartOrder('Act 2, Scene 3 - Finale'), 203)
assert.equal(inferNaturalPartOrder('第三乐章 Allegro'), 3)
assert.equal(inferNaturalPartOrder('Sonata (2) Adagio'), 2)

// --- 18. Multi-composer recital not double-counted in classicalListeningRows ---
{
  const rec = engine.recognize(src('Sibelius Symphony No. 5 & Grieg Piano Concerto', '', 1))
  const evidence = new Map([['k1', rec]])
  const compRows = classicalListeningRows([{ key: 'k1', title: 'Concert', ms: 3600000, plays: 1 }], evidence, 'COMPOSER')
  assert.equal(compRows.length, 1)
  assert.ok(compRows[0].key.startsWith('program:'), `expected program row, got ${compRows[0].key}`)
  assert.equal(compRows[0].ms, 3600000)

  const workRows = classicalListeningRows([{ key: 'k1', title: 'Concert', ms: 3600000, plays: 1 }], evidence, 'WORK')
  assert.equal(workRows.length, 1)
  assert.equal(workRows[0].unlabelled, 'MULTIPLE_WORKS')
}

// --- 19. displayListTitle & displaySecondaryLine dedup ---
{
  const f = createDisplayFields({
    headline: 'Bach Sonate BWV 966',
    rawTitle: 'original',
    composer: 'Bach',
    performer: 'Sviatoslav Richter',
    catalogue: 'BWV966',
    recordingDate: '1954.5.18–20',
    note: '纸带 · 纸带',
  })
  assert.equal(displayListTitle(f), 'Bach Sonate BWV 966')
  assert.equal(displaySecondaryLine(f, 'Sviatoslav Richter'), 'Sviatoslav Richter · 1954.5.18–20 · 纸带')
  assert.equal(displaySecondaryLine(f, 'zedmid', false), 'Sviatoslav Richter · 1954.5.18–20 · 纸带 · zedmid')
}

console.log('test-classical-parity: ALL 19 TEST GROUPS PASSED')
