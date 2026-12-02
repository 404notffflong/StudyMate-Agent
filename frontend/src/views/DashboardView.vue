<script setup lang="ts">
import RoundCheck from '@/components/RoundCheck.vue'
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  Aim, ArrowRight, Bell, Calendar, ChatDotRound, CircleCheck, Clock, EditPen, List, Plus,
  Promotion, TrendCharts, Trophy,
} from '@element-plus/icons-vue'
import { api, errorText, type CustomModel, type Goal, type Overview, type Task } from '@/api'
import { useAuthStore } from '@/stores/auth'
import StudyMateAvatar from '@/components/StudyMateAvatar.vue'
import TomatoIcon from '@/components/TomatoIcon.vue'
import PomodoroTimer from '@/components/PomodoroTimer.vue'
import { usePomodoro } from '@/composables/usePomodoro'
import { localDateKey } from '@/format'

type RecordRow = { id: number; taskId: number; studyDate: string; durationMinutes: number; notes?: string }

const router = useRouter()
const auth = useAuthStore()
const overview = ref<Overview | null>(null)
const goals = ref<Goal[]>([])
const tasks = ref<Task[]>([])
const allTasks = ref<Task[]>([])
const records = ref<RecordRow[]>([])
const busy = ref(true)
const loadError = ref('')
const updating = ref<number | null>(null)
const askText = ref('')
const modelLabel = ref('正在检查模型…')
const today = new Date()
const todayStr = localDateKey(today)

const greeting = computed(() => {
  const hour = new Date().getHours()
  return hour < 11 ? '早上好' : hour < 18 ? '下午好' : '晚上好'
})
const weekday = new Intl.DateTimeFormat('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }).format(today)
const focusGoal = computed(() => goals.value.find((item) => item.status === 'ACTIVE') || goals.value[0])
const pendingTasks = computed(() => tasks.value.filter((item) => item.status === 'TODO' || item.status === 'IN_PROGRESS'))
const focusProgress = computed(() => overview.value?.todayTasks
  ? Math.round(overview.value.todayCompleted / overview.value.todayTasks * 100) : 0)
const displayedStats = ref({
  progress: 0, completed: 0, total: 0, weekMinutes: 0, completionRate: 0, streak: 0,
})

const heroTitle = computed(() => {
  if (tasks.value.length) return `今天有 ${tasks.value.length} 项任务`
  if (focusGoal.value) return `继续推进「${focusGoal.value.title}」`
  return '先为自己设定一个学习方向'
})

const statCards = computed(() => [
  { label: '今日任务', value: `${Math.round(displayedStats.value.completed)}/${Math.round(displayedStats.value.total)}`, icon: CircleCheck, tone: 'violet' },
  { label: '本周学习', value: hours(displayedStats.value.weekMinutes), unit: '小时', icon: Clock, tone: 'blue' },
  { label: '任务完成率', value: Math.round(displayedStats.value.completionRate), unit: '%', icon: TrendCharts, tone: 'mint' },
  { label: '连续打卡', value: Math.round(displayedStats.value.streak), unit: '天', icon: Trophy, tone: 'pink' },
])

const quickActions = [
  { label: '新建目标', icon: Plus, to: { path: '/goals', query: { action: 'create' } } },
  { label: '制定计划', icon: Calendar, to: '/plans' },
  { label: '记录学习', icon: EditPen, to: '/tasks' },
  { label: '问学习助手', icon: ChatDotRound, to: '/assistant' },
]

const weeklyBars = computed(() => {
  const rows = overview.value?.week || []
  const max = Math.max(60, ...rows.map((item) => item.minutes))
  return rows.map((item) => ({
    ...item,
    height: item.minutes ? Math.max(6, Math.round((item.minutes / max) * 100)) : 0,
    day: new Date(item.date + 'T00:00:00').toLocaleDateString('zh-CN', { weekday: 'short' }).replace('周', ''),
    isToday: item.date === todayStr,
  }))
})

const taskTitleMap = computed(() => {
  const map = new Map<number, string>()
  for (const task of allTasks.value) map.set(task.id, task.title)
  return map
})

const recentRecords = computed(() => records.value.slice(0, 6).map((record) => ({
  ...record,
  title: taskTitleMap.value.get(record.taskId) || '学习记录',
  when: new Date(record.studyDate + 'T00:00:00').toLocaleDateString('zh-CN', { month: 'numeric', day: 'numeric' }),
})))

const recordDaySet = computed(() => new Set(records.value.map((item) => item.studyDate)))

function streakDaysValue() {
  const dates = recordDaySet.value
  const cursor = new Date()
  if (!dates.has(localDateKey(cursor))) cursor.setDate(cursor.getDate() - 1)
  let count = 0
  while (dates.has(localDateKey(cursor))) {
    count += 1
    cursor.setDate(cursor.getDate() - 1)
  }
  return count
}
const streakDays = computed(streakDaysValue)

watch([
  focusProgress,
  () => overview.value?.todayCompleted ?? 0,
  () => overview.value?.todayTasks ?? 0,
  () => overview.value?.weekStudyMinutes ?? 0,
  () => overview.value?.completionRate ?? 0,
  streakDays,
], ([progress, completed, total, weekMinutes, completionRate, streak], _, onCleanup) => {
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    displayedStats.value = { progress, completed, total, weekMinutes, completionRate, streak }
    return
  }
  const previous = displayedStats.value
  const started = performance.now()
  let frame: number
  const animate = (now: number) => {
    const ratio = Math.min(1, Math.max(0, (now - started) / 650))
    const easing = 1 - (1 - ratio) ** 3
    const interpolate = (from: number, to: number) => from + (to - from) * easing
    displayedStats.value = {
      progress: interpolate(previous.progress, progress),
      completed: interpolate(previous.completed, completed),
      total: interpolate(previous.total, total),
      weekMinutes: interpolate(previous.weekMinutes, weekMinutes),
      completionRate: interpolate(previous.completionRate, completionRate),
      streak: interpolate(previous.streak, streak),
    }
    if (ratio < 1) frame = requestAnimationFrame(animate)
  }
  frame = requestAnimationFrame(animate)
  onCleanup(() => cancelAnimationFrame(frame))
})

