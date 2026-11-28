<script setup lang="ts">
import { ref,onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Box, Delete } from '@element-plus/icons-vue'
import { api,errorText,type Goal } from '@/api'
import { permanentlyDeleteGoal } from '@/goalActions'
const goals=ref<Goal[]>([]), loading=ref(true), error=ref('')
async function load(){
  loading.value=true;error.value=''
  try {goals.value=(await api.get<Goal[]>('/goals/archived')).data}
  catch(e){error.value=errorText(e)}finally{loading.value=false}
}
async function remove(goal:Goal){
  try{if(await permanentlyDeleteGoal(goal)){goals.value=goals.value.filter(g=>g.id!==goal.id);ElMessage.success('目标已永久删除')}}
  catch(e){ElMessage.error(errorText(e))}
}
onMounted(load)
</script>
<template>
<section class="settings-section-card archive-list">
  <p v-if="loading" role="status">正在读取已归档目标…</p>
  <div v-else-if="error" role="alert">{{ error }} <button class="secondary-button" @click="load">重试</button></div>
  <div v-else-if="!goals.length" class="archive-empty"><el-icon><Box/></el-icon><h2>还没有归档的目标</h2><p>在学习目标卡片上选择「归档」，就可以在这里回看。</p></div>
  <article v-for="goal in goals" :key="goal.id">
    <header><h2>{{goal.title}}</h2><button type="button" class="remove" :aria-label="'永久删除 '+goal.title" @click="remove(goal)"><el-icon><Delete/></el-icon> 删除</button></header>
    <small>{{goal.startDate}} — {{goal.deadline}} · 每日 {{goal.dailyMinutes}} 分钟</small>
    <p v-if="goal.description">{{goal.description}}</p><p v-if="goal.expectedOutcome">预期成果 · {{goal.expectedOutcome}}</p>
  </article>
</section>
</template>
<style scoped>.archive-list article{padding:16px 0;border-bottom:1px solid #dde6ed}.archive-list article:last-child{border:0}.archive-list header{display:flex;align-items:center;justify-content:space-between;gap:14px}.archive-list h2{font-size:18px;overflow-wrap:anywhere}.archive-list p{margin:7px 0;color:#40596a;overflow-wrap:anywhere}.archive-list small{color:#566a79}.remove{display:inline-flex;align-items:center;gap:5px;flex:none;background:none;border:0;color:#9b413c;padding:8px}.remove:hover{background:#fff1ed;border-radius:6px}.archive-empty{padding:22px;text-align:center}.archive-empty>.el-icon{font-size:28px;color:#518076}</style>
