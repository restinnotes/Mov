import assert from 'node:assert/strict'
import fs from 'node:fs'
import zlib from 'node:zlib'
import { compileFullClassicalCatalog } from '../src/modules/classical/smartPlaylists.ts'
import { buildExploreClassicalSearchPlan } from '../src/modules/classical/classicalSearch.ts'

const boot = JSON.parse(fs.readFileSync(new URL('../public/classical/bootstrap.json', import.meta.url), 'utf8'))
const full = JSON.parse(
  zlib.gunzipSync(fs.readFileSync(new URL('../public/classical/catalog-full.json.gz', import.meta.url))).toString('utf8'),
)
const compiled = compileFullClassicalCatalog(full, boot)

function check(q, fn) {
  const plan = buildExploreClassicalSearchPlan(q, compiled)
  fn(plan)
}

// 1. Equivalence group: Schumann Op. 13 under ANY input form
for (const q of ['舒曼op13', '舒曼 op13', '舒曼 交响练习曲', '交响练习曲', 'Schumann Symphonic Etudes', 'Études symphoniques']) {
  check(q, p => {
    assert.equal(p.isClassical, true, q)
    assert.ok(p.byPlatform.bilibili.some(x => x.includes('交响练习曲')), `${q}: bili=${JSON.stringify(p.byPlatform.bilibili)}`)
    assert.ok(p.byPlatform.youtube.some(x => x.includes('Symphonic Etudes')), `${q}: yt=${JSON.stringify(p.byPlatform.youtube)}`)
    assert.ok(
      p.byPlatform.youtube.some(x => x.includes('Etudes symphoniques') || x.includes('Op. 13')),
      `${q}: yt=${JSON.stringify(p.byPlatform.youtube)}`,
    )
    assert.ok(!p.allVariants.some(x => x.includes('罗伯特')), `${q}: must use concise surname`)
  })
}

// 2. Composer-scoped disambiguation (zero cross-composer grafting!)
check('拉赫玛尼诺夫 第三钢琴协奏曲', p => {
  assert.deepEqual(p.byPlatform.youtube, ['Rachmaninoff Piano Concerto No. 3', 'Rachmaninoff Op. 30'])
  assert.ok(!p.allVariants.some(x => /BB|127|Bartok/i.test(x)))
})
check('马勒 第九交响曲', p => {
  assert.ok(p.byPlatform.youtube.includes('Mahler Symphony No. 9'))
  assert.ok(!p.allVariants.some(x => /125|Choral|Beethoven/i.test(x)))
})
check('德彪西 月光', p => {
  assert.ok(p.byPlatform.youtube.includes('Debussy Clair de lune'))
  assert.ok(!p.allVariants.some(x => /Beethoven|27/i.test(x)))
})
check('贝多芬 月光', p => {
  assert.ok(p.byPlatform.youtube.includes('Beethoven Moonlight Sonata'))
  assert.ok(p.byPlatform.bilibili.includes('贝多芬 月光奏鸣曲'))
})

// 3. Chinese shorthands & dual-role artists
check('富特文格勒 贝九', p => {
  assert.deepEqual(p.byPlatform.bilibili, [
    '富特文格勒 贝九',
    '富特文格勒 贝多芬 第九交响曲',
    'Furtwangler Beethoven Symphony No. 9',
  ])
  assert.ok(p.byPlatform.youtube.includes('Furtwangler Beethoven Symphony No. 9'))
})
check('霍洛维茨 拉三', p => {
  assert.deepEqual(p.byPlatform.bilibili, [
    '霍洛维茨 拉三',
    '霍洛维茨 拉赫玛尼诺夫 第三钢琴协奏曲',
    'Horowitz Rachmaninoff Piano Concerto No. 3',
  ])
})
check('阿格里奇 柴一', p => {
  assert.deepEqual(p.byPlatform.bilibili, [
    '阿格里奇 柴一',
    '阿格里奇 柴可夫斯基 第一钢琴协奏曲',
    'Argerich Tchaikovsky Piano Concerto No. 1',
  ])
})
check('肯普夫 舒曼op13', p => {
  assert.deepEqual(p.byPlatform.bilibili, [
    '肯普夫 舒曼op13',
    '肯普夫 舒曼 交响练习曲',
    'Kempff Schumann Symphonic Etudes',
  ])
})

