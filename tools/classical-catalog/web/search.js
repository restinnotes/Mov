'use strict';
// Pure static search. Never use an imported name or provenance as HTML.
const $ = s => document.querySelector(s);
const make = (tag,text) => Object.assign(document.createElement(tag),text==null?{}:{textContent:text});
const encoder = new TextEncoder();
let version=0, bootstrap, manifest, fold;
const cache = new Map();
async function jsonFile(url) {
  const r=await fetch(url); if (!r.ok) throw new Error('HTTP '+r.status);
  return r.json();
}
function initialize() {
  if (!bootstrap) bootstrap=Promise.all([jsonFile('v1/manifest.json'),jsonFile('fold.json')])
    .then(([m,f])=>{if(m.schema!==1||m.normalization!=='mov1') throw Error('不兼容的目录'); manifest=m; fold=f;})
    .catch(e=>{bootstrap=null;throw e;});
  return bootstrap;
}
const normalize = s => Array.from(s.normalize('NFKD').toLowerCase()).filter(c=>/[\p{L}\p{N}]/u.test(c)).map(c=>fold[c]??c).join('');
async function sha1(s) {return new Uint8Array(await crypto.subtle.digest('SHA-1',encoder.encode(s)));}
async function file(path,binary=false) {
  if (cache.has(path)) return cache.get(path);
  const work=(async()=>{
    const expect=manifest.files[path]; if (!expect) throw Error('分片不在目录中');
    // Distinct cache keys per revision even on a static host.
    const r=await fetch('v1/'+path+'?v='+expect.sha256);
    if (!r.ok) throw Error('HTTP '+r.status);
    let bytes=new Uint8Array(await r.arrayBuffer());
    if(bytes[0]===31 && bytes[1]===139) {
      const hash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),b=>b.toString(16).padStart(2,'0')).join('');
      if(hash!==expect.sha256 || bytes.byteLength!==expect.bytes) throw Error('分片已更换，请刷新');
      bytes=new Uint8Array(await new Response(new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'))).arrayBuffer());
    } else {
      const decodedHash=Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',bytes)),b=>b.toString(16).padStart(2,'0')).join('');
      if (!r.headers.get('content-encoding') || !expect.plain_sha256 || decodedHash!==expect.plain_sha256) throw Error('分片格式错误');
    }
    return binary?bytes:JSON.parse(new TextDecoder().decode(bytes));
  })().catch(e=>{cache.delete(path);throw e;});
  cache.set(path,work);
  // Cap tab memory; avoid prefetching every alias shard.
  if (cache.size>48) cache.delete(cache.keys().next().value);
  return work;
}
async function bucket(kind,key) {
  const b=(await sha1(key))[0] & (kind==='work'?63:255);
  return 'shards/'+kind+'/'+b.toString(16).padStart(2,'0')+'.json.gz';
}
async function matches(key) {
  if (!key) return [];
  const bits=await file('core/bloom.bin.gz',true), h=await sha1(key);
  const view=new DataView(bits.buffer,bits.byteOffset,bits.byteLength), hash=new DataView(h.buffer);
  const m=view.getUint32(4),k=view.getUint32(8);
  if (view.getUint32(0)!==0x4d564231 || m===0 || k>7 || !k) throw Error('Bloom 格式不对');
  const a=hash.getUint32(0),b=(hash.getUint32(4)|1)>>>0;
  for(let i=0;i<k;i++) {const j=(a+i*b)%m; if(!(bits[12+Math.floor(j/8)] & (1<<(j%8)))) return [];}
  return (await file(await bucket('alias',key)))[key]??[];
}
async function entity({kind,id}) {
  if (kind==='composer'){
    const core=await file('core/composers.json.gz');if(core[id]) return core[id];
  }
  return (await file(await bucket(kind,id)))[id];
}
async function search(text) {
  let hits=await matches(normalize(text));
  // Never resolve a bare catalogue number without an explicit composer.
  const parts=text.match(/^(.+?)\s*((?:opus|op|作品|KV?|D|BWV|WoO|RV|S)\s*\.?\s*\d+[a-z]?(?:[/:]\d+)?)$/iu);
  if(parts) {
    const composers=(await matches(normalize(parts[1]))).filter(x=>x.kind==='composer');
    const cat=parts[2].replace(/^作品|^opus/i,'op').replace(/^kv/i,'K');
    for(const c of composers) hits=hits.concat(await matches(normalize(c.id+'|'+cat)));
  }
  return [...new Map(hits.map(x=>[x.kind+'|'+x.id,x])).values()];
}
const kinds={composer:'作曲家',performer:'演奏者',work:'作品'};
const roles={CONDUCTOR:'指挥',PIANIST:'钢琴',VIOLINIST:'小提琴',CELLIST:'大提琴',ORCHESTRA:'乐团',PERFORMER:'演出',VOCALIST:'声乐',ORGANIST:'管风琴',VIOLIST:'中提琴'};
async function card(hit) {
  const d=await entity(hit);if(!d) throw Error('目录引用缺失');
  const art=make('article');art.append(make('small',d.credit_only?'署名线索（身份未确认）':kinds[hit.kind]),make('h2',d.name));
  if(d.catalog || d.roles?.length) art.append(make('div',[d.catalog,...(d.roles||[]).map(x=>roles[x]||x)].filter(Boolean).join(' · ')));
  if(d.birth || d.death) art.append(make('span',[d.birth||'？',d.death||''].join('–')));
  const al=(d.aliases||[]).filter(x=>x!==d.name); if(al.length) art.append(make('p',al.slice(0,6).join(' ／ ')));
  if(hit.kind==='work') {
    const button=make('button','查看录音参照');art.append(button);
    button.onclick=async()=>{
      button.disabled=true;
      try {
        const ids=[hit.id,...(d.parts||[])];
        const recs=(await Promise.all(ids.map(async id=>(await file(await bucket('recording',id)))[id]||[]))).flat();
        const ul=make('ul');
        for(const r of recs){
          const li=make('li');
          const ps=await Promise.all((r.performer_ids||[]).map(id=>entity({kind:'performer',id})));
          let txt=[r.year??'录音年未知',...ps.filter(Boolean).map(x=>x.name),r.name].join(' · ');
          const source=(r.provenance||[]).find(x=>/^https:\/\/musicbrainz\.org\/recording\//.test(x)) || (r.provenance||[]).find(x=>typeof x==='string' && x.startsWith('https://'));
          if(source){const a=make('a',txt);a.href=source;li.append(a);}else li.textContent=txt;
          ul.append(li);
        }
        button.replaceWith(recs.length?ul:make('p','这个版本的目录还没有录音参照。'));
      } catch(e) {button.disabled=false;button.textContent='读取失败，重试';}
    };
  }
  return art;
}
async function run(){
  const seq=++version;
  const text=$('#q').value.trim(); $('#result').replaceChildren();
  if(!text){$('#status').textContent='';return;}
  $('#status').textContent='正在查找…';
  try {
    await initialize();const found=await search(text);const cards=await Promise.all(found.map(card));
    if(seq!==version)return;
    $('#status').textContent=cards.length?'找到 '+cards.length+' 项':'没有找到。试试完整姓名，或“作曲家 + 作品编号”。';
    $('#result').replaceChildren(...cards);
  }catch(e){if(seq===version)$('#status').textContent='目录暂时无法读取。请检查网络后重试。';}
}
$('form').onsubmit=e=>{e.preventDefault();run();};
$('#q').addEventListener('input',()=>{++version;$('#status').textContent='';$('#result').replaceChildren();});
document.querySelectorAll('.examples button').forEach(b=>b.onclick=()=>{$('#q').value=b.textContent;run();});
