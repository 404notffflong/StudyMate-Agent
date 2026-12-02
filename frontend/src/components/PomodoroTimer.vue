<script setup lang="ts">
import { computed, onMounted, ref, useId, watch } from 'vue'
import { ArrowRight } from '@element-plus/icons-vue'
import { api, type Goal, type Task } from '@/api'
import { canFocus, usePomodoro } from '@/composables/usePomodoro'

const props = withDefaults(defineProps<{ tasks?: Task[]; goals?: Goal[]; compact?: boolean }>(), {
  tasks: () => [], goals: () => [], compact: false,
})
const {
  state, total, progress, clock, finishedSignal,
  startFor, setDefaultTask, onSettingsChange,
} = usePomodoro()

const openTasks = computed(() => props.tasks.filter(canFocus))
const current = computed(() => openTasks.value.find(task => task.id === state.value.taskId))
const next = computed(() => current.value || openTasks.value[0])
const nextGoal = computed(() => props.goals.find(goal => goal.id === next.value?.goalId)?.title)
const displayClock = computed(() => current.value && state.value.mode === 'focus' ? clock.value : `${state.value.focusMin}:00`)
const settingsOpen = ref(false)
const stats = ref<{ count: number; minutes: number }>()
let statsRequest = 0
async function loadStats() {
  const request = ++statsRequest
  try {
    const { data } = await api.get<{ count: number; minutes: number }>('/study-records/pomodoro/today')
    if (request === statsRequest) stats.value = data
  } catch {
    if (request === statsRequest) stats.value = undefined
  }
}
onMounted(loadStats)
watch(finishedSignal, loadStats)
const settingsId = useId()
watch(() => props.tasks, setDefaultTask, { immediate: true })
watch(() => state.value.running, running => { if (running) settingsOpen.value = false })

function openFocus(event: MouseEvent) {
  if (next.value) startFor(next.value.id, next.value.title, event.currentTarget as HTMLElement)
}
</script>

<template>
  <div class="pomodoro" :class="{ compact }">
    <div v-if="next" class="pm-left">
      <div class="pm-ring" :class="state.mode" :style="{ '--p': progress + '%' }">
        <div class="pm-ring-inner">
          <strong>{{ displayClock }}</strong>
          <span>专注计时</span>
        </div>
      </div>
      <div class="pm-actions">
        <button class="pm-primary" @click="openFocus">{{ current && state.mode === 'focus' && state.remaining < total ? '继续专注' : '开始专注' }}</button>
      </div>
    </div>
    <div class="pm-right">
      <div v-if="next" class="pm-active" :title="[nextGoal,next.title].filter(Boolean).join(' · ')"><span>{{ nextGoal || '关联任务' }}</span><strong>{{ next.title }}</strong></div>
      <p v-else class="pm-active">今天没有待专注的任务</p>
      <div class="pm-stats">
        <span>今日 <b>{{ stats?.count ?? '—' }}</b> 个番茄</span>
        <span>累计专注 <b>{{ stats?.minutes ?? '—' }}</b> 分钟</span>
      </div>
      <div v-if="next" class="pm-settings-group">
        <button type="button" class="pm-settings-toggle" :aria-expanded="settingsOpen" :aria-controls="settingsId" :disabled="state.running" @click="settingsOpen = !settingsOpen">
          <el-icon><ArrowRight /></el-icon>计时设置
        </button>
        <div :id="settingsId" class="pm-settings-slide" :class="{ 'is-open': settingsOpen }" :inert="!settingsOpen">
          <div class="pm-settings-body">
            <div class="pm-settings">
              <label>专注分钟<input v-model.number="state.focusMin" type="number" min="1" max="120" @change="onSettingsChange" /></label>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.pomodoro{display:flex;gap:22px;align-items:center;flex-wrap:wrap;padding:16px 18px;border:1px solid var(--line);border-radius:14px;background:var(--surface)}
