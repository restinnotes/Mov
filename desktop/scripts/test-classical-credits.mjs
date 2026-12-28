import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { gunzipSync } from 'node:zlib'
import { buildSmartPlaylistTopics, compileFullClassicalCatalog } from '../src/modules/classical/smartPlaylists.ts'

// Bootstrap alone does not contain the competing Beethoven Quartet aliases.
const asset = name => readFileSync(new URL('../public/classical/' + name, import.meta.url))
const catalog = compileFullClassicalCatalog(JSON.parse(gunzipSync(asset('catalog-full.json.gz'))), JSON.parse(asset('bootstrap.json')))
function read(partTitle, parentTitle = '', artistCredit = '') {
  return catalog.engine.recognize({
    id: 'test:1', groupId: 'test', partTitle, parentTitle, artistCredit,
    uploader: '', description: '', partIndex: 1, partCatalogue: '',
  })
}
const cast = r => r.performers.map(p => p.name)
const collection = '【维格四重奏 | Valois 1973-74】贝多芬弦乐四重奏全集 - Beethoven String Quartets - Quatuor Végh'
const part = 'No.14 in C-sharp Minor, Op.131'
for (const r of [
  read(part, collection),
  read(part, '【维格四重奏】貝多芬弦樂四重奏全集'),
  read('Végh Quartet – Beethoven String Quartet No. 14, Op. 131'),
  read('维格四重奏演奏贝多芬四重奏'),
  read('Végh Quartet – Beethoven Quartet'),
]) {
  assert.equal(r.composer?.name, 'Ludwig van Beethoven', r.source.partTitle)
  assert.deepEqual(cast(r), ['Végh Quartet'])
}
const topics = buildSmartPlaylistTopics([{
  canonicalKey: 'bilibili:BV1fcehzQEDx:31883330133', listenMs: 50000, playCount: 1,
  track: { id: 'bilibili:BV1fcehzQEDx', title: part, source: 'bilibili', album: 'Bilibili|31883330133|BV1fcehzQEDx|' + collection },
}], catalog)
assert.deepEqual(topics.filter(t => t.dimension === 'performer').map(t => t.name), ['Végh Quartet'])
assert.deepEqual(cast(read('Beethoven Quartet plays Shostakovich String Quartet No. 8')), ['Beethoven Quartet'])
assert.deepEqual(cast(read('Borodin Quartet plays Beethoven String Quartet No. 14')), ['Borodin Quartet'])
assert.deepEqual(cast(read('Beethoven String Quartet No. 14', '', 'Beethoven Quartet')), ['Beethoven Quartet'])
assert.deepEqual(cast(read('Helmuth Rilling的老师 Hans Grischkat 指挥巴赫 b小调弥撒')), ['Hans Grischkat'])
assert.deepEqual(cast(read('瓦尔特・吉泽金 Walter Gieseking 演奏 斯克里亚宾《24 首前奏曲》')), ['Walter Gieseking'])
assert.deepEqual(cast(read('Wagner_ Siegfried [in English] Reginald Goodall (1973)')), ['Reginald Goodall'])
assert.deepEqual(cast(read('Chopin,Liszt,Tchaikovsky 现场音乐会 【Shura Cherkassky】')), ['Shura Cherkassky'])
assert.equal(read('No. 2, Intermezzo in A Minor', 'Kempff-Brahms: Fantasias (Seven Piano Pieces), Op. 116').composer?.name, 'Johannes Brahms')
assert.equal(read('Brahms Chamber Works (op.25,26,34,40,51)').composer?.name, 'Johannes Brahms')
assert.equal(read('Haydn Sonata No.50 [Scriabin Museum Live]').composer?.name, 'Joseph Haydn')
assert.equal(read('Carl Friedberg plays Liszt Les jeux d’eau').composer?.name, 'Franz Liszt')
assert.equal(read('Konstantin Iliev 康斯坦丁•伊利耶夫 勃拉姆斯第四交响曲').composer?.name, 'Johannes Brahms')
assert.equal(read('Willem Mengelberg- BWV244').composer?.name, 'Johann Sebastian Bach')
assert.deepEqual(cast(read('Willem Mengelberg- BWV244')), ['Willem Mengelberg'])
const liszt = read('李斯特｜旅行岁月 · 瑞士 S. 160｜1923', '【曲谱同步】科尔托全集 德奥作曲家')
assert.equal(liszt.composer?.name, 'Franz Liszt')
assert.deepEqual(cast(liszt), ['Alfred Cortot'])

