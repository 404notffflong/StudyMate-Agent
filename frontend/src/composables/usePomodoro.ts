import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api, errorText } from '@/api'
import { localDateKey as today } from '@/format'

type Mode = 'focus' | 'break'
export type PomodoroState = {
  focusMin: number
  breakMin: number
  mode: Mode
  remaining: number
  running: boolean
  endsAt: number | null
  taskId: number | null
  taskTitle: string
  day: string
  count: number
  minutes: number
}

const KEY = 'studymate-pomodoro'
let storageKey = ''
const defaults = (): PomodoroState => ({
  focusMin: 25, breakMin: 5, mode: 'focus', remaining: 25 * 60,
  running: false, endsAt: null, taskId: null, taskTitle: '',
  day: today(), count: 0, minutes: 0,
})
const clamp = (value: number, min: number, max: number) => {
  const n = Number(value)
  return Number.isFinite(n) ? Math.min(max, Math.max(min, Math.round(n))) : min
}

function restore(): PomodoroState {
  let parsed: Partial<PomodoroState> = {}
  try {
    parsed = JSON.parse((storageKey && localStorage.getItem(storageKey)) || '{}') || {}
  } catch {
    return defaults()
  }
  const base = defaults()
  const num = (value: unknown, fallback: number) => Number.isFinite(value) ? Number(value) : fallback
  const saved: PomodoroState = {
    ...base,
    focusMin: clamp(num(parsed.focusMin, base.focusMin), 1, 120),
    breakMin: clamp(num(parsed.breakMin, base.breakMin), 1, 60),
    mode: parsed.mode === 'break' ? 'break' : 'focus',
    remaining: Math.max(0, Math.round(num(parsed.remaining, base.remaining))),
    running: parsed.running === true,
    endsAt: typeof parsed.endsAt === 'number' ? parsed.endsAt : null,
    taskId: typeof parsed.taskId === 'number' ? parsed.taskId : null,
    taskTitle: typeof parsed.taskTitle === 'string' ? parsed.taskTitle : '',
    day: typeof parsed.day === 'string' ? parsed.day : base.day,
    count: Math.max(0, Math.round(num(parsed.count, 0))),
    minutes: Math.max(0, Math.round(num(parsed.minutes, 0))),
  }
  if (saved.day !== today()) { saved.day = today(); saved.count = 0; saved.minutes = 0 }
  if (saved.running && saved.endsAt) {
    saved.remaining = Math.max(0, Math.round((saved.endsAt - Date.now()) / 1000))
    saved.running = false
    saved.endsAt = null
  }
  if (saved.remaining <= 0) saved.remaining = (saved.mode === 'focus' ? saved.focusMin : saved.breakMin) * 60
  return saved
}

// 模块级单例：多个页面/多个组件实例共享同一个计时器，避免重复写学习记录
const state = ref<PomodoroState>(restore())
const finishedSignal = ref(0)
const fullScreen = ref(false)
const focusOrigin = ref<DOMRect>()
const total = computed(() => (state.value.mode === 'focus' ? state.value.focusMin : state.value.breakMin) * 60)
const progress = computed(() => total.value ? Math.round((1 - state.value.remaining / total.value) * 100) : 0)
const clock = computed(() => {
  const value = Math.max(0, state.value.remaining)
  return `${String(Math.floor(value / 60)).padStart(2, '0')}:${String(value % 60).padStart(2, '0')}`
})

