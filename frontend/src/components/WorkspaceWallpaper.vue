<script setup lang="ts">
import {onMounted,onBeforeUnmount,ref,watch} from 'vue'
import {ElMessage} from 'element-plus'
import {useAuthStore} from '@/stores/auth'
const props=defineProps<{settings?:boolean}>()
const auth=useAuthStore(),src=ref(''),video=ref(false),busy=ref(false)
let ticket=0
async function store(id:number,file?:File|null):Promise<File|undefined>{
  const db=await new Promise<IDBDatabase>((resolve,reject)=>{
    const r=indexedDB.open('studymate-wallpapers',1)
    r.onupgradeneeded=()=>r.result.createObjectStore('files')
    r.onerror=()=>reject(r.error);r.onsuccess=()=>resolve(r.result)
  })
  try{return await new Promise((resolve,reject)=>{
    const tx=db.transaction('files',file===undefined?'readonly':'readwrite'),s=tx.objectStore('files')
    const r=file===undefined?s.get(id):file===null?s.delete(id):s.put(file,id)
    tx.oncomplete=()=>resolve(file===undefined?r.result:undefined);tx.onabort=()=>reject(tx.error)
  })}finally{db.close()}
}
function clear(){if(src.value)URL.revokeObjectURL(src.value);src.value=''}
async function load(){
  const n=++ticket,id=auth.user?.id
  clear()
  if(!id||props.settings)return
  try{const f=await store(id);if(f&&n===ticket){video.value=f.type.startsWith('video/');src.value=URL.createObjectURL(f)}}catch{/* Default background if browser storage is unavailable. */}
}
async function save(file:File|null){
  const id=auth.user?.id
  if(!id)return
  await store(id,file)
  window.dispatchEvent(new Event('wallpaper-changed'))
  ElMessage.success(file?'壁纸已应用':'已恢复默认背景')
}
async function choose(event:Event){
  const input=event.target as HTMLInputElement, file=input.files?.[0];input.value=''
  if(!file)return
  const movie=['video/mp4','video/webm'].includes(file.type)
  if(!movie&&!['image/jpeg','image/png','image/webp'].includes(file.type))return ElMessage.warning('请选择支持的图片或视频')
  if(file.size>(movie?50:8)*1024*1024)return ElMessage.warning(movie?'视频上限为 50 MB':'图片上限为 8 MB')
  const url=URL.createObjectURL(file)
  busy.value=true
  try{
    if(movie){
      const media=document.createElement('video')
      try{await new Promise<void>((resolve,reject)=>{
        const timer=window.setTimeout(()=>reject(new Error('视频读取超时')),15000)
        media.onloadeddata=()=>{clearTimeout(timer);media.videoWidth?resolve():reject()}
        media.onerror=()=>{clearTimeout(timer);reject(new Error('视频无法播放'))}
        media.preload='auto';media.src=url
      })}
      finally{media.removeAttribute('src');media.load()}
    }else{const img=new Image();img.src=url;await img.decode()}
    await save(file)
  }catch{ElMessage.error('无法读取或保存壁纸，请检查文件格式和存储空间')}finally{busy.value=false;URL.revokeObjectURL(url)}
}
async function reset(){try{await save(null)}catch{ElMessage.error('恢复默认背景失败')}}
watch(()=>auth.user?.id,load,{immediate:true})
onMounted(()=>window.addEventListener('wallpaper-changed',load))
onBeforeUnmount(()=>{ticket++;clear();window.removeEventListener('wallpaper-changed',load)})
</script>
<template>
<div v-if="settings" class="wall-options"><h2>工作台壁纸</h2><p>图片支持 JPG、PNG、WebP，最大 8 MB。视频支持 MP4、WebM，最大 50 MB。</p><label>选择本机文件<input type="file" accept="image/png,image/jpeg,image/webp,video/mp4,video/webm" :disabled="busy" @change="choose"></label><small>保存在当前浏览器，仅用于你的账号。</small><button class="secondary-button" :disabled="busy" @click="reset">恢复默认背景</button></div>
<div v-else-if="src" class="wall-layer" aria-hidden="true"><video v-if="video" :src="src" autoplay muted loop playsinline></video><img v-else :src="src" alt=""></div>
</template>
<style scoped>.wall-options,.wall-options label{display:grid;gap:12px;justify-items:start}.wall-options input{max-width:100%}.wall-layer{position:fixed;inset:0;z-index:-1;pointer-events:none;background:white}.wall-layer img,.wall-layer video{width:100%;height:100%;object-fit:cover;opacity:.45}</style>
