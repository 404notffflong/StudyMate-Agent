<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { errorText } from '@/api'
import { usePomodoro } from '@/composables/usePomodoro'
import FlipNumber from './FlipNumber.vue'

const { state, clock, focusView, focusOrigin, start, pause, end, completionPrompt, confirmCompleted } = usePomodoro()
const fullScreen = computed(() => focusView.value === 'full')
const expandButton = ref<HTMLButtonElement>()
const mini = ref<HTMLElement>()
const miniPosition = ref<{ left: number; top: number } | null>(null)
const miniStyle = computed(() => miniPosition.value ? {
  left: miniPosition.value.left + 'px', top: miniPosition.value.top + 'px', right: 'auto', bottom: 'auto',
} : undefined)
const drag = ref<{ id: number; offsetX: number; offsetY: number; width: number; height: number } | null>(null)
const confirming = ref(false)
const dialog = ref<HTMLDialogElement>()
const stage = ref<HTMLElement>()
const shade = ref<HTMLElement>()
const reveal = ref<HTMLElement>()
const now = ref(new Date())
const shown = ref({ clock: clock.value, title: '', running: false })
const time = computed(() => new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(now.value))
let clockInterval: number | undefined
let animations: Animation[] = []

function moveMini(left: number, top: number, width: number, height: number) {
  miniPosition.value = {
    left: Math.max(0, Math.min(left, document.documentElement.clientWidth - width)),
    top: Math.max(0, Math.min(top, window.innerHeight - height)),
  }
}

function keepMiniInViewport() {
  if (!mini.value || !miniPosition.value) return
  const { width, height } = mini.value.getBoundingClientRect()
  moveMini(miniPosition.value.left, miniPosition.value.top, width, height)
}

function startDrag(event: PointerEvent) {
  if (!mini.value || drag.value || event.button !== 0 || (event.target as Element).closest('button')) return
  const { left, top, width, height } = mini.value.getBoundingClientRect()
  const handle = event.currentTarget as HTMLElement
  handle.setPointerCapture(event.pointerId)
  drag.value = { id: event.pointerId, offsetX: event.clientX - left, offsetY: event.clientY - top, width, height }
}

function moveDrag(event: PointerEvent) {
  const current = drag.value
  if (current?.id !== event.pointerId) return
  moveMini(event.clientX - current.offsetX, event.clientY - current.offsetY, current.width, current.height)
}

function stopDrag(event: PointerEvent) {
  if (drag.value?.id === event.pointerId) drag.value = null
}

watch([fullScreen, clock, () => state.value.taskTitle, () => state.value.running], () => {
  if (fullScreen.value) shown.value = { clock: clock.value, title: state.value.taskTitle, running: state.value.running }
})

// 从触发按钮中心用 transform:scale 做圆形扩散（GPU 合成），比 clip-path 每帧重算裁剪更丝滑。
// 黑圆尺寸取“覆盖最远屏幕角所需直径”，初始 scale(0)，动画放大到 scale(1) 恰好盖满全屏。
function beginEntrance(revealEl: HTMLElement, stageEl: HTMLElement, backdrop: HTMLElement) {
  const width = window.innerWidth
  const height = window.innerHeight
  const origin = focusOrigin.value
  const cx = origin ? origin.left + origin.width / 2 : width / 2
  const cy = origin ? origin.top + origin.height / 2 : height / 2
  const radius = Math.ceil(Math.hypot(Math.max(cx, width - cx), Math.max(cy, height - cy)))
  revealEl.style.left = `${cx}px`
  revealEl.style.top = `${cy}px`
  revealEl.style.width = `${radius * 2}px`
  revealEl.style.height = `${radius * 2}px`

  const revealTiming: KeyframeAnimationOptions = { duration: 560, easing: 'cubic-bezier(.3,.06,.26,1)', fill: 'both' }
  const tracks: Animation[] = [
    // 黑圆从按钮处放大铺满，全程单一缓动，避免多段缓动造成的速度突变
    revealEl.animate([
      { transform: 'translate(-50%, -50%) scale(0)' },
      { transform: 'translate(-50%, -50%) scale(1)' },
    ], revealTiming),
    // 背景遮罩同步变暗
    backdrop.animate([{ opacity: 0 }, { opacity: .35 }], { duration: 420, easing: 'ease', fill: 'both' }),
  ]
  // 内容在黑圆铺开约 1/3 后浮现
  tracks.push(stageEl.animate([
    { opacity: 0, offset: 0 },
    { opacity: 0, offset: .3 },
    { opacity: 1, offset: 1 },
  ], { duration: 480, easing: 'ease', fill: 'both' }))
  const cards = stageEl.querySelector('.flip-clock')
  if (cards) tracks.push(cards.animate([
    { opacity: 0, transform: 'translateY(38px) scale(.96)', offset: 0 },
    { opacity: 0, transform: 'translateY(30px) scale(.97)', offset: .28, easing: 'cubic-bezier(.2,.8,.2,1)' },
    { opacity: 1, transform: 'translateY(0) scale(1)', offset: 1 },
  ], { duration: 500, easing: 'cubic-bezier(.2,.8,.2,1)', fill: 'both' }))
  for (const item of stageEl.querySelectorAll('.wall-clock,.focus-task,.focus-actions')) {
    tracks.push(item.animate([
      { opacity: 0, transform: 'translateY(12px)', offset: 0 },
      { opacity: 0, transform: 'translateY(12px)', offset: .45 },
      { opacity: 1, transform: 'translateY(0)', offset: 1 },
    ], { duration: 480, easing: 'ease-out', fill: 'both' }))
  }
  return tracks
}