const calendarCells = computed(() => {
  const year = today.getFullYear()
  const month = today.getMonth()
  const offset = (new Date(year, month, 1).getDay() + 6) % 7
  const daysInMonth = new Date(year, month + 1, 0).getDate()
  const cells: ({ day: number; date: string } | null)[] = Array(offset).fill(null)
  for (let day = 1; day <= daysInMonth; day += 1) {
    cells.push({ day, date: `${year}-${String(month + 1).padStart(2, '0')}-${String(day).padStart(2, '0')}` })
  }
  return cells
})

const goalTimeProgress = computed(() => {
  const goal = focusGoal.value
  if (!goal || !goal.startDate || !goal.deadline) return { pct: 0, daysLeft: null as number | null }
  const start = new Date(goal.startDate + 'T00:00:00').getTime()
  const end = new Date(goal.deadline + 'T00:00:00').getTime()
  if (end <= start) return { pct: 100, daysLeft: 0 }
  const pct = Math.min(100, Math.max(0, Math.round((Date.now() - start) / (end - start) * 100)))
  const daysLeft = Math.max(0, Math.ceil((end - Date.now()) / 86400000))
  return { pct, daysLeft }
})

const nextTask = computed(() => pendingTasks.value[0])

function hours(minutes: number) {
  const value = minutes / 60
  return Number.isInteger(value) ? String(value) : value.toFixed(1)
}

async function load() {
  busy.value = true
  loadError.value = ''
  try {
    const [stats, goalRows, taskRows, allTaskRows, recordRows] = await Promise.all([
      api.get('/statistics/overview'), api.get('/goals'), api.get('/tasks/today'),
      api.get('/tasks'), api.get('/study-records'),
    ])
    overview.value = stats.data
    goals.value = goalRows.data
    tasks.value = taskRows.data
    allTasks.value = allTaskRows.data
    records.value = recordRows.data
  } catch (error) {
    loadError.value = errorText(error)
  } finally {
    busy.value = false
  }
}