.pm-left{display:flex;align-items:center;gap:16px}
.pm-ring{--p:0%;position:relative;width:104px;height:104px;flex:0 0 auto;border-radius:50%;display:grid;place-items:center;background:conic-gradient(var(--accent) var(--p),var(--surface-raised) 0)}
.pm-ring.break{background:conic-gradient(var(--blue-200) var(--p),var(--surface-raised) 0)}
.pm-ring::before{content:"";position:absolute;width:88px;height:88px;border-radius:50%;background:var(--surface)}
.pm-ring-inner{position:relative;text-align:center;line-height:1.2}
.pm-ring-inner strong{display:block;color:var(--ink);font-size:24px;font-variant-numeric:tabular-nums}
.pm-ring-inner span{display:block;margin-top:3px;color:var(--muted);font-size:11px}
.pm-actions{display:flex;flex-direction:column;gap:6px}
.pm-primary{min-width:84px;padding:8px 12px;border:0;border-radius:8px;color:#fff;background:var(--accent);font-size:13px;font-weight:600}
.pm-primary:hover{background:var(--accent-strong)}
.pm-ghost{min-width:84px;padding:6px 12px;border:1px solid var(--line);border-radius:8px;color:var(--text-secondary);background:var(--surface);font-size:12px}
.pm-ghost:hover{border-color:var(--accent);color:var(--accent)}
.pm-right{flex:1;min-width:220px;display:flex;flex-direction:column;gap:10px}
.pm-right label{display:flex;flex-direction:column;gap:4px;color:var(--text-secondary);font-size:12px}
.pm-right input{min-height:34px;padding:6px 9px;border:1px solid var(--line);border-radius:8px;outline:0;color:var(--ink);background:var(--surface);font:inherit;font-size:12px}
.pm-right input:focus{border-color:var(--accent)}
.pm-settings{display:grid;grid-template-columns:1fr 1fr;gap:10px}
.pm-settings-toggle{display:inline-flex;align-items:center;gap:5px;min-height:30px;padding:0 6px 0 0;border:0;background:none;color:var(--text-secondary);font:inherit;text-align:start}
.pm-settings-toggle:hover:not(:disabled){color:var(--accent)}
.pm-settings-toggle .el-icon{transition:transform .3s cubic-bezier(.22,.8,.28,1)}
.pm-settings-toggle[aria-expanded="true"] .el-icon{transform:rotate(90deg)}
.pm-settings-slide{display:grid;grid-template-rows:0fr;transition:grid-template-rows .36s cubic-bezier(.22,.8,.28,1)}
.pm-settings-slide.is-open{grid-template-rows:1fr}
.pm-settings-body{min-height:0;overflow:hidden}
.pm-settings-slide .pm-settings{opacity:0;transform:translateY(-8px);transition:opacity .26s ease,transform .36s cubic-bezier(.22,.8,.28,1)}
.pm-settings-slide.is-open .pm-settings{opacity:1;transform:translateY(0)}
@media(prefers-reduced-motion:reduce){.pm-settings-slide,.pm-settings-slide .pm-settings,.pm-settings-toggle .el-icon{transition:none}}
.pm-stats{display:flex;gap:16px;flex-wrap:wrap;color:var(--muted);font-size:12px}
.pm-stats b{color:var(--accent);font-variant-numeric:tabular-nums}
.pm-active{display:flex;align-items:center;gap:8px;min-width:0;color:var(--muted);font-size:12px}
.pm-active strong{min-width:0;color:var(--ink);font-weight:600;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.pomodoro.compact{flex-direction:column;align-items:stretch;gap:12px;padding:0;border:0;border-radius:0;background:transparent}
.pomodoro.compact .pm-left{justify-content:space-between;gap:10px}
.pomodoro.compact .pm-ring{width:88px;height:88px}
.pomodoro.compact .pm-ring::before{width:74px;height:74px}
.pomodoro.compact .pm-ring-inner strong{font-size:20px}
.pomodoro.compact .pm-actions{flex-direction:column;gap:5px}
.pomodoro.compact .pm-primary,.pomodoro.compact .pm-ghost{min-width:76px;padding:6px 9px;font-size:12px}
.pomodoro.compact .pm-right{min-width:0;gap:8px}
.pomodoro.compact .pm-stats{gap:12px}
@media(max-width:600px){.pomodoro{gap:14px;padding:14px}.pm-left{gap:12px}.pm-ring{width:88px;height:88px}.pm-ring::before{width:74px;height:74px}.pm-ring-inner strong{font-size:20px}.pm-right{min-width:100%}}
</style>