let timer: number | undefined
let audio: AudioContext | undefined
function persist() {
  try { if (storageKey) localStorage.setItem(storageKey, JSON.stringify(state.value)) } catch { /* 存储不可用时仅内存计时 */ }
}
function connect(userId: number | undefined) {
  const key = userId == null ? '' : KEY + ':' + userId
  if (key === storageKey) return
  clearTimer()
  storageKey = key
  state.value = restore()
  fullScreen.value = false
}
function tick() {
  const s = state.value
  if (!s.running || !s.endsAt) return
  s.remaining = Math.max(0, Math.ceil((s.endsAt - Date.now()) / 1000))
  if (s.remaining <= 0) void complete()
  else persist()
}
function ensureTimer() {
  if (timer === undefined) timer = window.setInterval(tick, 1000)
}
function clearTimer() {
  if (timer !== undefined) { window.clearInterval(timer); timer = undefined }
}
function start() {
  const s = state.value
  if (s.running) return
  try {
    if (window.AudioContext) {
      audio ??= new AudioContext()
      if (audio.state === 'suspended') void audio.resume().catch(() => {})
    }
  } catch { /* The completion message remains available. */ }
  if (s.remaining <= 0) s.remaining = total.value
  s.endsAt = Date.now() + s.remaining * 1000
  s.running = true
  persist()
  ensureTimer()
}
function pause() {
  if (state.value.endsAt) {
    state.value.remaining = Math.max(0, Math.ceil((state.value.endsAt - Date.now()) / 1000))
  }
  state.value.running = false
  state.value.endsAt = null
  clearTimer()
  persist()
}
function reset() {
  const s = state.value
  s.running = false
  s.endsAt = null
  s.remaining = total.value
  clearTimer()
  persist()
}
function skip() {
  state.value.mode = state.value.mode === 'focus' ? 'break' : 'focus'
  reset()
}
function onSettingsChange() {
  const s = state.value
  s.focusMin = clamp(s.focusMin, 1, 120)
  s.breakMin = clamp(s.breakMin, 1, 60)
  if (!s.running) reset()
  else persist()
}
function setDefaultTask(tasks: { id: number; status: string; title: string }[]) {
  // 只在从未关联过时给默认值：不同页面传入的任务集合不同（仪表盘只有今日任务），
  // 不能因为某页面看不到当前任务就覆盖用户已选的关联。
  const current = tasks.find(task => task.id === state.value.taskId)
  if (current && !canFocus(current)) {
    state.value.taskId = null
    state.value.taskTitle = ''
    reset()
    fullScreen.value = false
  }
  if (state.value.taskId != null) return
  const first = tasks.find(canFocus)
  if (first) {
    state.value.taskId = first.id
    state.value.taskTitle = first.title
    persist()
  }
}
export function canFocus(task: { status: string }) {
  return task.status === 'TODO' || task.status === 'IN_PROGRESS'
}
function startFor(taskId: number, title: string, trigger?: HTMLElement) {
  const s = state.value
  focusOrigin.value = trigger?.getBoundingClientRect()
  if (s.taskId !== taskId && s.running) {
    ElMessage.info('请先结束当前专注')
    fullScreen.value = true
    return
  }
  if (s.taskId !== taskId || s.mode !== 'focus') {
    s.mode = 'focus'
    reset()
  }
  s.taskId = taskId
  s.taskTitle = title
  fullScreen.value = true
  if (!s.running) start()
  else persist()
}
function beep() {
  try {
    const ctx = audio
    if (!ctx || ctx.state !== 'running') return
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.connect(gain)
    gain.connect(ctx.destination)
    osc.frequency.value = 880
    gain.gain.value = 0.07
    osc.start()
    osc.stop(ctx.currentTime + 0.25)
  } catch { /* 浏览器限制时静默 */ }
}

function notifyFocusComplete(minutes: number) {
  const message = `完成一个番茄，专注 ${minutes} 分钟`
  ElMessage.success({ message, duration: 8000 })
  if (!document.hidden || !('Notification' in window) || Notification.permission !== 'granted') return
  try { new Notification('StudyMate 专注完成', { body: message }) } catch { /* Browser notification unavailable. */ }
}

async function recordFocus(taskId: number | null, minutes: number) {
  if (taskId == null || minutes < 1) return
  try {
    await api.post('/study-records', { taskId, durationMinutes: minutes, notes: '番茄钟专注' })
    finishedSignal.value += 1
  } catch (error) {
    ElMessage.error('学习时长保存失败：' + errorText(error))
  }
}

function end() {
  const s = state.value
  pause()
  const minutes = Math.floor(Math.max(0, total.value - s.remaining) / 60)
  const taskId = s.taskId
  const focus = s.mode === 'focus'
  if (s.day !== today()) { s.day = today(); s.count = 0; s.minutes = 0 }
  if (focus) s.minutes += minutes
  fullScreen.value = false
  reset()
  if (focus) void recordFocus(taskId, minutes)
}

async function complete() {
  const s = state.value
  clearTimer()
  s.running = false
  s.endsAt = null
  if (s.day !== today()) {
    s.day = today()
    s.count = 0
    s.minutes = 0
  }
  beep()
  fullScreen.value = false
  if (s.mode === 'focus') {
    const minutes = s.focusMin
    const taskId = s.taskId
    s.count += 1
    s.minutes += minutes
    s.mode = 'break'
    s.remaining = s.breakMin * 60
    persist()
    notifyFocusComplete(minutes)
    await recordFocus(taskId, minutes)
  } else {
    ElMessage.info('休息结束')
    s.mode = 'focus'
    s.remaining = s.focusMin * 60
  }
  persist()
}

export function usePomodoro() {
  return {
    state, total, progress, clock, finishedSignal, fullScreen, focusOrigin,
    start, pause, reset, skip, onSettingsChange, setDefaultTask, startFor, end, connect,
  }
}
