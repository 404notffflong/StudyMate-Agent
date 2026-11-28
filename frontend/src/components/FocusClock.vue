<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { usePomodoro } from '@/composables/usePomodoro'
import FlipNumber from './FlipNumber.vue'

const { state, clock, fullScreen, focusOrigin, start, pause, end } = usePomodoro()
const dialog = ref<HTMLDialogElement>()
const stage = ref<HTMLElement>()
const shade = ref<HTMLElement>()
const reveal = ref<HTMLElement>()
const now = ref(new Date())
const shown = ref({ clock: clock.value, title: '', running: false })
const time = computed(() => new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(now.value))
let clockInterval: number | undefined
let animations: Animation[] = []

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
    if (animations.length) {
      const closing = animations
      closing.forEach(animation => { animation.updatePlaybackRate(-1.6); animation.play() })
      await Promise.allSettled(closing.map(animation => animation.finished))
      if (fullScreen.value || animations !== closing) return
    }
    closeDialog()
  }
}
watch(fullScreen, sync)
onMounted(() => sync(fullScreen.value))
onUnmounted(() => { clearInterval(clockInterval); closeDialog() })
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
        </div>
      </div>
    </div>
  </dialog>
</template>

<style scoped>
.focus-dialog { position:fixed; inset:0; margin:0; padding:0; width:100vw; height:100dvh; max-width:none; max-height:none; overflow:hidden; border:0; background:transparent; color:#f3f3f5; color-scheme:dark; }
.focus-dialog::backdrop { background:transparent; }
.focus-shade { position:absolute; inset:0; background:#0a0a0b; opacity:0; }
.focus-reveal { position:absolute; left:50vw; top:50vh; border-radius:50%; background:#0a0a0b; transform:translate(-50%,-50%) scale(0); will-change:transform; }
.focus-stage { position:absolute; inset:0; overflow:auto; opacity:0; }
.focus-view { min-height:100%; display:grid; align-content:center; justify-items:center; gap:clamp(14px,3vh,32px); padding:24px; }
.flip-clock { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:clamp(12px,4vw,60px); width:min(80vw,1130px,135vh); }
.wall-clock,.focus-task { font-size:clamp(14px,1.4vw,21px); margin:0; text-align:center; }
.focus-task { max-width:min(85vw,760px); overflow-wrap:anywhere; }
.focus-actions { display:flex; gap:14px; }
.focus-actions button { min-width:104px; min-height:44px; border:1px solid #696971; border-radius:9px; background:#232326; color:#fff; }
.focus-actions button:hover { background:#39393e; }
.focus-actions button:focus-visible { outline:2px solid white; outline-offset:4px; }
@media (prefers-reduced-motion: reduce) {
  .focus-stage { opacity:1; }
  .focus-reveal { transform:translate(-50%,-50%) scale(1); }
}
</style>
