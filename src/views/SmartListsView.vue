<script setup lang="ts">
import { computed,onMounted,ref } from 'vue'
import { useRoute,useRouter } from 'vue-router'
import { usePlaybackStatsStore } from '@/stores/playbackStats'
import { useHistoryStore } from '@/stores/history'
import { usePlayerStore, type TrackInfo } from '@/stores/player'
import { extractTrackCid,trackPlaybackIdentityKey } from '@/modules/playback/biliParts'
import { useLikedSongsStore } from '@/stores/likedSongs'
import { formatTrackDuration } from '@/utils/timeFormat'
import BilibiliCoverImage from '@/components/BilibiliCoverImage.vue'

const stats=usePlaybackStatsStore(),history=useHistoryStore(),player=usePlayerStore(),likes=useLikedSongsStore()
const route=useRoute(),router=useRouter(),query=ref('')
onMounted(()=>void stats.flushAndRefresh())
const groups=computed(()=>{
  const heard=new Map(stats.summaries.all.items.map(s=>[s.identityKey,s]))
  const bins=new Map<string,{label:string; tracks:TrackInfo[]; count:number}>()
  function add(label:string,t:TrackInfo,count:number){const group=bins.get(label) || {label,tracks:[],count:0};group.tracks.push(t);group.count+=count;bins.set(label,group)}
  for(const {track} of history.entries){
    const count=heard.get(trackPlaybackIdentityKey(track))?.playCount ?? 0
    if(count>1) add('经常重听',track,count)
    if(count===1) add('听过一次',track,count)
    for(const [field,label] of [['composer','作曲家'],['performer','演奏者']] as const){
      const names=track.syncPayload?.[field]
      for(const value of Array.isArray(names)? names:[names]) if(typeof value==='string'&&value.trim()) add(label+' · '+value.trim(),track,count)
    }
  }
  return [...bins.values()].sort((a,b)=>b.count-a.count||b.tracks.length-a.tracks.length||a.label.localeCompare(b.label))
})
const chosen=computed(()=>groups.value.find(v=>v.label===route.query.list))
const shown=computed(()=>(chosen.value?.tracks||[]).filter(v=>(v.title+' '+v.artist).toLowerCase().includes(query.value.trim().toLowerCase())))
function playList(shuffle=false){const rows=shown.value;if(!rows.length)return;const track=shuffle?rows[Math.floor(Math.random()*rows.length)]:rows[0];player.playAll(rows,track.id,track.playlistKey,extractTrackCid(track))}
</script>
<template>
  <section class="smart-view">
    <button v-if="chosen" class="button" @click="router.back()">‹ 智能歌单</button><h1>{{ chosen?.label || '智能歌单' }}</h1>
    <template v-if="chosen">
      <div class="tools"><input v-model="query" type="search" placeholder="搜索歌单" aria-label="搜索歌单"><button class="button" @click="playList()">全部播放</button><button class="button" @click="playList(true)">随机起播</button></div>
      <div v-for="track in shown" :key="trackPlaybackIdentityKey(track)" class="row">
        <button class="track" @click="player.play(track)"><BilibiliCoverImage v-if="track.coverUrl" :src="track.coverUrl"/><span>{{track.title}}<small>{{track.artist}}</small></span></button>
        <time>{{formatTrackDuration(track.durationMs)}}</time><button class="button" title="喜欢这首曲目" @click="likes.toggleTrack(track)">♡</button>
      </div>
    </template>
    <template v-else>
      <p v-if="!groups.length">{{stats.loading?'正在读取听歌记录…':'听过的录音会在这里按收听记录整理。'}}</p>
      <RouterLink v-for="g in groups" :key="g.label" class="row link" :to="{name:'smart',query:{list:g.label}}"><span>{{g.label}}</span><small>{{g.tracks.length}} 首 · {{g.count}} 次播放　›</small></RouterLink>
    </template>
  </section>
</template>
<style scoped>
.smart-view{max-width:1040px;padding:28px 34px;margin:auto;color:var(--md-on-surface)}h1{font:600 32px Georgia,serif;margin:0 0 22px}.tools,.row,.track{display:flex;align-items:center;gap:12px}.tools{margin:10px 0 16px}.row{justify-content:space-between;padding:10px 6px;border-bottom:1px solid var(--md-outline-variant)}.track,.button,.link{color:inherit;background:none;border:0;text-align:left;cursor:pointer;text-decoration:none}.track{flex:1}.track img{width:36px;height:36px;object-fit:cover;border-radius:4px}.button{color:var(--md-primary);padding:7px}.row small{display:block;color:var(--md-on-surface-variant)}time{font-variant-numeric:tabular-nums}
</style>
