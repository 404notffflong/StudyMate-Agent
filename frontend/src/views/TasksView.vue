<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowRight, EditPen } from '@element-plus/icons-vue'
import { api, errorText, type Goal, type Task } from '@/api'
import { localDateKey, taskText } from '@/format'
import { completion } from '@/checklist'
import TaskEditor from '@/components/TaskEditor.vue'
import RoundCheck from '@/components/RoundCheck.vue'
import TomatoIcon from '@/components/TomatoIcon.vue'
import { usePomodoro } from '@/composables/usePomodoro'

const tasks = ref<Task[]>([])
const goals = ref<Goal[]>([])
const loading = ref(true)
const scope = ref<'today'|'all'>('today')
const editor = ref<Task|null>(null)
type Step = Task['checklist'][number]
const stepEditor = ref<{ taskId: number; key: string; text: string; pomodoroMinutes: number } | null>(null)
const savingStep = ref(false)
const busyTask = reactive(new Set<number>())
const expandedTask = reactive(new Set<number>())
function toggleDetails(taskId: number) {
  if (expandedTask.has(taskId)) expandedTask.delete(taskId)
  else expandedTask.add(taskId)
}
const { state, finishedSignal, startFor, setDefaultTask } = usePomodoro()
watch(finishedSignal, load)
const date = localDateKey()
const rows = computed(() => tasks.value.filter(t => scope.value === 'all' || t.taskDate === date))
const taskGroups = computed(() => {
  const groups = new Map<number, Task[]>()
  for (const task of rows.value) {
    const group = groups.get(task.goalId)
    if (group) group.push(task)
    else groups.set(task.goalId, [task])
  }
  const titles = new Map(goals.value.map(goal => [goal.id, goal.title]))
  return Array.from(groups, ([id, tasks]) => ({ id, title: titles.get(id) || '学习目标 ' + id, tasks }))
})
const summary = computed(() => completion(rows.value))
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

