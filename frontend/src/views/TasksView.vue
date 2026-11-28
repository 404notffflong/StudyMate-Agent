<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowRight, ArrowLeft } from '@element-plus/icons-vue'
import { api, errorText, type Goal, type Task } from '@/api'
import { localDateKey, taskText } from '@/format'
import { completion } from '@/checklist'
import TaskEditor from '@/components/TaskEditor.vue'
import TomatoIcon from '@/components/TomatoIcon.vue'
import { canFocus, usePomodoro } from '@/composables/usePomodoro'

const tasks = ref<Task[]>([])
const goals = ref<Goal[]>([])
const loading = ref(true)
const scope = ref<'today'|'all'>('today')
const goalId = ref<number|null>(null)
const editor = ref<Task|null>(null)
const busyTask = reactive(new Set<number>())
const expandedTask = reactive(new Set<number>())
function toggleDetails(taskId: number) {
  if (expandedTask.has(taskId)) expandedTask.delete(taskId)
  else expandedTask.add(taskId)
}
const { finishedSignal, startFor, setDefaultTask } = usePomodoro()
watch(finishedSignal, load)
const date = localDateKey()
const rows = computed(() => tasks.value.filter(t => scope.value === 'all' || t.taskDate === date))
const shownGoals = computed(() => goals.value.filter(g => tasks.value.some(t => t.goalId === g.id)))
const selectedGoal = computed(() => goals.value.find(g => g.id === goalId.value))
const detail = computed(() => rows.value.filter(t => t.goalId === goalId.value))
const summary = computed(() => completion(selectedGoal.value ? detail.value : rows.value))
// 百分比数字与进度条：打勾后从旧值快速滚动到新值（约 0.5s），让变化可感知
const percentDisplay = ref(0)
let percentRaf = 0
function animatePercent(from: number, to: number) {
  cancelAnimationFrame(percentRaf)
  const start = performance.now()
  const duration = 500
  const frame = (now: number) => {
    const t = Math.min(1, (now - start) / duration)
    const eased = 1 - Math.pow(1 - t, 3) // easeOutCubic：先快后慢，快速滚动后平稳收尾
    percentDisplay.value = Math.round(from + (to - from) * eased)
    if (t < 1) percentRaf = requestAnimationFrame(frame)
  }
  percentRaf = requestAnimationFrame(frame)
}
watch(() => summary.value.percent, (to) => animatePercent(percentDisplay.value, to))

async function load() {
  try {
    const [t,g] = await Promise.all([api.get('/tasks'),api.get('/goals')])
    tasks.value = t.data
    setDefaultTask(tasks.value)
    goals.value = g.data
  } catch (e) { ElMessage.error(errorText(e)) } finally { loading.value = false }
}
function replaceTask(updated: Task) {
  tasks.value = tasks.value.map(t => t.id === updated.id ? updated : t).sort((a,b) => a.taskDate.localeCompare(b.taskDate) || a.id-b.id)
  setDefaultTask(tasks.value)
}
async function check(task: Task, step: Task['checklist'][number]) {
  const done = !step.done
  if (busyTask.has(task.id)) return
  step.done = done // 乐观更新：点击瞬间立即变黑并逐帧描出勾，不等服务器
  busyTask.add(task.id)
  try { replaceTask((await api.put<Task>('/tasks/'+task.id+'/checklist', {key:step.key, done})).data) }
  catch (e) { step.done = !done; ElMessage.error(errorText(e)); await load() }
  finally { busyTask.delete(task.id) }
}
function focusTask(task: Task, event: MouseEvent) {
  if (canFocus(task)) startFor(task.id, task.title, event.currentTarget as HTMLElement)
}

