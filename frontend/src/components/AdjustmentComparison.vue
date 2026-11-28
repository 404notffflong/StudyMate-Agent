<script setup lang="ts">
import { computed, ref } from 'vue'
import type { Task } from '@/api'

type PreviewTask = Pick<Task, 'title' | 'taskDate' | 'estimatedMinutes' | 'description'>
export type AdjustmentPreview = {
  token: string
  removed: (PreviewTask & { id: number })[]
  proposed: PreviewTask[]
  dailyLimit: number
  capacity?: { minutesLimit:number; taskLimit:number; days:Record<string,{minutes:number; count:number; goalMinutes:number}> }
  fixedMinutes: Record<string, number>
  reply: string
  trace?: string[]
}
export type AdjustmentSelection = { removeIds: number[]; adoptIndexes: number[] }
const props = defineProps<{ preview: AdjustmentPreview; busy: boolean }>()
const emit = defineEmits<{ cancel: []; apply: [selection: AdjustmentSelection] }>()
const kept = ref<number[]>([])
const adopted = ref(props.preview.proposed.map((_, index) => index))
const removed = computed(() => props.preview.removed.filter(task => !kept.value.includes(task.id)))
const days = computed(() => {
  const { removed, proposed, fixedMinutes, dailyLimit } = props.preview
  const dates = [...new Set([...removed, ...proposed].map(task => task.taskDate))].sort()
  return dates.map(date => {
    const old = removed.filter(task => task.taskDate === date)
    const fresh = proposed.map((task, index) => ({ ...task, index })).filter(task => task.taskDate === date)
    const added = fresh.filter(task => adopted.value.includes(task.index))
    const minutes = [...old.filter(task => kept.value.includes(task.id)), ...added]
      .reduce((sum, task) => sum + task.estimatedMinutes, fixedMinutes[date] || 0)
    const capacity = props.preview.capacity
    const reserved = capacity?.days[date]
    const selectedMinutes = minutes - (fixedMinutes[date] || 0)
    const combined = (reserved?.minutes || 0) + selectedMinutes
    const count = (reserved?.count || 0) + old.filter(task => kept.value.includes(task.id)).length + added.length
    const excess = added.length ? Math.max(0, minutes - dailyLimit, combined - (capacity?.minutesLimit ?? Infinity)) : 0
    const extraTasks = added.length ? Math.max(0, count - (capacity?.taskLimit ?? Infinity)) : 0
    return { date, old, fresh, excess, extraTasks }
  })
})
const canApply = computed(() => !props.busy && (removed.value.length + adopted.value.length > 0)
  && !days.value.some(day => day.excess || day.extraTasks))
</script>

<template>
  <el-dialog :model-value="true" title="选择计划调整" width="min(860px, 96vw)" top="5vh"
    :show-close="!busy" :close-on-click-modal="!busy" :close-on-press-escape="!busy" @close="emit('cancel')">
    <p class="hint">勾选要留下的任务。已有学习进度的任务会自动保留。</p>
    <div class="comparison">
      <header class="pair headings"><strong>原任务 · 保留</strong><strong>新建议 · 采用</strong></header>
      <section v-for="day in days" :key="day.date" :aria-label="day.date">
        <h3>{{ day.date.slice(5).replace('-', ' / ') }} <span v-if="day.excess" role="status">超出 {{ day.excess }} 分钟</span><span v-if="day.extraTasks" role="status">超出 {{ day.extraTasks }} 项</span></h3>
        <div class="pair">
          <div>
            <label v-for="task in day.old" :key="task.id">
              <input v-model="kept" type="checkbox" :value="task.id" :disabled="busy" :aria-label="'保留 '+task.title">
              <span>{{ task.title }} <small>{{ task.estimatedMinutes }} 分钟</small></span>
            </label>
            <span v-if="!day.old.length" class="empty">—</span>
          </div>
          <div>
            <label v-for="task in day.fresh" :key="task.index">
              <input v-model="adopted" type="checkbox" :value="task.index" :disabled="busy" :aria-label="'采用 '+task.title">
              <span>{{ task.title }} <small>{{ task.estimatedMinutes }} 分钟</small></span>
            </label>
            <span v-if="!day.fresh.length" class="empty">—</span>
          </div>
        </div>
      </section>
      <details v-if="preview.reply || preview.trace?.length">
        <summary>调整说明</summary>
        <p>{{ preview.reply }}</p>
        <ol><li v-for="line in preview.trace" :key="line">{{ line }}</li></ol>
      </details>
    </div>
    <template #footer>
      <div class="actions">
        <span aria-live="polite">移除 {{ removed.length }} 项 · 新增 {{ adopted.length }} 项</span>
        <button class="secondary-button" :disabled="busy" @click="emit('cancel')">取消</button>
        <button class="primary-button" :disabled="!canApply" @click="emit('apply', {removeIds: removed.map(task => task.id), adoptIndexes: adopted})">{{ busy ? '正在保存…' : '应用所选调整' }}</button>
      </div>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint{margin:0 0 12px;color:var(--text-secondary)}
.comparison{max-height:min(58dvh,620px);overflow:auto;overscroll-behavior:contain}
.pair{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16px}
.headings{position:sticky;top:0;z-index:1;background:var(--surface);border-bottom:1px solid var(--line);padding:10px 0;color:var(--ink)}
h3{display:flex;gap:10px;align-items:center;margin:0;padding:8px;background:var(--surface-raised);color:var(--text-secondary);font-size:14px}
h3 span{color:var(--negative)}
label{display:flex;gap:8px;align-items:baseline;padding:10px 2px;cursor:pointer;overflow-wrap:anywhere;color:var(--ink);line-height:1.45}
input{flex:none;accent-color:var(--accent);width:16px;height:16px;align-self:flex-start;margin:3px 0 0}
small,.empty{color:var(--text-secondary)}
small{white-space:nowrap}
.empty{display:block;padding:10px}
details{margin:12px 0;color:var(--text-secondary)}
summary{cursor:pointer}
.actions{display:flex;gap:8px;align-items:center;flex-wrap:wrap;justify-content:flex-end}
.actions span{margin-right:auto;font-size:14px}
@media(max-width:540px){.pair{gap:8px}.actions span{width:100%;text-align:left}.comparison{max-height:50dvh}}
</style>