function closeDialog() {
  dialog.value?.close()
  animations.forEach(animation => animation.cancel())
  animations = []
}

async function confirmTask() {
  const target = completionPrompt.value
  if (!target || confirming.value) return
  confirming.value = true
  try { await confirmCompleted(target) }
  catch (error) { ElMessage.error(errorText(error)) }
  finally { confirming.value = false }
}

async function sync(open: boolean) {
  clearInterval(clockInterval)
  const modal = dialog.value
  if (!modal) return
  if (open) {
    now.value = new Date()
    clockInterval = window.setInterval(() => { now.value = new Date() }, 1000)
    if (modal.open) {
      animations.forEach(animation => { animation.updatePlaybackRate(1); animation.play() })
      return
    }
    modal.showModal()
    if (!window.matchMedia('(prefers-reduced-motion: reduce)').matches && stage.value && shade.value && reveal.value) {
      animations = beginEntrance(reveal.value, stage.value, shade.value)
    }
  } else if (modal.open) {
    if (focusView.value === 'mini') {
      keepMiniInViewport()
      await nextTick()
      if (focusView.value !== 'mini' || !modal.open) return
      const bounds = mini.value?.getBoundingClientRect()
      if (bounds && !window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
        const { width, height } = modal.getBoundingClientRect()
        const shrink = modal.animate([
          { transform: 'none', opacity: 1 },
          { transform: `translate(${bounds.left}px, ${bounds.top}px) scale(${bounds.width / width}, ${bounds.height / height})`, opacity: 0 },
        ], { duration: 280, easing: 'cubic-bezier(.25,.8,.25,1)', fill: 'both' })
        await shrink.finished.catch(() => {})
        shrink.cancel()
        if (fullScreen.value) return
      }
      closeDialog()
      if (focusView.value === 'mini') expandButton.value?.focus()
      return
    }
    if (animations.length) {
      const closing = animations
      closing.forEach(animation => { animation.updatePlaybackRate(-1.6); animation.play() })
      await Promise.allSettled(closing.map(animation => animation.finished))
      if (fullScreen.value || animations !== closing) return
    }
    closeDialog()
  }
}
watch(fullScreen, sync, { flush: 'post' })
watch(focusView, view => { if (view !== 'mini') drag.value = null })
watch(completionPrompt, value => { if (value) closeDialog() })
onMounted(() => {
  window.addEventListener('resize', keepMiniInViewport)
  void sync(fullScreen.value)
})
onUnmounted(() => {
  window.removeEventListener('resize', keepMiniInViewport)
  clearInterval(clockInterval)
  closeDialog()
})
</script>

