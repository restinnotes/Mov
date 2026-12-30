import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { gunzipSync } from 'node:zlib'
import { compileFullClassicalCatalog, buildSmartPlaylistTopics, prepareSmartSources } from '../src/modules/classical/smartPlaylists.ts'
import { classicalListeningRows } from '../src/modules/classical/presentation.ts'
import { basicSourceFromTrack } from '../src/modules/classical/recognitionEngine.ts'
import { explicitPerson, applyEdits, emptyReview, acceptReview, undoReview, reviewBatch, previewReview } from '../src/modules/classical/review.ts'
import { biliDescriptionCredits } from '../src/modules/classical/biliCredits.ts'

const cat = compileFullClassicalCatalog(JSON.parse(gunzipSync(readFileSync(new URL('../public/classical/catalog-full.json.gz',import.meta.url)))))
const { engine, dictionary } = cat
assert.equal(explicitPerson(dictionary,'Bedřich Smetana','c')?.id,'local:smetana')
assert.equal(explicitPerson(dictionary,'BEDRICH SMETANA','c'),null)
for (const [name,id] of [['Fritz Kreisler','local:kreisler'],['Leopold Godowsky','local:godowsky'],['Henryk Wieniawski','wd:Q272184']]) {
  assert.equal(explicitPerson(dictionary,name,'c')?.id,id)
  if (id.startsWith('local:')) assert.equal(explicitPerson(dictionary,name,'p')?.id,id)
}
assert.equal(biliDescriptionCredits('Producer – Michel Bernstein\nCello – Paul Szabo\n音乐会补充了三首贝多芬作品。',1),'Cello – Paul Szabo')
let state = emptyReview()
engine.review = r => applyEdits(r,state.entries[r.source.id],dictionary)
const bv = 'BV1NV4y1H7Qn'
const rows = [1,2,3].map(page => {
  const cid = 5000+page
  const track = {title:'Mozart Sonata K.448', id:'bilibili:'+bv, source:'bilibili', audioUrl:'file:///secret',
    syncPayload:{bvid:bv,subAudioId:String(cid),submissionTitle:'Piano',page}}
  return {track,canonicalKey:track.id+':'+cid,listenMs:1000,playCount:1,lastPlayedAt:0}
})
const recognize = () => rows.map(x => engine.recognizeListening(basicSourceFromTrack(x.track)))
const original = recognize()
const batch = await reviewBatch(original,0)
assert(!batch.prompt.includes(bv) && !batch.prompt.includes('secret'))
const reply = (...changes) => JSON.stringify({batch:batch.batch,changes})
const changes = [[1,2,'+p','Josef Lhévinne','credit'],[2,3,'+p','Rosina Lhévinne','credit']]
const preview = text => previewReview(batch,text,dictionary)
const proposed = preview(reply(...changes))
assert.deepEqual(proposed.flatMap(x=>x.errors),[])
assert.throws(()=>preview(reply(...changes,changes[0])))
assert.throws(()=>preview(reply([1,4,'+c','Fritz Kreisler','test'])))
assert.throws(()=>preview(reply([1,2,'delete','all','test'])))
assert.throws(()=>preview('{"batch":"other","changes":[]}'))
assert.throws(()=>acceptReview(state,batch,preview(reply([1,1,'+p','https://invalid','test']))))
const local = preview(reply([1,2,'+p','Georges Janzer','credit'],[1,1,'+c','Eduard Schütt','composer']))
assert.deepEqual(local[0].localNames,['Eduard Schütt','Georges Janzer'])
state = JSON.parse(JSON.stringify(acceptReview(state,batch,local)))
assert.deepEqual(rows.map(x=>engine.recognize(basicSourceFromTrack(x.track))),original)
const measured = prepareSmartSources(rows,cat)
const corrected = classicalListeningRows(measured.sources,measured.evidence,'PERFORMER').find(r=>r.label==='Georges Janzer')
assert.equal(corrected.ms,2000)
assert.equal(corrected.plays,2)
assert.equal(buildSmartPlaylistTopics(rows,cat).find(t=>t.name==='Georges Janzer').tracks.length,2)
assert.ok(recognize()[0].programComposers.some(c=>c.name==='Eduard Schütt') || recognize()[0].composer?.name==='Eduard Schütt')
assert.deepEqual(undoReview(state).entries,{})
state = emptyReview()
state = JSON.parse(JSON.stringify(acceptReview(state,batch,proposed)))
assert.throws(()=>acceptReview(state,batch,proposed))
assert.notEqual((await reviewBatch(recognize(),state.revision)).batch,batch.batch)
const topics = buildSmartPlaylistTopics(rows,cat).filter(t=>t.dimension==='performer')
assert.equal(topics.find(t=>t.name==='Josef Lhévinne').tracks.length,2)
assert.equal(topics.find(t=>t.name==='Rosina Lhévinne').tracks.length,2)
state = undoReview(state)
assert.deepEqual(recognize(),original)
const wrong = {...original[0],composer:{id:'wrong',name:'Wrong'},works:[{id:'w',name:'Wrong Work',composerId:'wrong'}]}
const trial=await reviewBatch([wrong],0)
const [fixed]=previewReview(trial,JSON.stringify({batch:trial.batch,changes:[[1,1,'-c','Wrong','credit'],[1,1,'+c','Fritz Kreisler','credit']]}),dictionary)
assert.deepEqual(fixed.errors,[])
assert.equal(fixed.result.composer.id,'local:kreisler')
assert.equal(fixed.result.works.length,0)
const wrappedFenced = `好的，整理结果如下：\n\`\`\`json\n${reply([1,1,'+p','Georges Janzer','含{花括号}'])}\n\`\`\`\n希望有帮助！`
const wrappedProse = `说明 {注}：${reply([1,1,'+p','Georges Janzer','credit'])} 完成。`
const wrappedUnclosed = `注意 { 这是结果 ${reply([1,1,'+p','Georges Janzer','credit'])} 完毕`
for (const wrapped of [wrappedFenced, wrappedProse, wrappedUnclosed]) {
  const rowsFromWrap = preview(wrapped)
  assert.equal(rowsFromWrap.length, 1)
  assert.deepEqual(rowsFromWrap[0].errors, [])
  assert.equal(rowsFromWrap[0].localNames[0], 'Georges Janzer')
}
assert.throws(() => preview('没有 JSON 对象'))
assert.throws(() => preview(`提示：{"batch":"other","changes":[]}`), /批次|Batch ID mismatch/i)