async function loadModelLabel() {
  try {
    const [settingRows, modelRows] = await Promise.all([api.get('/app/settings'), api.get('/app/models')])
    const setting = settingRows.data as { modelId: number | null; defaultModel?: CustomModel }
    if (setting.modelId) {
      const found = (modelRows.data as CustomModel[]).find((item) => item.id === setting.modelId && item.configured)
      modelLabel.value = found ? `${found.name} · ${found.model}`
        : setting.defaultModel?.configured ? `${setting.defaultModel.model}` : '需要配置自己的 API key'
    } else {
      modelLabel.value = setting.defaultModel?.configured ? `${setting.defaultModel.model}` : '需要配置自己的 API key'
    }
  } catch {
    modelLabel.value = '模型配置暂不可用'
  }
}

async function markDone(task: Task) {
  if (updating.value !== null) return
  updating.value = task.id
  try {
    await api.put('/tasks/' + task.id + '/status', {
      status: task.status === 'DONE' ? 'TODO' : 'DONE',
    })
    ElMessage.success(task.status === 'DONE' ? '任务已重新打开' : '完成记录已保存')
    await load()
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    updating.value = null
  }
}

function askAssistant(text?: string) {
  const value = (text ?? askText.value).trim()
  if (!value) return
  sessionStorage.setItem('studymate-pending-prompt', value)
  router.push('/assistant')
}

const { finishedSignal } = usePomodoro()
watch(finishedSignal, () => load())

onMounted(() => {
  load()
  loadModelLabel()
})
</script>