let loadRequest = 0
async function load() {
  const request = ++loadRequest
  try {
    const [t,g] = await Promise.all([api.get('/tasks'),api.get('/goals')])
    if (request !== loadRequest) return
    tasks.value = t.data
    setDefaultTask(tasks.value)
    goals.value = g.data
  } catch (e) { if (request === loadRequest) ElMessage.error(errorText(e)) }
  finally { if (request === loadRequest) loading.value = false }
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
function focusStep(task: Task, step: Step, event: MouseEvent) {
  startFor(task.id, step.text, event.currentTarget as HTMLElement, step)
}

function editStep(task: Task, step: Step) {
  stepEditor.value = { taskId: task.id, key: step.key, text: step.text, pomodoroMinutes: step.pomodoroMinutes ?? state.value.focusMin }
}

async function saveStep() {
  const draft = stepEditor.value
  if (!draft || savingStep.value || busyTask.has(draft.taskId) || !draft.text.trim()) return
  savingStep.value = true
  busyTask.add(draft.taskId)
  try {
    const { data } = await api.put<Task>(`/tasks/${draft.taskId}/checklist/${encodeURIComponent(draft.key)}`, {
      text: draft.text.trim(), pomodoroMinutes: draft.pomodoroMinutes,
    })
    replaceTask(data)
    stepEditor.value = null
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { savingStep.value = false; busyTask.delete(draft.taskId) }
}

onMounted(load)
</script>
<template>
<div class="tasks-page">
  <div class="page-heading"><div><h1>学习任务</h1></div></div>
  <div class="tracker-tools">
    <div class="period-switch workbench-options" :style="{ '--choice': scope === 'today' ? 0 : 1 }"><button v-for="item in (['today','all'] as const)" :key="item" :aria-pressed="scope===item" @click="scope=item">{{ item==='today' ? '今天' : '全部日期' }}</button></div>
  </div>
  <div v-if="loading" class="panel empty-state">正在读取任务…</div>
  <section v-else class="tracker panel">
    <header><h2>{{ scope==='today' ? '今日任务清单' : '全部任务清单' }}</h2><span class="count">{{ summary.done }}/{{ summary.total }} 已完成</span></header>
    <strong class="percent">{{ percentDisplay }}%</strong>
    <div class="tracker-bar" role="progressbar" :aria-valuenow="summary.percent" aria-label="小任务完成进度"><div class="tracker-bar-fill" :style="{ width: percentDisplay + '%' }"></div></div>
    <section v-for="group in taskGroups" :key="group.id" class="task-group" :aria-labelledby="'task-goal-' + group.id">
      <h3 :id="'task-goal-' + group.id">{{ group.title }}</h3>
      <article v-for="task in group.tasks" :key="task.id" class="entry">
        <header>
          <h4>{{ task.title }}</h4>
          <small>{{ task.taskDate }}</small>
        </header>
        <div v-for="step in task.checklist" :key="step.key" class="step" :class="{done:step.done}">
          <RoundCheck :aria-label="step.text" :checked="step.done" :disabled="busyTask.has(task.id)" @click="check(task,step)" />
          <span class="step-text">{{ step.text }}</span>
          <div class="step-actions">
            <button type="button" class="step-action task-focus" :aria-label="'专注计时 · '+step.text" title="专注计时"
              :disabled="task.status==='SKIPPED' || busyTask.has(task.id)" @click="focusStep(task, step, $event)"><TomatoIcon /></button>
            <button type="button" class="step-action" :aria-label="'编辑 · '+step.text" title="编辑小任务"
              :disabled="busyTask.has(task.id)" @click="editStep(task, step)"><el-icon><EditPen /></el-icon></button>
          </div>
        </div>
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
    </section>
    <div v-if="!rows.length" class="tracker-empty">
      {{ scope==='today' ? '今天没有安排任务' : '还没有学习任务' }}
      <button v-if="scope==='today' && tasks.length" class="back-link" @click="scope='all'">查看全部日期</button>
      <RouterLink v-else to="/plans">查看学习计划</RouterLink>
    </div>
  </section>
  <TaskEditor v-if="editor" :task="editor" @close="editor=null" @saved="t=>{replaceTask(t);editor=null}"/>
  <el-dialog v-if="stepEditor" :model-value="true" title="编辑小任务" append-to-body width="min(420px, calc(100vw - 24px))"
    :close-on-click-modal="false" :show-close="!savingStep" :close-on-press-escape="!savingStep"
    @update:model-value="(value: boolean) => { if (!value) stepEditor = null }">
    <form class="step-editor" @submit.prevent="saveStep">
      <label>任务名称<input v-model="stepEditor.text" required maxlength="2000" :disabled="savingStep" /></label>
      <label>番茄钟时长（分钟）<input v-model.number="stepEditor.pomodoroMinutes" type="number" min="1" max="120" step="1" required :disabled="savingStep" /></label>
      <div class="step-editor-actions">
        <button type="button" class="secondary-button" :disabled="savingStep" @click="stepEditor=null">取消</button>
        <button type="submit" class="primary-button" :disabled="savingStep || !stepEditor.text.trim()">保存</button>
      </div>
    </form>
  </el-dialog>
</div>
</template>
<style scoped>
.tracker-tools,.period-switch,.entry-actions,.back-link { display:flex;align-items:center;gap:8px }
.tracker-tools { max-width:1020px; margin:16px auto; justify-content:flex-end; flex-wrap:wrap }
.step-actions,.step-editor-actions { display:flex;align-items:center;gap:6px }
.step-action { display:grid;place-items:center;width:34px;height:34px;padding:0;border:1px solid var(--line);border-radius:8px;background:var(--surface);color:var(--text-secondary) }
.step-action:hover:not(:disabled) { background:var(--surface-raised);border-color:var(--accent);color:var(--accent-strong) }
.step-editor,.step-editor label { display:grid;gap:7px }
.step-editor { gap:14px }
.step-editor input { width:100% }
.step-editor-actions { justify-content:flex-end }
.period-switch { padding:4px;background:#e6eef4;border-radius:12px }
.period-switch button,.entry-actions button,.back-link { border:0;background:transparent;color:#405771;border-radius:8px;padding:7px 14px }
.period-switch button[aria-pressed=true] { background:white;box-shadow:0 1px 5px #283f6021;color:#174b5c }
.tracker { max-width:1020px;margin-inline:auto;padding:clamp(18px,3.4vw,42px) }
.tracker header { display:flex;align-items:center;justify-content:space-between;gap:14px }
.tracker h2 { font-size:clamp(21px,2vw,28px);line-height:1.3 }
.count { background:#e4f2fa;color:#365a73;border-radius:18px;padding:4px 12px;white-space:nowrap }
.percent { display:block;color:#197445;font-size:38px;letter-spacing:-.04em;margin:13px 0 8px }
.tracker-bar { display:block;width:100%;height:12px;border-radius:99px;overflow:hidden;background:#e9eeec;margin-bottom:20px }
.tracker-bar-fill { height:100%;border-radius:99px;background:#2d996c }
.task-group { border-top:1px solid var(--line); }
.task-group > h3 { margin:16px 0 4px;color:var(--ink);font-size:18px;overflow-wrap:anywhere; }
.entry { padding:10px 0 14px; }
.entry + .entry { border-top:1px solid var(--line); }
.entry h4 { margin:0;color:var(--ink);font-size:16px;overflow-wrap:anywhere; }
.entry small { color:var(--text-secondary); }
.step { display:flex;gap:12px;align-items:center;padding:4px 0;font-size:15px }
.step-text { flex:1;min-width:0;overflow-wrap:anywhere }
.step.done .step-text { text-decoration:line-through;color:#687970 }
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
@media(max-width:620px){.entry header{align-items:flex-start;flex-direction:column;gap:5px}.tracker header h2{overflow-wrap:anywhere}.tracker .count{font-size:12px}}
</style>
