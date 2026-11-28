<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api, errorText } from '@/api'
type Report = {
  periodStart: string; periodEnd: string; weekStudyMinutes: number; weekCompletedTasks: number;
  undatedCompletedTasks: number; totalTasks: number; completedTasks: number; completionRate: number;
  daily: { date: string; minutes: number; completedTasks: number }[];
  goals: { title: string; deadline: string; completedTasks: number; totalTasks: number; completionRate: number }[];
}
type Recommendation = { taskId: number; title: string; goalTitle: string; reason: string; score: number }
type RecommendationReport = {
  items: Recommendation[]; recordCount: number; recordStart?: string; recordEnd?: string;
}
const report = ref<Report>()
const recommendationReport = ref<RecommendationReport>()
const reportLoading = ref(false), recommendationsLoading = ref(false)
const reportError = ref(''), recommendationsError = ref('')
async function loadReport() {
  reportLoading.value=true; reportError.value=''
  try { report.value=(await api.get<Report>('/reports/weekly',{ params:{ includeRecommendations:false } })).data }
  catch(error) { reportError.value=errorText(error) }
  finally { reportLoading.value=false }
}
async function loadRecommendations() {
  recommendationsLoading.value=true; recommendationsError.value=''
  try { recommendationReport.value=(await api.get<RecommendationReport>('/recommendations')).data }
  catch(error) { recommendationsError.value=errorText(error) }
  finally { recommendationsLoading.value=false }
}
onMounted(() => { void loadReport(); void loadRecommendations() })
</script>

<template>
  <div class="review-page">
    <div class="page-heading"><div><h1>学习复盘</h1></div></div>
    <div class="review-columns">
      <section class="panel review-card" aria-labelledby="weekly-title">
        <h2 id="weekly-title">本周学习报告</h2>
        <p v-if="reportLoading" role="status">正在读取周报…</p>
        <div v-else-if="reportError" role="alert">{{ reportError }} <button class="secondary-button" @click="loadReport">重试周报</button></div>
        <template v-else-if="report">
          <p class="review-range">{{ report.periodStart }} 至 {{ report.periodEnd }} · 本地服务日期</p>
          <dl class="review-metrics">
            <div><dt>本周记录时长</dt><dd>{{ report.weekStudyMinutes }} 分钟</dd></div>
            <div><dt>本周实际完成</dt><dd>{{ report.weekCompletedTasks }} 项</dd></div>
          </dl>
          <table class="review-table">
            <caption>逐日记录</caption><thead><tr><th>日期</th><th>学习时长</th><th>实际完成</th></tr></thead>
            <tbody><tr v-for="day in report.daily" :key="day.date"><td>{{ day.date }}</td><td>{{ day.minutes }} 分钟</td><td>{{ day.completedTasks }} 项</td></tr></tbody>
          </table>
          <div class="review-total">
            <h3>当前计划进度</h3>
            <p class="review-range">截至 {{ report.periodEnd }} · 所有日期的当前计划</p>
            <p>{{ report.completedTasks }} / {{ report.totalTasks }} 项 · {{ report.completionRate }}%</p>
            <p v-if="report.undatedCompletedTasks" class="review-range">有 {{ report.undatedCompletedTasks }} 项历史完成任务缺少实际完成日期，仅计入当前计划进度。</p>
          </div>
        </template>
      </section>
      <section class="panel review-card" aria-labelledby="recommend-title">
        <h2 id="recommend-title">下一步建议</h2>
        <p v-if="recommendationReport?.recordStart" class="review-range">
          当前计划 · {{ recommendationReport.recordStart }} 至 {{ recommendationReport.recordEnd }} 的 {{ recommendationReport.recordCount }} 条学习记录
        </p>
        <p v-else-if="recommendationReport" class="review-range">基于当前计划 · 暂无学习记录</p>
        <p v-if="recommendationsLoading" role="status">正在分析后续任务…</p>
        <div v-else-if="recommendationsError" role="alert">{{ recommendationsError }} <button class="secondary-button" @click="loadRecommendations">重试建议</button></div>
        <p v-else-if="!recommendationReport?.items.length">当前暂无任务建议。<RouterLink class="review-link" to="/goals">查看学习目标</RouterLink></p>
        <ol v-else class="recommendations">
          <li v-for="item in recommendationReport.items" :key="item.taskId"><strong>{{ item.title }}</strong><small>{{ item.goalTitle }}</small><p>{{ item.reason }}</p></li>
        </ol>
      </section>
    </div>
  </div>
</template>

<style scoped>
.review-columns { display:grid;grid-template-columns:minmax(0,1.15fr) minmax(0,1fr);align-items:start;gap:16px; }
.review-card { padding:clamp(16px,2.4vw,28px);min-width:0; }
.review-card :is(h2,summary) { font-size:20px;font-weight:650; }
.review-range { margin:5px 0 16px;color:var(--text-secondary);font-size:13px; }
.review-metrics { display:flex;flex-wrap:wrap;gap:12px;margin:0 0 18px; }
.review-metrics > div { flex:1;min-width:110px;padding:12px;background:var(--surface-raised);border-radius:9px; }
.review-metrics dd { margin:4px 0 0;font-size:20px;font-weight:650; }
.review-table { width:100%;text-align:left;border-collapse:collapse; }
.review-table caption { text-align:left;font-weight:650; }
.review-table th,.review-table td { padding:9px 5px;border-bottom:1px solid var(--line);overflow-wrap:anywhere; }
.review-total { margin-top:22px; }
.recommendations { padding-inline-start:22px; }
.recommendations li { padding:8px 0; }
.recommendations small { display:block;color:var(--text-secondary); }
.review-link { color:var(--accent-strong);text-decoration:underline;text-underline-offset:3px; }
@media(max-width:1000px) { .review-columns {grid-template-columns:1fr} }
</style>