onMounted(load)
</script>
<template>
<div class="tasks-page">
  <div class="page-heading"><div><h1>学习任务</h1></div></div>
  <div class="tracker-tools">
    <button v-if="selectedGoal" class="back-link" @click="goalId=null"><el-icon><ArrowLeft/></el-icon> 返回目标</button>
    <div class="period-switch workbench-options" :style="{ '--choice': scope === 'today' ? 0 : 1 }"><button v-for="item in (['today','all'] as const)" :key="item" :aria-pressed="scope===item" @click="scope=item">{{ item==='today' ? '今天' : '全部日期' }}</button></div>
  </div>
  <div v-if="loading" class="panel empty-state">正在读取任务…</div>
  <section v-else class="tracker panel">
    <header><h2>{{ selectedGoal?.title || (scope==='today' ? '今日任务清单' : '全部任务清单') }}</h2><span class="count">{{ summary.done }}/{{ summary.total }} 已完成</span></header>
    <strong class="percent">{{ percentDisplay }}%</strong>
    <div class="tracker-bar" role="progressbar" :aria-valuenow="summary.done" :aria-valuemin="0" :aria-valuemax="summary.total" aria-label="小任务完成进度"><div class="tracker-bar-fill" :style="{ width: percentDisplay + '%' }"></div></div>
    <template v-if="selectedGoal">
      <article v-for="task in detail" :key="task.id" class="entry">
        <header>
          <h3>{{ task.title }}</h3>
          <div class="task-heading-actions">
            <small>{{ task.taskDate }} · 预计 {{ task.estimatedMinutes }} 分钟</small>
            <button v-if="canFocus(task)" type="button" class="task-focus" :aria-label="'专注计时 · '+task.title" title="专注计时" @click="focusTask(task, $event)"><TomatoIcon /></button>
          </div>
        </header>
        <label v-for="step in task.checklist" :key="step.key" class="step" :class="{done:step.done}">
          <span class="step-check" role="checkbox" :aria-checked="step.done" :aria-disabled="busyTask.has(task.id)" @click="check(task,step)">
            <svg viewBox="0 0 24 24" aria-hidden="true">
              <circle cx="12" cy="12" r="11" class="check-ring" />
              <path d="M6.5 12.8L9.8 16" class="check-mark check-mark-short" />
              <path d="M9.8 16L17.5 8.2" class="check-mark check-mark-long" />
            </svg>
          </span>
          <span>{{ step.text }}</span>
        </label>
        <div class="task-details">
          <button type="button" class="task-details-toggle" :aria-expanded="expandedTask.has(task.id)" @click="toggleDetails(task.id)"><el-icon class="task-details-chevron"><ArrowRight /></el-icon>任务详情</button>
          <div class="task-details-body" :class="{ open: expandedTask.has(task.id) }">
            <div class="task-details-inner">
              <p v-if="taskText(task.description||'').output">产出 · {{ taskText(task.description||'').output }}</p>
              <p>{{ task.stage }}</p>
              <div class="entry-actions"><button @click="editor=task">编辑任务</button></div>
            </div>
          </div>
        </div>
      </article>
    </template>
    <template v-else>
      <button v-for="g in shownGoals" :key="g.id" class="goal-entry" @click="goalId=g.id">
        <span><strong>{{ g.title }}</strong><small>{{ rows.filter(t=>t.goalId===g.id).map(t=>t.title).slice(0,3).join(' · ') || '今天没有安排任务' }}</small></span>
        <span class="goal-state"><template v-if="rows.some(t => t.goalId===g.id)">{{ completion(rows.filter(t => t.goalId===g.id)).percent }}% · {{ completion(rows.filter(t => t.goalId===g.id)).percent===100 ? '已完成' : '未完成' }}</template> <el-icon><ArrowRight/></el-icon></span>
      </button>
    </template>
    <div v-if="!(selectedGoal ? detail.length : shownGoals.length)" class="tracker-empty">
      {{ scope==='today' ? '今天没有安排任务' : '还没有学习任务' }}
      <button v-if="scope==='today' && tasks.length" class="back-link" @click="scope='all'">查看全部日期</button>
      <RouterLink v-else to="/plans">查看学习计划</RouterLink>
    </div>
  </section>
  <TaskEditor v-if="editor" :task="editor" @close="editor=null" @saved="t=>{replaceTask(t);editor=null}"/>