<template>
  <div class="dashboard-page">
    <header class="day-heading">
      <div>
        <p class="day-hello">{{ greeting }}，{{ auth.user?.username || '学习者' }}</p>
        <h1>今日学习</h1>
      </div>
      <time class="day-date" :datetime="todayStr"><el-icon><Calendar /></el-icon>{{ weekday }}</time>
    </header>

    <div class="day-lead">
      <section class="day-cover" aria-labelledby="day-plan-title">
        <div class="day-cover-copy">
          <span class="day-cover-label"><span></span>今日安排</span>
          <h2 id="day-plan-title">{{ loadError ? '学习数据暂时无法读取' : busy && !overview ? '正在读取学习安排' : heroTitle }}</h2>
          <p v-if="nextTask">下一项 · {{ nextTask.title }}</p>
          <p v-else-if="!busy">{{ tasks.length ? '今天没有待开始或进行中的任务。' : focusGoal ? '打开计划，看看接下来有哪些学习任务。' : '选一个想学会的主题，生成每天可以执行的安排。' }}</p>
          <div v-if="loadError" class="day-cover-actions" role="alert">
            <p>{{ loadError }}</p>
            <button class="secondary-button" type="button" @click="load">重试</button>
          </div>
          <div v-else class="day-cover-actions">
            <RouterLink class="day-cover-primary" :to="tasks.length ? '/tasks' : focusGoal ? '/plans' : '/goals'">
              {{ tasks.length ? '查看今日任务' : focusGoal ? '查看学习计划' : '创建学习目标' }} <el-icon><ArrowRight /></el-icon>
            </RouterLink>
            <RouterLink v-if="tasks.length" class="day-cover-secondary" to="/plans">学习计划</RouterLink>
          </div>
        </div>
        <div class="day-progress" :style="{ '--done': displayedStats.progress + '%' }" role="img"
             :aria-label="'今日已完成 ' + (overview?.todayCompleted ?? 0) + ' 项，共 ' + (overview?.todayTasks ?? 0) + ' 项'">
          <div class="day-progress-face">
            <strong>{{ Math.round(displayedStats.progress) }}<small>%</small></strong>
            <span>今日完成度</span>
          </div>
        </div>
      </section>

      <section class="day-surface day-timer" aria-labelledby="day-timer-title">
        <header class="day-block-head">
          <span class="day-icon day-icon-teal"><TomatoIcon /></span>
          <div><h2 id="day-timer-title">番茄钟</h2><span>为一项任务留出专注时间</span></div>
        </header>
        <PomodoroTimer compact :tasks="tasks" :goals="goals" />
      </section>
    </div>

    <section class="day-metrics day-surface" aria-label="学习统计">
      <div v-for="card in statCards" :key="card.label" class="day-metric">
        <span class="day-icon" :class="'metric-' + card.tone"><el-icon><component :is="card.icon" /></el-icon></span>
        <div><span>{{ card.label }}</span><strong>{{ !overview ? '—' : card.value }}<small v-if="card.unit && overview">{{ card.unit }}</small></strong></div>
      </div>
    </section>

    <nav class="day-shortcuts" aria-label="快捷操作">
      <RouterLink v-for="action in quickActions" :key="action.label" :to="action.to">
        <el-icon><component :is="action.icon" /></el-icon><span>{{ action.label }}</span><el-icon class="shortcut-arrow"><ArrowRight /></el-icon>
      </RouterLink>
    </nav>

    <div class="day-columns">
      <div class="day-column">
        <section class="day-surface day-section">
          <header class="day-section-head">
            <div><h2>今天的任务</h2></div>
            <RouterLink class="day-link" to="/tasks">全部任务 <el-icon><ArrowRight /></el-icon></RouterLink>
          </header>
          <div v-if="busy && !overview" class="day-empty">正在读取今天的任务…</div>
          <div v-else-if="tasks.length" class="day-task-list">
            <div v-for="task in tasks.slice(0, 5)" :key="task.id" class="day-task" :class="{ 'task-done': task.status === 'DONE' }">
              <RoundCheck :aria-label="'完成任务：' + task.title" :checked="task.status === 'DONE'" :disabled="updating !== null" @click="markDone(task)" />
              <div class="day-task-copy"><strong>{{ task.title }}</strong><span>{{ goals.find(g => g.id === task.goalId)?.title || task.stage || '学习任务' }}</span></div>
            </div>
            <RouterLink v-if="tasks.length > 5" class="day-link day-extra" to="/tasks">查看剩余 {{ tasks.length - 5 }} 项 <el-icon><ArrowRight /></el-icon></RouterLink>
          </div>
          <div v-else class="day-empty">
            <span class="day-icon"><el-icon><List /></el-icon></span>
            <div><strong>今天还没有任务</strong><p>生成学习计划后，当天的任务会出现在这里。</p></div>
            <RouterLink class="day-link" :to="focusGoal ? '/plans' : '/goals'">{{ focusGoal ? '查看计划' : '添加目标' }} <el-icon><ArrowRight /></el-icon></RouterLink>
          </div>
        </section>

        <section class="day-surface day-section week-panel">
          <header class="day-section-head">
            <div><h2>本周学习节奏</h2><span>按日期汇总已登记的时长</span></div>
            <strong>{{ hours(overview?.weekStudyMinutes || 0) }} <small>小时</small></strong>
          </header>
          <div v-if="weeklyBars.length" class="day-chart" aria-label="本周每日学习时长">
            <div v-for="day in weeklyBars" :key="day.date" class="day-chart-col" :class="{ current: day.isToday }" :title="day.date + ' · ' + day.minutes + ' 分钟'">
              <div class="day-chart-track"><span :style="{ height: day.height + '%' }"></span><b v-if="day.minutes" :style="{ bottom: day.height + '%' }">{{ day.minutes }}</b></div>
              <span>周{{ day.day }}</span>
            </div>
          </div>
          <div v-else class="day-empty">{{ busy ? '正在读取学习记录…' : '暂无学习记录' }}</div>
        </section>

        <section class="day-surface day-section">
          <header class="day-section-head"><div><h2>最近学习记录</h2></div><RouterLink class="day-link" to="/tasks">记录学习 <el-icon><ArrowRight /></el-icon></RouterLink></header>
          <div v-if="recentRecords.length" class="day-task-list">
            <div v-for="record in recentRecords" :key="record.id" class="day-task">
              <span class="day-record-date">{{ record.when }}</span>
              <div class="day-task-copy"><strong>{{ record.title }}</strong><span>{{ record.notes || '学习记录' }}</span></div>
              <span class="day-task-time">{{ record.durationMinutes }} 分钟</span>
            </div>
          </div>
          <div v-else class="day-empty">登记一次实际用时后，这里就能看到你的学习记录。</div>
        </section>
      </div>

      <aside class="day-column">
        <section class="day-surface day-section day-goal">
          <header class="day-section-head"><div><h2>当前目标</h2></div><span class="day-status">{{ focusGoal ? '进行中' : '待设置' }}</span></header>
          <template v-if="focusGoal">
            <strong class="day-goal-name">{{ focusGoal.title }}</strong>
            <div class="day-goal-facts">
              <span><el-icon><Clock /></el-icon>每天 {{ focusGoal.dailyMinutes }} 分钟</span>
              <span v-if="goalTimeProgress.daysLeft !== null">剩余 {{ goalTimeProgress.daysLeft }} 天</span>
            </div>
            <div class="day-goal-track" role="progressbar" aria-label="目标时间进度" :aria-valuenow="goalTimeProgress.pct"><span :style="{ width: goalTimeProgress.pct + '%' }"></span></div>
            <RouterLink class="day-link" to="/plans">查看学习计划 <el-icon><ArrowRight /></el-icon></RouterLink>
          </template>
          <div v-else class="day-empty"><div><strong>为下一阶段设个目标</strong><p>从学习内容、截止时间和每天能投入的时间开始。</p></div><RouterLink class="day-link" to="/goals">去设置 <el-icon><ArrowRight /></el-icon></RouterLink></div>
        </section>

        <section class="day-surface day-section day-assistant">
          <header class="day-block-head">
            <StudyMateAvatar :size="36" />
            <div><h2>学习助手</h2><span class="day-model" :title="modelLabel">{{ modelLabel }}</span></div>
          </header>
          <div class="day-prompts">
            <button type="button" @click="askAssistant('帮我把今天的学习安排得更轻松一些')">今天的安排</button>
            <button type="button" @click="askAssistant('结合我的进度，给我一个本周复盘')">本周复盘</button>
            <button type="button" @click="askAssistant('如果任务延期了，计划会怎么调整？')">计划调整</button>
          </div>
          <form class="day-ask" @submit.prevent="askAssistant()">
            <input v-model="askText" maxlength="200" aria-label="给学习助手的问题" placeholder="问问学习上的事…" />
            <button type="submit" :disabled="!askText.trim()" aria-label="去助手提问"><el-icon><Promotion /></el-icon></button>
          </form>
        </section>

        <section class="day-surface day-section">
          <header class="day-section-head"><div><h2>学习日历</h2><span>圆点代表当天有学习记录</span></div><span class="day-status">{{ today.getMonth() + 1 }} 月</span></header>
          <div class="day-calendar">
            <span v-for="wd in ['一', '二', '三', '四', '五', '六', '日']" :key="wd" class="day-calendar-week">{{ wd }}</span>
            <template v-for="(cell, index) in calendarCells" :key="index">
              <span v-if="!cell"></span>
              <span v-else class="day-calendar-cell" :class="{ current: cell.date === todayStr }" :title="cell.date + (recordDaySet.has(cell.date) ? ' · 有学习记录' : '')">
                {{ cell.day }}<i v-if="recordDaySet.has(cell.date)"></i>
              </span>
            </template>
          </div>
        </section>

        <section class="day-surface day-section">
          <header class="day-section-head"><div><h2>重要提醒</h2></div><RouterLink class="day-link" to="/settings">提醒设置 <el-icon><ArrowRight /></el-icon></RouterLink></header>
          <div v-if="focusGoal && goalTimeProgress.daysLeft !== null" class="day-reminder"><el-icon><Bell /></el-icon><span>「{{ focusGoal.title }}」还剩 {{ goalTimeProgress.daysLeft }} 天</span></div>
          <div v-if="nextTask" class="day-reminder"><el-icon><Clock /></el-icon><span>下一步：{{ nextTask.title }}</span></div>
          <div v-if="!focusGoal && !nextTask" class="day-empty">当前没有待处理的提醒。</div>
        </section>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.dashboard-page { font-variant-numeric: tabular-nums; }