// 4. Full 25k offline catalog resolution (uncurated works!)
check('贝多芬op131', p => {
  assert.deepEqual(p.byPlatform.bilibili, ['贝多芬op131', '贝多芬 第14弦乐四重奏', 'Beethoven String Quartet No. 14'])
  assert.deepEqual(p.byPlatform.youtube, ['Beethoven String Quartet No. 14', 'Beethoven Op. 131'])
})
check('莫扎特k466', p => {
  assert.deepEqual(p.byPlatform.bilibili, ['莫扎特k466', '莫扎特 第20钢琴协奏曲', 'Mozart Piano Concerto No. 20'])
})
check('勃拉姆斯op83', p => {
  assert.deepEqual(p.byPlatform.bilibili, ['勃拉姆斯op83', '勃拉姆斯 第2钢琴协奏曲', 'Brahms Piano Concerto No. 2'])
})
check('巴赫bwv1007', p => {
  assert.deepEqual(p.byPlatform.bilibili, ['巴赫bwv1007', '巴赫 第1无伴奏大提琴组曲', 'Bach Cello Suite No. 1'])
})
check('舒伯特d899', p => {
  assert.deepEqual(p.byPlatform.bilibili, ['舒伯特d899', '舒伯特 即兴曲 D. 899', 'Schubert 4 Impromptus D. 899'])
})
check('勃拉姆斯op117', p => {
  assert.deepEqual(p.byPlatform.bilibili, ['勃拉姆斯op117', '勃拉姆斯 间奏曲 Op. 117', 'Brahms Intermezzos Op. 117'])
})
check('肖斯塔科维奇 op47', p => {
  assert.ok(p.byPlatform.bilibili.includes('肖斯塔科维奇 第五交响曲'))
  assert.ok(!p.allVariants.some(x => x.includes('德米特里')))
})
check('巴赫bwv1004', p => {
  assert.ok(p.byPlatform.bilibili.includes('巴赫 恰空'))
  assert.ok(!p.allVariants.some(x => x.includes('巴哈')))
})
check('李斯特 b小调奏鸣曲', p => {
  assert.ok(p.byPlatform.youtube.includes('Liszt Piano Sonata in B minor'))
  assert.ok(p.byPlatform.youtube.includes('Liszt S. 178'))
})
check('海顿 hob xvi 52', p => {
  assert.ok(p.byPlatform.youtube.includes('Haydn Hob. XVI:52'))
})

// 5. Non-classical query untouched
check('周杰伦 晴天', p => {
  assert.equal(p.isClassical, false)
  assert.deepEqual(p.byPlatform.bilibili, ['周杰伦 晴天'])
  assert.deepEqual(p.byPlatform.youtube, ['周杰伦 晴天'])
})

// 6. Unspaced Chinese composer+work+movement, genre/orchestra guard, ambiguity, duplicate guard & EN shorthands
check('贝多芬第七交响曲', p => {
  assert.ok(p.byPlatform.bilibili.includes('贝多芬第七交响曲'), JSON.stringify(p.byPlatform.bilibili))
  assert.ok(p.byPlatform.youtube.includes('Beethoven Symphony No. 7'), JSON.stringify(p.byPlatform.youtube))
  assert.ok(p.byPlatform.youtube.includes('Beethoven Op. 92'), JSON.stringify(p.byPlatform.youtube))
})
check('贝多芬第一交响曲第二乐章', p => {
  assert.ok(p.byPlatform.bilibili.some(x => x.includes('贝多芬') && x.includes('一交响曲') && x.includes('第二乐章')), JSON.stringify(p.byPlatform.bilibili))
  assert.ok(p.byPlatform.youtube.some(x => x.includes('Beethoven') && x.includes('Symphony No. 1') && x.includes('Movement 2')), JSON.stringify(p.byPlatform.youtube))
})
check('Beethoven Symphony No. 9', p => {
  assert.ok(p.byPlatform.bilibili.includes('贝多芬 第九交响曲'), JSON.stringify(p.byPlatform.bilibili))
  assert.ok(!p.allVariants.some(x => /vienna/i.test(x)), JSON.stringify(p.allVariants))
})
check('Furtwängler Beethoven 9', p => {
  assert.ok(p.byPlatform.bilibili.some(x => x.includes('富特文格勒') && x.includes('贝多芬')), JSON.stringify(p.byPlatform.bilibili))
})
check('Mahler 9', p => {
  assert.ok(p.byPlatform.bilibili.includes('马勒 第9交响曲'), JSON.stringify(p.byPlatform.bilibili))
  assert.ok(p.byPlatform.youtube.includes('Mahler Symphony No. 9'), JSON.stringify(p.byPlatform.youtube))
})
check('李帕蒂 肖邦圆舞曲', p => {
  assert.ok(p.byPlatform.youtube.some(x => x.includes('Lipatti') && x.includes('Chopin') && /Waltz/i.test(x)), JSON.stringify(p.byPlatform.youtube))
})
check('拉赫玛尼诺夫 拉三', p => {
  assert.ok(!p.allVariants.some(x => /Rachmaninoff\s+Rachmaninoff/i.test(x)), JSON.stringify(p.allVariants))
  assert.ok(p.byPlatform.youtube.includes('Rachmaninoff Piano Concerto No. 3'), JSON.stringify(p.byPlatform.youtube))
})
check('里希特', p => {
  assert.ok(p.byPlatform.youtube.includes('Richter'), JSON.stringify(p.byPlatform.youtube))
  assert.ok(!p.byPlatform.youtube.includes('Sviatoslav Richter'), JSON.stringify(p.byPlatform.youtube))
})
check('卡尔里希特', p => {
  assert.ok(p.byPlatform.youtube.includes('Karl Richter'), JSON.stringify(p.byPlatform.youtube))
})
check('富特汪格勒 贝九', p => {
  assert.ok(p.byPlatform.youtube.some(x => x.includes('Furtwangler') && x.includes('Beethoven Symphony No. 9')), JSON.stringify(p.byPlatform.youtube))
})
check('拉赫马尼诺夫 拉三', p => {
  assert.ok(!p.allVariants.some(x => /Rachmaninoff\s+Rachmaninoff/i.test(x)), JSON.stringify(p.allVariants))
})

