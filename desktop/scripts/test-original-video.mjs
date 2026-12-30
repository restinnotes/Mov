import assert from 'node:assert/strict'
import { handoffVideo,resolveVideoTarget,sameVideoPart,storedPart } from '../src/modules/sourceInspector/originalVideo.ts'

const aid=117807362670895, bvid='BV1Q4y1x7x9z'
const track = (page,cid) => ({id:'bilibili:'+aid,source:'bilibili',syncPayload:{aid,bvid,page,cid}})
const p20=track(20,57201), p21=track(21,57202)
const none=async()=>{throw Error('unexpected lookup')}
const resolve=t=>resolveVideoTarget(t,none,none)
assert.equal(storedPart(p20),20)
assert.deepEqual(await resolve(p20),{video:'av'+aid,page:20})
const noPage={id:'bilibili:'+aid,syncPayload:{cid:57201}}
assert.equal((await resolveVideoTarget(noPage,async()=>({bvid,avid:aid}),async()=>[{cid:57202,page:21},{cid:57201,page:20}])).page,20)
await assert.rejects(resolveVideoTarget(noPage,async()=>({bvid,avid:aid}),async()=>[]),/无法确认|Could not resolve/i)
await assert.rejects(resolve({id:'netease:42'}),/没有|no Bilibili original video/i)
await assert.rejects(resolve({id:'bilibili:https://invalid.example/page'}))
assert.equal(sameVideoPart(p20,{...p20}),true)
assert.equal(sameVideoPart(p20,p21),false)
const queue=Array.from({length:229},(_,i)=>({id:'local:'+i}))
queue[198]=p20;queue[197]=p21
let current=queue[198],pauseCount=0,opened=null
const deps={resolve,current:()=>({track:current,playing:true,positionMs:139930}),open:async url=>{opened=url},pause:async()=>{pauseCount++}}
assert.equal(await handoffVideo(queue.filter(t=>sameVideoPart(t,p20)).at(0),deps),'https://www.bilibili.com/video/av'+aid+'/?p=20&t=139')
assert.equal(pauseCount,1)
await handoffVideo(queue.slice().reverse().find(t=>sameVideoPart(t,p21)),deps)
assert.ok(opened.endsWith('?p=21&t=0'));assert.equal(pauseCount,1)
await assert.rejects(handoffVideo(p20,{...deps,open:async()=>{throw Error('open failed')}}))
assert.equal(pauseCount,1)
await handoffVideo(p20,{...deps,open:async()=>{current=p21}})
assert.equal(pauseCount,1)
console.log('Original-video handoff, stable source identity, 199/229, race and failure cases passed.')
