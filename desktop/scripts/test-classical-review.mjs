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
assert.deepEqual(local[0].localNames,['Georges Janzer','Eduard Schütt'])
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
console.log('Classical review round trip passed')