assert.deepEqual(cast(read('Végh Quartet & Beethoven Quartet')), ['Végh Quartet', 'Beethoven Quartet'])
assert.equal(read('Burial', '巴赫：约翰受难曲 Johannes-Passion, BWV 245').composer?.id, 'local:bach')
assert.equal(read('Brahms', 'Carl Friedberg 演奏选集').composer?.name, 'Johannes Brahms')
assert.deepEqual(cast(read('克伦佩勒指挥爱乐乐团 贝多芬第九交响曲')), ['Otto Klemperer', 'Philharmonia Orchestra'])
assert.deepEqual(cast(read('贝多芬第九交响曲 未注明城市爱乐乐团')), [])
for (const title of ['The Well-Tempered Clavier Book2 Complete Part1', 'Fantasia & Fugue in G minor, BWV 542']) {
  const r = read(title)
  assert.equal(r.composer?.id, 'local:bach')
  assert.deepEqual(r.works, [])
}

// Keep a mixed set's track labels independent, without weakening lecture-only parents.
const mixed = '【历史录音】富特文格勒录音集 | 卷三：从威尔第到H.舒伯特 国歌 访谈与讲话'
for (const track of ['Verdi: Otello - 7.VIII.1951 / VPO', 'National anthem of Sweden - 25.IX.1950 / VPO']) {
  const r = read(track, mixed)
  assert.equal(r.kind, 'PERFORMANCE')
  assert.ok(cast(r).includes('Wilhelm Furtwängler'))
}
for (const track of ['Interview with Fred Goldbeck - 1953', 'On Weber’s opera - 1954', 'Philosophy of music']) {
  assert.equal(read(track, mixed).kind, 'LECTURE')
}
assert.equal(read('全曲演示', '勃拉姆斯第一交响曲（附讲解）').kind, 'PERFORMANCE')
assert.equal(read('第一乐章讲解', '勃拉姆斯第一交响曲（附讲解）').kind, 'LECTURE')
assert.equal(read('BWV966 Sonata', '巴赫作品赏析').kind, 'LECTURE')
assert.equal(read('【版本挑选】巴赫全集 Vol.5——室内乐作品(BWV1014-1040)').kind, 'PERFORMANCE')
assert.equal(read('【版本挑选】巴赫室内乐唱片推荐').kind, 'LECTURE')
assert.equal(read('【熟肉】勃拉姆斯第四交响曲第三乐章 | Richard Atkinson').kind, 'LECTURE')
assert.equal(read('里赫特演奏全部录像', '【纪录片】里赫特钢琴录音').kind, 'PERFORMANCE')
assert.equal(read('巴赫钢琴曲', '动画短片').kind, 'NON_CLASSICAL')