</div>
</template>
<style scoped>
.tracker-tools,.period-switch,.entry-actions,.back-link { display:flex;align-items:center;gap:8px }
.tracker-tools { max-width:1020px; margin:16px auto; justify-content:flex-end; flex-wrap:wrap }
.tracker-tools .back-link { margin-right:auto; }
.task-heading-actions { display:flex;align-items:center;gap:10px;flex-wrap:wrap }
.task-focus { display:grid;place-items:center;width:40px;height:40px;border:1px solid var(--line);border-radius:9px;background:var(--surface); }
.task-focus:hover { background:var(--surface-raised);border-color:var(--accent); }
.period-switch { padding:4px;background:#e6eef4;border-radius:12px }
.period-switch button,.entry-actions button,.back-link { border:0;background:transparent;color:#405771;border-radius:8px;padding:7px 14px }
.period-switch button[aria-pressed=true] { background:white;box-shadow:0 1px 5px #283f6021;color:#174b5c }
.tracker { max-width:1020px;margin-inline:auto;padding:clamp(18px,3.4vw,42px) }
.tracker header,.goal-entry { display:flex;align-items:center;justify-content:space-between;gap:14px }
.tracker h2 { font-size:clamp(21px,2vw,28px);line-height:1.3 }
.count { background:#e4f2fa;color:#365a73;border-radius:18px;padding:4px 12px;white-space:nowrap }
.percent { display:block;color:#197445;font-size:38px;letter-spacing:-.04em;margin:13px 0 8px }
.tracker-bar { display:block;width:100%;height:12px;border-radius:99px;overflow:hidden;background:#e9eeec;margin-bottom:20px }
.tracker-bar-fill { height:100%;border-radius:99px;background:#2d996c }
.goal-entry { width:100%;text-align:left;padding:19px 4px;border:0;border-top:1px solid #e2ebe8;background:white;color:#243b50 }
.goal-entry:hover { background:#f4faf8 } .goal-entry strong,.entry h3 { display:block;font-size:17px } .goal-entry small,.entry small,details { color:#54677c }
.goal-entry small { display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;margin-top:4px }
.goal-state { white-space:nowrap;color:#226342 } .entry { padding:18px 0;border-top:1px solid #dfe8e6 }
.step { display:flex;gap:12px;align-items:baseline;padding:8px 0;cursor:pointer;font-size:16px }
.step-check { flex:none;width:22px;height:22px;align-self:flex-start;margin:2px 0 0;cursor:pointer;border-radius:50%;-webkit-tap-highlight-color:transparent }
.step-check svg { width:100%;height:100%;display:block;overflow:visible }
.check-ring { fill:#fff;stroke:#a9bab4;stroke-width:1.6;transition:fill .18s ease,stroke .18s ease }
.check-mark { fill:none;stroke:#fff;stroke-width:3.2;stroke-linecap:round;stroke-linejoin:round }
.check-mark-short { stroke-dasharray:6;stroke-dashoffset:6;transition:stroke-dashoffset .14s ease-out }
.check-mark-long { stroke-dasharray:13;stroke-dashoffset:13;transition:stroke-dashoffset .2s cubic-bezier(.4,0,.2,1) .12s }
.step-check[aria-checked="true"] .check-ring { fill:#141414;stroke:#141414 }
.step-check[aria-checked="true"] .check-mark-short { stroke-dashoffset:0 }
.step-check[aria-checked="true"] .check-mark-long { stroke-dashoffset:0 }
.step-check:hover .check-ring { stroke:#8ba1a6 }
.step-check:focus-visible { outline:2px solid var(--accent);outline-offset:2px }
.step.done span { text-decoration:line-through;color:#687970 }
.task-details { margin-top:8px }
.task-details-toggle { display:inline-flex;align-items:center;gap:6px;border:0;background:none;color:#54677c;font-size:13px;padding:4px 0;cursor:pointer }
.task-details-toggle:hover { color:#243b50 }
.task-details-chevron { transition:transform .28s cubic-bezier(.3,.6,.3,1) }
.task-details-toggle[aria-expanded="true"] .task-details-chevron { transform:rotate(90deg) }
.task-details-body { display:grid;grid-template-rows:0fr;transition:grid-template-rows .3s cubic-bezier(.3,.6,.3,1) }
.task-details-body.open { grid-template-rows:1fr }
.task-details-inner { min-height:0;overflow:hidden }
.task-details-inner p { margin:6px 0;color:#54677c }
.entry-actions { margin-top:8px } .entry-actions button { background:#f0f6f5 }
.tracker-empty { padding:26px;text-align:center;color:#627389 }.tracker-empty a,.tracker-empty button {display:block;margin:6px auto;color:#276c87}
@media(max-width:620px){.entry header,.goal-entry{align-items:flex-start;flex-direction:column;gap:5px}.goal-state{font-size:13px}.tracker header h2{overflow-wrap:anywhere}.tracker .count{font-size:12px}}
</style>
