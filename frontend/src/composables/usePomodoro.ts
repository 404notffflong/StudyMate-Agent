import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api, errorText } from '@/api'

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
  stepKey: string | null
  sessionMinutes: number | null
}
type FocusTarget = { taskId: number; taskTitle: string; stepKey: string | null }

const KEY = 'studymate-pomodoro'
let storageKey = ''
const defaults = (): PomodoroState => ({
  focusMin: 25, breakMin: 5, mode: 'focus', remaining: 25 * 60,
  running: false, endsAt: null, taskId: null, taskTitle: '',
  stepKey: null, sessionMinutes: null,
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
    remaining: Math.max(0, num(parsed.remaining, base.remaining)),
    running: parsed.running === true,
    endsAt: typeof parsed.endsAt === 'number' ? parsed.endsAt : null,
    taskId: typeof parsed.taskId === 'number' ? parsed.taskId : null,
    taskTitle: typeof parsed.taskTitle === 'string' ? parsed.taskTitle : '',
    stepKey: typeof parsed.stepKey === 'string' ? parsed.stepKey : null,
    sessionMinutes: typeof parsed.sessionMinutes === 'number' ? clamp(parsed.sessionMinutes, 1, 120) : null,
  }
  if (saved.running && saved.endsAt) {
    saved.remaining = remainingSeconds(saved.endsAt)
    saved.running = false
    saved.endsAt = null
  }
  if (saved.remaining <= 0) saved.remaining = (saved.mode === 'focus' ? saved.sessionMinutes ?? saved.focusMin : saved.breakMin) * 60
  return saved
}

// 模块级单例：多个页面/多个组件实例共享同一个计时器，避免重复写学习记录
const state = ref<PomodoroState>(restore())
const finishedSignal = ref(0)
const completionPrompt = ref<FocusTarget | null>(null)
const focusView = ref<'full' | 'mini' | null>(null)
const focusOrigin = ref<DOMRect>()
const total = computed(() => (state.value.mode === 'focus' ? state.value.sessionMinutes ?? state.value.focusMin : state.value.breakMin) * 60)
const progress = computed(() => total.value ? Math.round((1 - state.value.remaining / total.value) * 100) : 0)
const clock = computed(() => {
  const value = Math.ceil(Math.max(0, state.value.remaining))
  return `${String(Math.floor(value / 60)).padStart(2, '0')}:${String(value % 60).padStart(2, '0')}`
})

let timer: number | undefined
let audio: AudioContext | undefined
function remainingSeconds(endsAt: number) {
  return Math.max(0, endsAt - Date.now()) / 1000
}

function persist() {
  try { if (storageKey) localStorage.setItem(storageKey, JSON.stringify(state.value)) } catch { /* 存储不可用时仅内存计时 */ }
}
function connect(userId: number | undefined) {
  const key = userId == null ? '' : KEY + ':' + userId
  if (key === storageKey) return
  clearTimer()
  storageKey = key
  state.value = restore()
  completionPrompt.value = null
  focusView.value = null
}
function tick() {
  const s = state.value
  if (!s.running || !s.endsAt) return
  s.remaining = remainingSeconds(s.endsAt)
  if (s.remaining <= 0) finish(true)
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
  s.endsAt = Date.now() + Math.round(s.remaining * 1000)
  s.running = true
  persist()
  ensureTimer()
}
function pause() {
  if (state.value.endsAt) {
    state.value.remaining = remainingSeconds(state.value.endsAt)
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
  if (!s.running && s.sessionMinutes === null) reset()
  else persist()
}
function setDefaultTask(tasks: { id: number; status: string; title: string }[]) {
  // 只在从未关联过时给默认值：不同页面传入的任务集合不同（仪表盘只有今日任务），
  // 不能因为某页面看不到当前任务就覆盖用户已选的关联。
  const current = tasks.find(task => task.id === state.value.taskId)
  if (current && !canFocus(current)) {
    state.value.taskId = null
    state.value.taskTitle = ''
    state.value.stepKey = null
    state.value.sessionMinutes = null
    reset()
    focusView.value = null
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
function startFor(taskId: number, title: string, trigger?: HTMLElement, step?: { key: string; pomodoroMinutes?: number }) {
  const s = state.value
  focusOrigin.value = trigger?.getBoundingClientRect()
  const stepKey = step?.key ?? null
  const sameTarget = s.taskId === taskId && s.stepKey === stepKey && s.mode === 'focus'
  if (!sameTarget && (s.running || focusView.value !== null)) {
    if (s.taskId !== taskId || stepKey !== null) ElMessage.info('请先结束当前专注')
    focusView.value = 'full'
    return
  }
  if (!sameTarget || s.sessionMinutes === null) {
    s.mode = 'focus'
    if (!sameTarget || s.remaining === s.focusMin * 60) {
      s.sessionMinutes = step?.pomodoroMinutes ?? s.focusMin
      reset()
    } else {
      s.sessionMinutes = s.focusMin
    }
  }
  s.taskId = taskId
  s.taskTitle = title
  s.stepKey = stepKey
  focusView.value = 'full'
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

async function recordFocus(taskId: number, minutes: number) {
  const account = storageKey
  try {
    await api.post('/study-records', { taskId, durationMinutes: minutes, notes: '番茄钟专注' })
    if (account === storageKey) finishedSignal.value += 1
  } catch (error) {
    ElMessage.error('学习时长保存失败：' + errorText(error))
  }
}

function finish(expired = false) {
  const s = state.value
  pause()
  const elapsedMs = total.value * 1000 - Math.round(s.remaining * 1000)
  const minutes = Math.floor(Math.max(0, elapsedMs) / 60_000)
  const target = s.taskId !== null && s.mode === 'focus' && minutes >= 1
    ? { taskId: s.taskId, taskTitle: s.taskTitle, stepKey: s.stepKey } : null
  if (expired) beep()
  focusView.value = null
  s.mode = 'focus'
  s.stepKey = null
  s.sessionMinutes = null
  reset()
  if (target) {
    completionPrompt.value = target
    if (expired) notifyFocusComplete(minutes)
    void recordFocus(target.taskId, minutes)
  }
}

function end() {
  finish()
}

async function confirmCompleted(target: FocusTarget) {
  if (completionPrompt.value !== target) return
  const taskPath = '/tasks/' + target.taskId
  if (target.stepKey) await api.put(taskPath + '/checklist', { key: target.stepKey, done: true })
  else await api.put(taskPath + '/status', { status: 'DONE' })
  if (completionPrompt.value === target) {
    completionPrompt.value = null
    finishedSignal.value += 1
  }
}

export function usePomodoro() {
  return {
    state, total, progress, clock, finishedSignal, focusView, focusOrigin,
    start, pause, reset, skip, onSettingsChange, setDefaultTask, startFor, end, connect,
    completionPrompt, confirmCompleted,
  }
}