// +w: catalog lookup (scoped by composer added in same batch, even if +w precedes +c)
const unk = { ...original[0], composer: null, programComposers: [], works: [], source: { ...original[0].source, id: 'bili:unk:1', partTitle: 'No.8 in E Minor, Op.59-2 "Rasumowsky"' } }
const unkBatch = await reviewBatch([unk], 0)
assert.ok(unkBatch.prompt.includes('+w/-w'))
const [resScoped] = previewReview(unkBatch, JSON.stringify({
  batch: unkBatch.batch,
  changes: [
    [1, 1, '+w', 'String Quartet No. 8 in E minor, Op. 59 No. 2', 'catalogue match'],
    [1, 1, '+c', 'Ludwig van Beethoven', 'composer'],
  ],
}), dictionary)
assert.deepEqual(resScoped.errors, [])
assert.equal(resScoped.result.works.length, 1)
assert.equal(resScoped.result.works[0].id, 'local:beethoven-op59sub2')

// +w: ambiguous title without composer must error, never silently guess or duplicate
const [resAmbig] = previewReview(unkBatch, JSON.stringify({
  batch: unkBatch.batch,
  changes: [[1, 1, '+w', 'Symphony No. 5', 'missing composer']],
}), dictionary)
assert.ok(resAmbig.errors.length > 0)

// +w: URL injection rejected
const [resUrl] = previewReview(unkBatch, JSON.stringify({
  batch: unkBatch.batch,
  changes: [[1, 1, '+w', 'https://evil.example/work', 'bad']],
}), dictionary)
assert.ok(resUrl.errors.length > 0)

// +w: work not present as a single catalog entry falls back to composer-scoped revieww: ID and survives reload
const [resLocalW] = previewReview(unkBatch, JSON.stringify({
  batch: unkBatch.batch,
  changes: [
    [1, 1, '+c', 'Johann Sebastian Bach', 'composer'],
    [1, 1, '+w', 'Well-Tempered Clavier, Book II, No. 9, BWV 878', 'exact movement'],
  ],
}), dictionary)
assert.deepEqual(resLocalW.errors, [])
assert.deepEqual(resLocalW.localNames, ['Well-Tempered Clavier, Book II, No. 9, BWV 878'])
assert.ok(resLocalW.edits.w[0].startsWith('revieww:'))
const localState = JSON.parse(JSON.stringify(acceptReview(emptyReview(), unkBatch, [resLocalW])))
const reloaded = applyEdits(unk, localState.entries[unk.source.id], dictionary)
assert.equal(reloaded.works.length, 1)
assert.equal(reloaded.works[0].name, 'Well-Tempered Clavier, Book II, No. 9, BWV 878')
assert.equal(reloaded.works[0].composerId, reloaded.composer.id)

// +w: catalog work alias matches Goldberg Variations directly
const [resDirect] = previewReview(unkBatch, JSON.stringify({
  batch: unkBatch.batch,
  changes: [
    [1, 1, '+c', 'Johann Sebastian Bach', 'composer'],
    [1, 1, '+w', 'Goldberg Variations, BWV 988', 'direct alias'],
  ],
}), dictionary)
assert.deepEqual(resDirect.errors, [])
assert.equal(resDirect.result.works[0].id, 'local:bach-bwv988')

// +w: removing a wrong work and adding a replacement work together succeeds
const [resSwap] = previewReview(trial, JSON.stringify({
  batch: trial.batch,
  changes: [
    [1, 1, '-c', 'Wrong', 'wrong'],
    [1, 1, '+c', 'Johann Sebastian Bach', 'bach'],
    [1, 1, '-w', 'Wrong Work', 'wrong work'],
    [1, 1, '+w', 'Goldberg Variations, BWV 988', 'right work'],
  ],
}), dictionary)
assert.deepEqual(resSwap.errors, [])
assert.equal(resSwap.result.works[0].id, 'local:bach-bwv988')

// +w: words starting with "Di"/"So" must not confuse the catalogue code matcher (Diabelli Op. 120)
const [resDiabelli] = previewReview(unkBatch, JSON.stringify({
  batch: unkBatch.batch,
  changes: [
    [1, 1, '+c', 'Ludwig van Beethoven', 'composer'],
    [1, 1, '+w', 'Diabelli Variations, Op. 120', 'catalogue match'],
  ],
}), dictionary)
assert.deepEqual(resDiabelli.errors, [])
assert.equal(resDiabelli.result.works[0].id, 'local:beethoven-op120')

console.log('Classical review round trip passed')