<template>
  <dialog ref="dialog" class="focus-dialog" aria-label="专注计时" @cancel.prevent="end">
    <div ref="shade" class="focus-shade" aria-hidden="true"></div>
    <div ref="reveal" class="focus-reveal" aria-hidden="true"></div>
    <div ref="stage" class="focus-stage">
      <div class="focus-view">
        <p class="wall-clock">当前时间 {{ time }}</p>
        <div class="flip-clock" role="timer" :aria-label="shown.clock">
          <FlipNumber :value="shown.clock.split(':')[0]" /><FlipNumber :value="shown.clock.split(':')[1]" />
        </div>
        <p class="focus-task">{{ shown.title }} · {{ shown.running ? '专注中' : '已暂停' }}</p>
        <div class="focus-actions" :inert="!fullScreen">
          <button type="button" @click="state.running ? pause() : start()">{{ shown.running ? '暂停' : '继续' }}</button>
          <button type="button" @click="end">结束</button>
          <button type="button" @click="focusView = 'mini'">小窗</button>
        </div>
      </div>
    </div>
  </dialog>
  <Teleport to="body">
    <aside v-if="focusView === 'mini'" ref="mini" class="focus-mini" :style="miniStyle" aria-label="专注计时小窗">
      <div class="focus-mini-top" :class="{ dragging: drag }" title="按住拖动小窗"
        @pointerdown="startDrag" @pointermove="moveDrag" @pointerup="stopDrag"
        @pointercancel="stopDrag" @lostpointercapture="stopDrag">
        <strong role="timer" :aria-label="clock">{{ clock }}</strong>
        <button ref="expandButton" type="button" @click="focusView = 'full'">全屏</button>
      </div>
      <p class="focus-mini-task">{{ state.taskTitle }} · {{ state.running ? '专注中' : '已暂停' }}</p>
      <div class="focus-actions">
        <button type="button" @click="state.running ? pause() : start()">{{ state.running ? '暂停' : '继续' }}</button>
        <button type="button" @click="end">结束</button>
      </div>
    </aside>
  </Teleport>
  <el-dialog :model-value="Boolean(completionPrompt)" append-to-body width="min(420px, calc(100vw - 24px))"
    title="确认任务完成" :show-close="!confirming" :close-on-press-escape="!confirming"
    :close-on-click-modal="false" @update:model-value="(value: boolean) => { if (!value) completionPrompt = null }">
    <p>「{{ completionPrompt?.taskTitle }}」任务是否完成？</p>
    <template #footer>
      <button type="button" class="secondary-button" :disabled="confirming" @click="completionPrompt = null">否</button>
      <button type="button" class="primary-button" :disabled="confirming" @click="confirmTask">{{ confirming ? '保存中…' : '是' }}</button>
    </template>
  </el-dialog>
</template>

<style scoped>
.focus-dialog { position:fixed; inset:0; margin:0; padding:0; width:100vw; height:100dvh; max-width:none; max-height:none; overflow:hidden; border:0; background:transparent; color:#f3f3f5; color-scheme:dark; transform-origin:top left; }
.focus-dialog::backdrop { background:transparent; }
.focus-shade { position:absolute; inset:0; background:#0a0a0b; opacity:0; }
.focus-reveal { position:absolute; left:50vw; top:50vh; border-radius:50%; background:#0a0a0b; transform:translate(-50%,-50%) scale(0); will-change:transform; }
.focus-stage { position:absolute; inset:0; overflow:auto; opacity:0; }
.focus-view { min-height:100%; display:grid; align-content:center; justify-items:center; gap:clamp(14px,3vh,32px); padding:24px; }
.flip-clock { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:clamp(12px,4vw,60px); width:min(80vw,1130px,135vh); }
.wall-clock,.focus-task { font-size:clamp(14px,1.4vw,21px); margin:0; text-align:center; }
.focus-task { max-width:min(85vw,760px); overflow-wrap:anywhere; }
.focus-actions { display:flex; flex-wrap:wrap; justify-content:center; gap:10px; }
.focus-actions button { min-width:104px; min-height:44px; border:1px solid #696971; border-radius:9px; background:#232326; color:#fff; }
.focus-actions button:hover { background:#39393e; }
.focus-actions button:focus-visible { outline:2px solid white; outline-offset:4px; }
.focus-mini { position:fixed; z-index:90; inset:auto 16px 16px auto; width:min(250px, calc(100vw - 32px)); padding:12px; border:1px solid #505057; border-radius:12px; background:#17171a; color:#f3f3f5; box-shadow:0 8px 24px #0005; }
.focus-mini-top { display:flex; align-items:center; justify-content:space-between; gap:12px; cursor:grab; touch-action:none; user-select:none; }
.focus-mini-top.dragging { cursor:grabbing; }
.focus-mini-top strong { font-size:26px; font-variant-numeric:tabular-nums; line-height:1; }
.focus-mini-task { margin:8px 0 12px; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; font-size:13px; }
.focus-mini .focus-actions { flex-wrap:nowrap; }
.focus-mini button { min-width:0; min-height:32px; padding:4px 9px; border:1px solid #696971; border-radius:6px; background:#232326; color:#fff; font-size:13px; }
.focus-mini .focus-actions button { flex:1; }
@media (max-width:380px) { .focus-dialog .focus-actions button { min-width:76px; } }
@media (prefers-reduced-motion: reduce) {
  .focus-stage { opacity:1; }
  .focus-reveal { transform:translate(-50%,-50%) scale(1); }
}
</style>