// 7. Conservative expansion: surname-first names, English ensembles, no dropped words, clean YouTube
check('vegh quartet bartok', p => {
  assert.deepEqual(p.byPlatform.bilibili, ['vegh quartet bartok', '维格四重奏 巴托克'])
  assert.deepEqual(p.byPlatform.youtube, ['vegh quartet bartok'])
  assert.ok(!p.composerKeys.includes('贝拉'), JSON.stringify(p.composerKeys))
})
check('fricsay mozart', p => {
  assert.ok(p.byPlatform.bilibili.includes('弗里乔伊 莫扎特'), JSON.stringify(p.byPlatform.bilibili))
  assert.ok(!p.allVariants.some(x => x.includes('费伦茨')), JSON.stringify(p.allVariants))
})
check('ligeti', p => {
  assert.ok(p.byPlatform.bilibili.includes('利盖蒂'), JSON.stringify(p.byPlatform.bilibili))
  assert.ok(!p.allVariants.some(x => x.includes('捷尔吉')), JSON.stringify(p.allVariants))
})
check('kodaly', p => {
  assert.ok(p.byPlatform.bilibili.includes('柯达伊'), JSON.stringify(p.byPlatform.bilibili))
  assert.ok(!p.allVariants.some(x => x.includes('佐尔坦')), JSON.stringify(p.allVariants))
})
check('szigeti bach', p => {
  assert.ok(p.byPlatform.bilibili.includes('西盖蒂 巴赫'), JSON.stringify(p.byPlatform.bilibili))
  assert.ok(!p.allVariants.some(x => x.includes('约瑟夫')), JSON.stringify(p.allVariants))
})
check('solomon beethoven', p => {
  assert.ok(p.byPlatform.bilibili.includes('所罗门 贝多芬'), JSON.stringify(p.byPlatform.bilibili))
  assert.ok(!p.allVariants.some(x => x.includes('卡特纳')), JSON.stringify(p.allVariants))
})
check('tokyo string quartet beethoven', p => {
  assert.ok(p.byPlatform.bilibili.includes('Tokyo String Quartet 贝多芬'), JSON.stringify(p.byPlatform.bilibili))
  assert.ok(!p.allVariants.some(x => /^Quartet\b/.test(x)), JSON.stringify(p.allVariants))
})
check('bartok string quartet', p => {
  assert.ok(!p.allVariants.some(x => x === 'Quartet'), JSON.stringify(p.allVariants))
})
check('oistrakh richter', p => {
  assert.ok(p.allVariants.every(x => /richter/i.test(x)), JSON.stringify(p.allVariants))
})
check('gould goldberg', p => {
  assert.ok(p.allVariants.every(x => /goldberg/i.test(x)), JSON.stringify(p.allVariants))
})
check('富特文格勒 柏林爱乐 贝九', p => {
  assert.ok(p.byPlatform.bilibili.every(x => x.includes('柏林爱乐')), JSON.stringify(p.byPlatform.bilibili))
})

console.log('All classical search expansion assertions passed!')