// Full catalog contains both legitimate classical credits and colliding non-classical aliases.
for (const [title, artist] of [
  ['【施纳贝尔得意弟子】Kraus 演奏舒伯特幻想曲, Lili Kraus', 'Lili Kraus'],
  ['【滕斯泰特】马勒第六交响曲', 'Klaus Tennstedt'],
  ['格里戈利·柯岗演奏贝多芬、巴赫与拉赫马尼诺夫', 'Grigory Kogan'],
  ['Andre Tchaikovsky - 肖邦前奏曲', 'André Tchaikowsky'],
  ['约瑟夫·霍夫曼 遗产保全录 The Collection of Josef Hofmann', 'Józef Kazimierz Hofmann'],
  ['雅沙·斯皮瓦科夫斯基 Jascha Spivakovsky 遗产保全录', 'Yasha Spivakovsky'],
  ['萨缪尔·费因伯格 Sameul Feinberg 遗产保全录', 'Samuil Feinberg'],
  ['【Ernst von Dohnanyi】贝多芬奏鸣曲 Op.109', 'Ernő Dohnányi'],
  ['奥拉夫森演奏莫扎特钢琴奏鸣曲', 'Víkingur Ólafsson'],
  ['雅科夫·菲利尔演奏门德尔松钢琴无词歌', 'Yakov Flier'],
  ['君特·旺德指挥贝多芬第五交响曲', 'Günter Wand'],
  ['Rachmaninoff plays Chopin Piano Sonata', 'Sergei Rachmaninoff'],
  ['【Leopold Godowsky】舒伯特/戈多夫斯基 - 早安 D.795/8', 'Leopold Godowsky'],
]) assert.deepEqual(cast(read(title)), [artist], title)
for (const [name, parent, expected] of [
  ['Bach Mass in B minor, BWV 232 - Part 2', '', 'Johann Sebastian Bach'],
  ['Bach Cello Suites Part II', '', 'Johann Sebastian Bach'],
  ['贝多芬 - 迪亚贝利主题变奏曲 Op.120', '', 'Ludwig van Beethoven'],
  ['Mozart Adagio K.540', '', 'Wolfgang Amadeus Mozart'],
  ['Liszt Hungarian Rhapsody No. 10', '【Egon Petri】钢琴英雄', 'Franz Liszt'],
  ['Rachmaninoff Prelude in C-sharp Minor', '戈多夫斯基钢琴录音集', 'Sergei Rachmaninoff'],
  ['September 24, 1972 in Moscow - Franz Liszt Academy of Music', '【里赫特合集】肖邦波兰舞曲 Op.61', 'Frédéric Chopin'],
  ['布鲁克纳改编贝多芬悲怆奏鸣曲 (orchestrated by Anton Bruckner)', '', 'Ludwig van Beethoven'],
]) {
  const result = read(name, parent)
  assert.equal(result.composer?.name, expected, name)
  assert.ok(!cast(result).includes(expected))
}
assert.deepEqual(cast(read('Clara Haskil Edition CD1', '哈斯姬尔：Decca录音集')), ['Clara Haskil'])
assert.equal(read('Arvo Pärt: Spiegel im Spiegel').composer?.name, 'Arvo Pärt')
assert.deepEqual(cast(read('The Complete Liszt Recordings CD1', 'Sergio Fiorentino 遗产保全录')), ['Sergio Fiorentino'])
assert.deepEqual(cast(read('Liszt Hungarian Rhapsody No.2', '【Ferruccio Busoni】巴赫，李斯特，肖邦重要作品选集')), ['Ferruccio Busoni'])
assert.equal(read('马勒在维也纳歌剧院乐团的十年的录音').composer, null)
assert.equal(read('Moscow Recital - Sviatoslav Richter').composer, null)
assert.equal(read('Carl Orff - Carmina Burana - Jean-Pierre Ponnelle').performers.length, 0)

const operaArchive = '【历史录音】马勒在维也纳歌剧院乐团的十年的录音'
assert.equal(read('Das süsse Lied verhallt (from Lohengrin)', operaArchive).composer?.name, 'Richard Wagner')
assert.equal(read('O Patria Mia (from Aida)', operaArchive).composer?.name, 'Giuseppe Verdi')
assert.equal(read('Voyons, Manon (From Manon)', operaArchive).composer?.name, 'Jules Massenet')
assert.equal(read('Je suis Titania (from Mignon)', operaArchive).composer, null)
assert.deepEqual(cast(read('Bach Mass in B minor, BWV232', '', 'Johanna Martzy')), ['Johanna Martzy'])

assert.deepEqual(cast(read('CD15 Rachmaninoff Concerto No.2', '鲁宾斯坦 RCA专辑全集')), ['Arthur Rubinstein'])
assert.deepEqual(cast(read('鲁宾斯坦 演奏肖邦')), [])
assert.deepEqual(cast(read('莫伊塞维奇 1930', '勃拉姆斯 亨德尔主题变奏曲 Op.24')), ['Benno Moiseiwitsch'])
assert.deepEqual(cast(read('科瓦塞维奇 1968', '勃拉姆斯 亨德尔主题变奏曲 Op.24')), ['Stephen Kovacevich'])
