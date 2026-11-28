<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { api, errorText, type Goal, type Task } from '@/api'
import { localDateKey } from '@/format'

const props = defineProps<{ goals: Goal[] }>()
const names = computed(() => new Map(props.goals.map(goal => [goal.id, goal.title])))
const today = new Date()
const todayKey = localDateKey(today)
const offset = ref(0)
const reload = ref(0)
const loading = ref(true)
const error = ref('')
const tasks = ref<Task[]>([])
const taskColors = computed(() => new Map(tasks.value.map((task, index) => [task.id, [0, 3, 6, 1, 4, 2, 5][index % 7]])))
const dates = computed(() => Array.from({ length: 7 }, (_, index) => {
  const day = new Date(today)
  day.setDate(today.getDate() - (today.getDay() + 6) % 7 + offset.value * 7 + index)
  return localDateKey(day)
}))
watch([dates, reload], async ([week], _, onCleanup) => {
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  loading.value = true
  error.value = ''
  tasks.value = []
  try {
    const { data } = await api.get<Task[]>('/tasks', {
      params: { from: week[0], to: week[6] }, signal: controller.signal,
    })
    if (!controller.signal.aborted) tasks.value = data
  } catch (e) {
    if (!controller.signal.aborted) error.value = errorText(e)
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}, { immediate: true })
function durationText(minutes: number) {
  if (!minutes) return ''
  const h = Math.floor(minutes / 60)
  const m = minutes % 60
  if (h && m) return `${h}h ${m}m`
  if (h) return `${h}h`
  return `${m}m`
}
</script>
<template>
  <section class="panel calendar" aria-label="全部目标周视图">
    <header>
      <h2>{{ dates[0] }} 至 {{ dates[6].slice(5) }}</h2>
      <nav aria-label="选择周"><button @click="offset--">上一周</button><button :disabled="offset===0" @click="offset=0">本周</button><button @click="offset++">下一周</button></nav>
    </header>
    <p v-if="loading" role="status">正在读取本周任务…</p>
    <p v-else-if="error" role="alert">{{ error }} <button @click="reload++">重试</button></p>
    <template v-else>
      <p v-if="!tasks.length">本周没有安排任务。</p>
      <div class="week-view"><div class="week-row">
        <div v-for="(day,index) in dates" :key="day" class="week-cell" :class="{today: day===todayKey}">
          <div class="week-date">{{ ['周一','周二','周三','周四','周五','周六','周日'][index] }} · {{ day.slice(5) }}</div>
          <div class="week-tasks">
            <div v-for="task in tasks.filter(t => t.taskDate===day)" :key="task.id" class="week-task" :class="['dopa-'+taskColors.get(task.id), {done:task.status==='DONE'}]">
              <strong>{{ task.title }}</strong><small>{{ names.get(task.goalId) || '学习目标 '+task.goalId }} · {{ durationText(task.estimatedMinutes) }}</small>
            </div>
          </div>
        </div>
      </div></div>
    </template>
  </section>
</template>
<style scoped>
.calendar{padding:clamp(16px,2.4vw,32px);min-width:0}
.calendar header,.calendar nav{display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.calendar header{justify-content:space-between;margin-bottom:18px}
.calendar h2{font-size:18px}
.calendar button{background:var(--surface);color:var(--ink);border:1px solid var(--line);border-radius:8px;padding:6px 10px}
.week-view{overflow-x:auto}
.week-row{min-width:680px}
.week-view{margin-top:4px}
.week-head{display:grid;grid-template-columns:repeat(7,minmax(0,1fr));gap:8px;margin-bottom:8px}
.week-head span{text-align:center;color:var(--muted);font-size:12px;font-weight:500}
.week-row{display:grid;grid-template-columns:repeat(7,minmax(0,1fr));gap:8px;margin-bottom:8px}
.week-cell{min-height:96px;padding:8px;border:1px solid var(--line);border-radius:10px;background:var(--surface)}
.week-cell.today{border-color:var(--accent);box-shadow:0 0 0 1px var(--accent)}
.week-date{color:var(--muted);font-size:12px;margin-bottom:6px;font-weight:500}
.week-cell.today .week-date{color:var(--accent-strong);font-weight:600}
.week-tasks{display:flex;flex-direction:column;gap:5px}
.week-task{padding:6px 8px;border-radius:7px;font-size:12px}
.week-task strong{display:block;font-weight:600;line-height:1.35;overflow-wrap:anywhere}
.week-task small{display:block;margin-top:2px;color:inherit;opacity:.75;font-size:11px}
.week-task.done strong{text-decoration:line-through;opacity:.7}
/* 七色轮换，目标名称独立显示。 */
.dopa-0{background:#ffd6d6;color:#c2255c}
.dopa-1{background:#ffe0b3;color:#d9480f}
.dopa-2{background:#fff3bf;color:#b8860b}
.dopa-3{background:#b2f2bb;color:#087f5b}
.dopa-4{background:#99e9f2;color:#0b7285}
.dopa-5{background:#a5d8ff;color:#1864ab}
.dopa-6{background:#d0bfff;color:#5f3dc4}
</style>