.day-heading { display: flex; align-items: flex-end; justify-content: space-between; gap: 18px; margin-bottom: 20px; }
#app .day-heading .day-hello { margin: 0 0 4px; color: var(--text-secondary) !important; font-size: 14px !important; }
#app .day-heading h1 { margin: 0; font-size: clamp(28px,2.9vw,38px) !important; line-height: 1.2; letter-spacing: -.035em; }
.day-date { display: inline-flex; align-items: center; gap: 7px; color: var(--text-secondary); font-size: 13px; }
.day-lead, .day-columns { display: grid; grid-template-columns: minmax(0,1.8fr) minmax(295px,1fr); gap: 18px; }
.day-cover, .day-surface { min-width: 0; border-radius: 17px; }
.day-cover {
  position: relative; isolation: isolate; overflow: clip; min-height: 228px; display: grid;
  grid-template-columns: minmax(0,1fr) auto; align-items: center; gap: 17px;
  padding: clamp(20px,3vw,34px); color: #25475b;
  background: #fff;
  border: 1px solid var(--workspace-edge);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, .95), var(--workspace-depth);
}
.day-cover-label { display: flex; align-items: center; gap: 8px; color: #476b79; font-size: 13px; font-weight: 550; }
.day-cover-label span { width: 16px; height: 2px; background: #7a8797; }
#app .day-cover h2 { margin: 12px 0 7px; color: #25475b; font-size: clamp(22px,2.15vw,32px) !important; line-height: 1.32; overflow-wrap: anywhere; }
#app .day-cover p { margin: 0; color: #476879 !important; font-size: 13px !important; overflow-wrap: anywhere; }
.day-cover-actions { display: flex; flex-wrap: wrap; gap: 9px; margin-top: 17px; }
.day-cover-primary, .day-cover-secondary { display: inline-flex; min-height: 40px; align-items: center; gap: 7px; padding: 0 12px; border-radius: 8px; font-size: 13px; font-weight: 600; }
.day-cover-primary { color: #fff; background: #23262c; }
.day-cover-primary:is(:hover,:focus-visible) { background: #414650; }
.day-cover-secondary { color: #283544; background: #f2f4f7; }
.day-cover-secondary:is(:hover,:focus-visible) { background: #e6e9ee; }
.day-progress { display: grid; place-items: center; aspect-ratio: 1; width: clamp(92px,10vw,134px); border-radius: 50%; padding: 6px; background: conic-gradient(#526884 var(--done), #edf0f4 0); box-shadow: 0 0 0 1px var(--workspace-edge), 0 6px 14px -8px rgba(16,42,80,.25); }
.day-progress-face { display: grid; place-content: center; text-align: center; width: 100%; height: 100%; border-radius: 50%; background: #fff; }
@media (prefers-reduced-motion:no-preference) {
  .day-cover-actions a { transition:background-color .16s ease, translate .16s ease; }
  .day-cover-actions a:active { translate:0 1px; }
}
.day-progress-face strong { font-size: clamp(25px,3vw,37px); line-height: 1; font-weight: 600; }
#app .day-progress-face small { color: #536b7a !important; font-size: 13px !important; }
.day-progress-face span { margin-top: 6px; color: #496575; font-size: 11px; }
.day-surface { background: var(--surface); border: 1px solid var(--workspace-edge); box-shadow: inset 0 1px 0 rgba(255, 255, 255, .85), var(--workspace-depth); }
.day-timer { padding: 16px 18px 11px; }
.day-block-head { display: flex; gap: 10px; align-items: center; }
.day-block-head > div { min-width: 0; }
#app .day-block-head h2, #app .day-section-head h2 { margin: 0; color: var(--ink); font-size: 16px !important; line-height: 1.3; }
.day-block-head div > span, .day-section-head div > span { display: block; margin-top: 3px; color: var(--text-secondary); font-size: 12px; }
.day-timer :deep(.pomodoro) { padding-inline: 0 !important; }
.day-icon { width: 37px; height: 37px; flex: 0 0 auto; display: grid; place-items: center; border-radius: 10px; color: #3059ad; background: #e7effd; border: 1px solid rgba(48, 89, 173, .22); box-shadow: inset 0 1px 0 rgba(255, 255, 255, .75), 0 1px 2px rgba(48, 89, 173, .08); }
.day-icon-teal, .metric-mint { color: #126c61; background: #dff3ed; }
.metric-violet { color: #6452a5; background: #eeeafb; }
.metric-pink { color: #8b582a; background: #fff1dd; }
:global(html[data-theme='dark']) .day-icon { color: #adc9fa; background: #233a5b; }

.day-metrics { display: grid; grid-template-columns: repeat(4,minmax(0,1fr)); margin-top: 18px; overflow: clip; }
.day-metric { display: flex; align-items: center; gap: 11px; min-width: 0; padding: 14px 16px; }
.day-metric + .day-metric { border-left: 1px solid var(--line); }
.day-metric div > span { display: block; color: var(--text-secondary); font-size: 12px; }
.day-metric strong { display: block; color: var(--ink); font-size: clamp(20px,2.3vw,27px); font-weight: 600; line-height: 1.18; white-space: nowrap; }
#app .day-metric small { margin-left: 5px; font-size: 11px !important; }
.day-shortcuts { display: flex; flex-wrap: wrap; gap: 8px; margin: 14px 0 19px; }
.day-shortcuts a { display: flex; align-items: center; gap: 6px; min-height: 38px; padding: 0 11px; border: 1px solid var(--line); border-radius: 8px; color: var(--text-secondary); background: var(--surface); font-size: 13px; box-shadow: inset 0 1px 0 rgba(255,255,255,.7); transition: border-color .16s ease, color .16s ease, box-shadow .16s ease, transform .16s ease; }
.day-shortcuts a:hover { border-color: var(--accent); color: var(--accent-strong); box-shadow: 0 4px 10px -4px rgba(16,42,80,.22); transform: translateY(-1px); }
.day-shortcuts a > .el-icon:first-child { color: var(--accent); }
.shortcut-arrow { margin-left: 3px; font-size: 12px; }
.day-column { display: grid; align-content: start; gap: 16px; min-width: 0; }
.day-section { padding: 17px 19px; }
.day-section-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 12px; }
.day-section-head > strong { color: var(--accent-strong); font-size: 19px; white-space: nowrap; font-weight: 600; }
.day-link { display: inline-flex; align-items: center; gap: 3px; color: var(--accent-strong); font-size: 13px; white-space: nowrap; }
.day-link:hover { text-decoration: underline; text-underline-offset: 3px; }
.day-empty { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; padding: 14px 0; color: var(--text-secondary); font-size: 13px; }
.day-empty strong { color: var(--ink); font-weight: 600; }
#app .day-empty p { margin: 2px 0 0; font-size: 13px !important; }
.day-task { display: flex; align-items: center; gap: 10px; padding: 11px 8px; margin: 0 -8px; border-top: 1px solid var(--line); border-radius: 8px; transition: background-color .15s ease; }
.day-task:hover { background: var(--surface-raised); }
.day-task-copy { flex: 1; min-width: 0; }
.day-task-copy strong, .day-task-copy span { display: block; overflow-wrap: anywhere; }
.day-task-copy strong { color: var(--ink); font-size: 14px; font-weight: 550; }
.day-task-copy span, .day-task-time, .day-record-date { color: var(--text-secondary); font-size: 12px; }
.task-done .day-task-copy strong { color: var(--muted); text-decoration: line-through; }
.day-task-time { display: flex; align-items: center; gap: 3px; white-space: nowrap; }
.day-extra { padding-top: 7px; }
.day-chart { display: grid; grid-template-columns: repeat(7,minmax(0,1fr)); gap: 9px; padding-top: 10px; }
.day-chart-col { display: grid; grid-template-rows: 105px auto; gap: 7px; justify-items: center; color: var(--text-secondary); font-size: 12px; }
.day-chart-track { position: relative; display: flex; align-items: flex-end; width: min(39px, 100%); border-radius: 6px; background: var(--surface-soft); }
.day-chart-track span { display: block; width: 100%; border-radius: 5px; background: #89adea; }
.day-chart-track b { position: absolute; inset-inline: 0; margin-bottom: 2px; text-align: center; color: var(--ink); font-size: 11px; font-weight: 500; }
.day-chart-col.current { color: var(--accent-strong); font-weight: 600; }
.day-chart-col.current .day-chart-track span { background: linear-gradient(#79d8d0,#426fd1); }
.day-status { padding: 3px 7px; border-radius: 5px; color: var(--text-secondary); background: var(--surface-soft); font-size: 12px; }
.day-goal-name { display: block; margin-block: 4px 6px; overflow-wrap: anywhere; }
.day-goal-facts, .day-reminder { display: flex; align-items: center; gap: 8px; color: var(--text-secondary); font-size: 13px; }
.day-goal-facts { justify-content: space-between; flex-wrap: wrap; }
.day-goal-facts span { display: inline-flex; align-items: center; gap: 4px; }
.day-goal-track { height: 6px; margin: 11px 0; overflow: hidden; border-radius: 6px; background: var(--surface-soft); }
.day-goal-track span { display: block; height: 100%; border-radius: inherit; background: #6089db; }
.day-assistant { background: radial-gradient(ellipse at 95% 0, color-mix(in srgb,var(--accent-soft),transparent 12%), transparent 70%),var(--surface); }
.day-model { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.day-prompts { display: flex; flex-wrap: wrap; gap: 6px; margin: 13px 0; }
.day-prompts button { min-height: 31px; padding-inline: 8px; border: 1px solid var(--line); border-radius: 7px; color: var(--text-secondary); background: var(--surface); font-size: 12px; }
.day-prompts button:hover { color: var(--accent-strong); border-color: var(--accent); }
.day-ask { display: flex; align-items: center; gap: 7px; }
#app .day-ask input { width: 100%; min-width: 0; height: 38px; padding: 0 9px; border: 1px solid var(--line); border-radius: 8px; background: var(--surface); color: var(--ink); }
.day-ask button { width: 37px; height: 37px; display: grid; place-items: center; border: 0; border-radius: 8px; color: #fff; background: #2f59ac; }
.day-ask button:disabled { opacity: .55; cursor: not-allowed; }
.day-calendar { display: grid; grid-template-columns: repeat(7,minmax(0,1fr)); gap: 3px; text-align: center; color: var(--text-secondary); font-size: 12px; }
.day-calendar-week { padding-bottom: 4px; }
.day-calendar-cell { position: relative; display: grid; place-items: center; min-height: 29px; border-radius: 6px; }
.day-calendar-cell.current { color: var(--accent-strong); background: var(--accent-soft); font-weight: 600; }
.day-calendar-cell i { position: absolute; inset: auto auto 2px; width: 4px; height: 4px; border-radius: 50%; background: var(--accent); }
.day-reminder { padding-block: 8px; border-top: 1px solid var(--line); overflow-wrap: anywhere; }
.day-reminder .el-icon { flex: 0 0 auto; color: var(--accent); }

@media (max-width: 1110px) and (min-width: 761px) { .day-lead, .day-columns { grid-template-columns: minmax(0,1.35fr) minmax(240px,1fr); gap: 13px; } .day-progress { width: 78px; } .day-metric { padding-inline: 9px; gap: 7px; } .day-metric .day-icon { width: 30px; height: 30px; } }
@media (max-width: 950px) { .day-lead, .day-columns { grid-template-columns: minmax(0,1fr); } }
@media (max-width: 540px) {
  .day-heading { align-items: flex-start; flex-direction: column; gap: 6px; margin-bottom: 14px; }
  .day-cover { min-height: 190px; grid-template-columns: minmax(0,1fr) 76px; gap: 8px; padding: 15px; }
  .day-progress { width: 76px; padding: 4px; }
  .day-progress-face span { font-size: 10px; }
  .day-metrics { grid-template-columns: repeat(2,minmax(0,1fr)); }
  .day-metric { padding: 10px; }
  .day-metric:nth-child(odd) { border-left: 0; }
  .day-metric:nth-child(n+3) { border-top: 1px solid var(--line); }
  .day-section { padding-inline: 13px; }
}
</style>
