import { defineStore } from 'pinia'
import { ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { createLogger } from '@/utils/logger'

const log = createLogger('search')

export interface SearchResult {
  id: string
  title: string
  artist: string
  album: string
  duration_ms: number
  source: string
  cover_url: string | null
  play_count?: number | null
  synced_lyrics?: string | null
  plain_lyrics?: string | null
  translated_lyrics?: string | null
}

export const useSearchStore = defineStore('search', () => {
  const results = ref<SearchResult[]>([])
  const isSearching = ref(false)
  const query = ref('')
  const platform = ref('all') // all | netease | qq | bilibili | youtube

  const failed = ref<string[]>([])
  let generation=0
  async function search(q: string,p?:string,sources?:readonly string[]) {
    const g=++generation
    if (!q.trim()) { clear(); return }
    query.value=q.trim(); if (p) platform.value=p
    isSearching.value=true; failed.value=[]
    const requested=platform.value==='aggregate' ? [...new Set(sources?.length ? sources : ['bilibili','netease'])] : [platform.value]
    const settled=await Promise.allSettled(requested.map(platform=>invoke<SearchResult[]>('search',{query:q.trim(),platform})))
    if (g!==generation) return
    const groups=settled.map((v,i)=>{
      if (v.status==='fulfilled' && Array.isArray(v.value)) return v.value
      failed.value.push(requested[i]);log.error('search failed:',requested[i]);return []
    })
    // Preserve the source's own ranking and interleave only the projection.
    const next:SearchResult[]=[]
    for(let i=0;i<Math.max(0,...groups.map(v=>v.length));i++) for(const group of groups) if(group[i]) next.push(group[i])
    results.value=next; isSearching.value=false
  }
  function clear(){generation++;results.value=[];query.value='';failed.value=[];isSearching.value=false}

  return { results, failed, isSearching, query, platform, search, clear }
})
