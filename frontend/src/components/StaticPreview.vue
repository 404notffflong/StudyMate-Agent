<script setup lang="ts">
import { computed, ref } from 'vue'
import { Calendar, DataBoard, List, TrendCharts } from '@element-plus/icons-vue'
import StudyMateAvatar from '@/components/StudyMateAvatar.vue'

const goals = [
  { name: '英语六级', tasks: [
    { title: '精听一段真题录音', day: '今天', minutes: 25 },
    { title: '整理今天的错词', day: '今天', minutes: 15 },
    { title: '完成一篇限时阅读', day: '明天', minutes: 30 },
  ] },
  { name: 'Python 入门', tasks: [
    { title: '复习列表遍历', day: '今天', minutes: 20 },
    { title: '写一个词频统计程序', day: '今天', minutes: 35 },
    { title: '记录一个容易出错的地方', day: '明天', minutes: 15 },
  ] },
]
const sections = [
  { name: '今日概览', icon: DataBoard },
  { name: '学习计划', icon: Calendar },
  { name: '学习任务', icon: List },
  { name: '学习复盘', icon: TrendCharts },
] as const

const section = ref<(typeof sections)[number]['name']>('今日概览')
const selected = ref(0)
const done = ref<string[]>([])
const goal = computed(() => goals[selected.value]!)
const today = computed(() => goal.value.tasks.filter(task => task.day === '今天'))
const visibleTasks = computed(() => section.value === '今日概览' ? today.value : goal.value.tasks)
const completed = computed(() => visibleTasks.value.filter(task => done.value.includes(task.title)).length)
const minutes = computed(() => visibleTasks.value.reduce((total, task) => total + task.minutes, 0))
const completedMinutes = computed(() => visibleTasks.value
  .filter(task => done.value.includes(task.title)).reduce((total, task) => total + task.minutes, 0))
</script>

<template>
  <div class="workspace">
    <aside class="rail">
      <div class="brand"><StudyMateAvatar :size="26" />StudyMate</div>
      <nav aria-label="学习工作台导航">
        <button v-for="item in sections" :key="item.name" :aria-current="section === item.name ? 'page' : undefined" @click="section = item.name">
          <el-icon><component :is="item.icon" /></el-icon>
          <span>{{ item.name }}</span>
        </button>
      </nav>
      <a href="https://github.com/404notffflong/StudyMate-Agent">项目源码 ↗</a>
    </aside>

    <main class="workspace-main">
      <header class="heading">
        <div>
          <h1>{{ section }}</h1>
          <p>演示工作台 · 示例数据</p>
        </div>
        <div class="goal-picker" role="group" aria-label="示例学习目标">
          <button v-for="(item, index) in goals" :key="item.name" :aria-pressed="index === selected" @click="selected = index">{{ item.name }}</button>
        </div>
      </header>

      <div class="summary" aria-label="学习摘要">
        <div><span>预计时长</span><strong>{{ minutes }} <small>分钟</small></strong></div>
        <div><span>已完成</span><strong>{{ completed }} / {{ visibleTasks.length }} <small>项</small></strong></div>
        <div><span>已完成任务用时</span><strong>{{ completedMinutes }} <small>分钟</small></strong></div>
      </div>

      <section class="workspace-panel" aria-labelledby="task-title">
        <header class="panel-heading">
          <h2 id="task-title">{{ section === '学习复盘' ? '任务完成情况' : section === '学习计划' ? '计划日程' : section === '学习任务' ? '任务清单' : '今天的任务' }}</h2>
          <span aria-live="polite">{{ completed }} / {{ visibleTasks.length }} 已完成</span>
        </header>
        <progress :value="completed" :max="visibleTasks.length" aria-label="完成进度" />
        <ul class="task-list">
          <li v-for="task in visibleTasks" :key="task.title">
            <component :is="section === '学习计划' || section === '学习复盘' ? 'div' : 'label'" class="task-row">
              <input v-if="section !== '学习计划' && section !== '学习复盘'" v-model="done" type="checkbox" :value="task.title">
              <span class="task-name">{{ task.title }}</span>
              <span class="task-time">{{ task.day }} · {{ task.minutes }} 分钟</span>
              <span v-if="section === '学习复盘'">{{ done.includes(task.title) ? '已完成' : '待完成' }}</span>
            </component>
          </li>
        </ul>
      </section>
    </main>
  </div>
</template>

<style scoped>
.workspace { min-height:100svh; display:grid; grid-template-columns:220px minmax(0,1fr); background:#edf3fa; color:#152a44 }
.rail { display:flex; flex-direction:column; gap:24px; padding:26px 18px; background:#fff; border-right:1px solid #dce5ef }
.brand,.rail button { display:flex; align-items:center; gap:10px }
.brand { padding-inline:8px; font-size:18px; font-weight:700 }
.rail nav { display:grid; gap:6px }
.rail button,.goal-picker button { min-height:44px; padding:8px 12px; border:1px solid transparent; border-radius:9px; background:transparent; color:#3d526d; text-align:left; white-space:nowrap }
.rail button[aria-current=page],.goal-picker button[aria-pressed=true] { background:#e5efff; color:#174991; font-weight:650 }
.rail a { margin-top:auto; padding:10px 8px; color:#415873 }
.workspace-main { width:100%; max-width:1300px; padding:clamp(20px,4vw,60px); margin-inline:auto }
.heading,.panel-heading { display:flex; justify-content:space-between; align-items:center; gap:12px; flex-wrap:wrap }
.heading h1 { font-size:clamp(30px,5vw,48px); line-height:1.15; margin-bottom:8px }
.heading p,.panel-heading span,.summary span,.task-time { color:#536984 }
.goal-picker { display:flex; flex-wrap:wrap; gap:4px; background:#fff; border-radius:12px; padding:4px }
.summary { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:12px; margin:24px 0 }
.summary > div,.workspace-panel { background:#fff; border:1px solid #dce5ef; border-radius:14px; padding:clamp(14px,2.4vw,28px) }
.summary strong { display:block; font-size:clamp(21px,3vw,32px); margin-top:7px }
.summary small { font-size:.48em }
.panel-heading h2 { font-size:21px }
progress { display:block; width:100%; margin:12px 0; accent-color:#3467c3 }
.task-list { margin:0; padding:0; list-style:none }
.task-row { display:flex; align-items:center; gap:10px; padding:13px 0; border-top:1px solid #e5edf5 }
label.task-row { cursor:pointer }
.task-row input { width:18px; height:18px; flex:none; accent-color:#3467c3 }
.task-name { flex:1; min-width:0; overflow-wrap:anywhere }
.task-time { font-size:13px }
.rail button:hover,.goal-picker button:hover { border-color:#bed2ef }
@media(max-width:720px) {
  .workspace { display:block }
  .rail { padding:12px 16px; gap:8px; border-right:0; border-bottom:1px solid #dce5ef }
  .rail nav { display:flex; flex-wrap:wrap; gap:2px }
  .rail button { padding-inline:6px; font-size:13px; gap:4px }
  .rail a { display:none }
  .summary { gap:5px }
  .summary > div { padding:10px }
  .summary span { font-size:12px }
}
</style>
