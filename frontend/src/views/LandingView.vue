<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { Aim, ArrowRight, Calendar, ChatDotRound, Clock, Collection, DataBoard, List, TrendCharts } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import StudyMateAvatar from '@/components/StudyMateAvatar.vue'
import BowlGlow from '@/components/BowlGlow.vue'
import ScrollLettering from '@/components/ScrollLettering.vue'
import AuthView from './AuthView.vue'

const auth = useAuthStore()
const route = useRoute()
const target = computed(() => auth.token ? '/dashboard' : '#login')
const action = computed(() => auth.token ? '进入工作台' : '开始学习')
const title = ['遇见 StudyMate', '你的 AI 学习搭档']
const statement = ['StudyMate 是你的 AI 学习搭档', '它把长期目标拆成每日任务，跟踪你的进度', '记录每一次投入，也让计划跟着你调整', '让每一步，都算数']
const closing = ['懂目标、懂节奏', '也懂你的 AI 学习搭档']
const features = [
  { name: '目标管理', icon: Aim }, { name: '学习计划', icon: Calendar },
  { name: '每日任务', icon: List }, { name: 'AI 助手', icon: ChatDotRound },
  { name: '知识库', icon: Collection }, { name: '打卡复盘', icon: TrendCharts },
  { name: '学习日历', icon: Clock }, { name: '专注统计', icon: DataBoard },
]
const story = ref<HTMLElement>()
const panel = ref<HTMLElement>()
const showAction = ref(false)
const clamp = (n: number) => Math.min(1, Math.max(0, n))
let frame = 0

function paintScroll() {
  frame = 0
  if (!story.value || !panel.value) return
  const h = window.innerHeight
  const q = window.scrollY / h
  const p = clamp((q - .56) / 2.03)
  const top = panel.value.getBoundingClientRect().top / h
  story.value.style.setProperty('--elapsed', (1220 * p) + 'ms')
  story.value.style.setProperty('--rise', (20.5 * (1 - clamp((q - .69) / .74)) ** 2) + 'vh')
  panel.value.style.setProperty('--elapsed', (1220 * clamp((.8 - top) / .65)) + 'ms')
  panel.value.style.setProperty('--zoom', String(1.08 - .08 * clamp(1 - top)))
  panel.value.classList.toggle('arrived', top < .22)
  showAction.value = p > .4
}
function onScroll() {
  if (!frame) frame = requestAnimationFrame(paintScroll)
}
onMounted(async () => {
  window.addEventListener('scroll', onScroll, { passive: true })
  window.addEventListener('resize', onScroll)
  await nextTick()
  if (route.hash) document.getElementById(route.hash.slice(1))?.scrollIntoView({ behavior: 'instant' })
  paintScroll()
})
onUnmounted(() => {
  cancelAnimationFrame(frame)
  window.removeEventListener('scroll', onScroll)
  window.removeEventListener('resize', onScroll)
})
</script>

<template>
  <div id="top" class="welcome">
    <BowlGlow scroll />
    <header class="welcome-nav">
      <a href="#top" class="wordmark"><StudyMateAvatar :size="22" />StudyMate</a>
      <nav class="scene-links" aria-label="介绍页导航">
        <a href="#top">学习工作台</a><a href="#workflow">功能特色</a><a href="#preview">关于</a>
      </nav>
      <div class="nav-end">
        <a v-if="!auth.token" href="#login">登录</a>
        <div class="nav-action" :class="{ expanded: showAction }" :inert="!showAction">
          <component :is="auth.token ? 'RouterLink' : 'a'" :to="auth.token ? target : undefined" :href="auth.token ? undefined : target" class="start">
            <span>{{ action }}</span><i><el-icon><ArrowRight /></el-icon></i>
          </component>
        </div>
      </div>
    </header>
    <main>
      <section class="opening">
        <h1 :aria-label="title.join('，')"><ScrollLettering :lines="title" accent="StudyMate" intro /></h1>
        <p class="tagline">把长期目标，拆成今天的一小步</p>
        <component :is="auth.token ? 'RouterLink' : 'a'" :to="auth.token ? target : undefined" :href="auth.token ? undefined : target" class="start primary-start">
          {{ action }}<i><el-icon><ArrowRight /></el-icon></i>
        </component>
        <ul class="feature-index" aria-label="工作台功能">
          <li v-for="(item, i) in features" :key="item.name" :style="{ '--wait': (1030 + i * 65) + 'ms' }">
            <el-icon><component :is="item.icon" /></el-icon>{{ item.name }}
          </li>
        </ul>
      </section>
      <section ref="story" class="narrative" aria-label="功能特色">
        <div id="workflow" class="story-anchor"></div>
        <div class="narrative-pin">
          <h2 :aria-label="statement.join('。')"><ScrollLettering :lines="statement" /></h2>
        </div>
      </section>
      <section id="preview" ref="panel" class="fjord">
        <div class="fjord-copy">
          <h2 :aria-label="closing.join('，')"><ScrollLettering :lines="closing" /></h2>
          <div class="fjord-row">
            <h3>StudyMate 学习者</h3>
            <p><strong>目标更清晰。复盘更轻松。不再追着任务跑。</strong>StudyMate 负责拆解计划、安排任务、记录进度——你只管专注当下。</p>
          </div>
        </div>
        <div class="fjord-photo" aria-hidden="true"><span class="fjord-art"></span></div>
      </section>
      <section id="login" aria-label="学习空间"><AuthView embedded /></section>
    </main>
  </div>
</template>

<style scoped>
.welcome { --gut: clamp(20px,5.7vw,82px); --navy: #0b1d3a; --ease: cubic-bezier(.22,.7,.2,1); position: relative; isolation: isolate; color: var(--navy); background: white; color-scheme: light; }
.welcome main { position: relative; }
.welcome-nav { position: fixed; z-index: 5; inset: 20px var(--gut) auto; height: 60px; display: flex; align-items: center; justify-content: space-between; padding: 0 10px 0 22px; border-radius: 999px; background: white; box-shadow: 0 1px 0 #0b1d3a0a,0 10px 30px -18px #0b1d3a40; }
.wordmark, .scene-links, .nav-end { display: flex; align-items: center; }
.wordmark { gap: 9px; font-size: 17px; font-weight: 500; letter-spacing: -.035em; }
.wordmark :deep(circle) { fill: #5b7cf0; }
.scene-links { position: absolute; left: 50%; transform: translateX(-50%); gap: 31px; }
.scene-links a, .nav-end > a { padding-block: 8px; font-size: 14px; }
.scene-links a:hover, .nav-end > a:hover { color: #465fa9; }
.nav-end > a { padding-inline: 14px; }
.nav-action { width: 0; overflow: hidden; transform: scale(.1); transform-origin: right center; border-radius: 99px; transition: width .55s var(--ease), transform .32s var(--ease); }
.nav-action.expanded { width: 142px; transform: scale(1); }
.nav-action .start { width: 142px; }
.nav-action .start > span { opacity: 0; transition: opacity .2s; }
.nav-action.expanded .start > span { opacity: 1; transition-delay: .25s; }
.start { display: inline-flex; align-items: center; position: relative; height: 42px; border-radius: 99px; padding: 0 50px 0 18px; background: #d6f4ee; color: #183f42; white-space: nowrap; }
.start i { position: absolute; right: 5px; top: 50%; margin-top: -16px; width: 32px; height: 32px; display: grid; place-items: center; color: var(--navy); }
.start i::before { content: ''; position: absolute; inset: 0; border-radius: 50%; background: #2fe0d0; transform: scale(.31); box-shadow: 0 0 16px #2fe0d09c; transition: transform .4s var(--ease); }
.start .el-icon { opacity: 0; transition: opacity .2s; }
.start:is(:hover,:focus-visible) i::before { transform: scale(1); box-shadow: none; }
.start:is(:hover,:focus-visible) .el-icon { opacity: 1; }
.opening { position: relative; min-height: 600px; height: 100svh; }
.opening h1 { position: absolute; left: var(--gut); top: 21.5%; font-size: clamp(34px,4.4vw,68px); font-weight: 400; line-height: 1.05; letter-spacing: -.045em; }
.tagline { position: absolute; left: var(--gut); top: 58%; margin: 0; font-size: clamp(15px,1.28vw,19px); color: #1d2f4f; }
.primary-start { position: absolute; left: var(--gut); bottom: 7.5%; height: 62px; padding: 0 62px 0 28px; font-size: 17px; }
.primary-start i { width: 48px; height: 48px; margin-top: -24px; right: 7px; }
.feature-index { position: absolute; inset: 55% 0 0 50%; display: grid; grid-template-columns: repeat(4,1fr); grid-template-rows: 1fr 1fr; list-style: none; margin: 0; padding: 0; }
.feature-index li { display: flex; align-items: center; justify-content: center; gap: 7px; color: #3e4d68; font-size: 13px; font-weight: 550; border-left: 1px solid #0b1d3a12; }
.feature-index li:nth-child(n+5) { border-top: 1px solid #0b1d3a12; }
.feature-index .el-icon { font-size: 20px; }
.narrative { position: relative; height: 306svh; margin-top: -31svh; pointer-events: none; }
.story-anchor { position: absolute; top: 61%; }
.narrative-pin { position: sticky; top: 0; height: 100svh; display: grid; place-items: center; }
.narrative h2 { padding: 0 16px; text-align: center; font-size: clamp(21px,2.8vw,42px); font-weight: 400; line-height: 1.16; letter-spacing: -.035em; transform: translateY(var(--rise,20vh)); }
.fjord { --final: #213e55; --ghost: white; --accent-ink: #478dab; position: relative; display: grid; grid-template-columns: 58.3% 41.7%; min-height: 100svh; color: #213e55; }
.fjord-copy { margin-left: var(--gut); border-left: 1px solid #b8d1d7; }
.fjord-copy h2 { padding: 21svh 20px 0 6.2vw; font-size: clamp(29px,3.15vw,48px); font-weight: 400; line-height: 1.08; letter-spacing: -.035em; }
.fjord-row { margin-top: 6.4svh; padding: 3svh 6vw 0 6.2vw; border-top: 1px solid #b8d1d7; display: grid; grid-template-columns: 1fr 1.05fr; gap: 24px; }
.fjord-row h3 { font-size: clamp(17px,1.4vw,21px); font-weight: 400; }
.fjord-row p { color: #476478; font-size: clamp(14px,1.1vw,16px); line-height: 1.45; max-width: 23em; }
.fjord-row strong { display: block; margin-bottom: 6px; color: #25465c; font-weight: 500; }
.fjord-photo { position: relative; overflow: hidden; }
.fjord-art { width: 100%; height: 100%; position: absolute; inset: 0; background:
    radial-gradient(ellipse at 73% 22%, #fff3d0 0%, transparent 30%),
    linear-gradient(155deg, transparent 48%, #5f8794 48.2%, transparent 72%),
    linear-gradient(24deg, #244c63 28%, transparent 28.3%),
    linear-gradient(155deg, #dce9e8 8%, #b8d8d9 51%, #4d8295 52%, #183d54 100%);
  transform-origin: 50% 60%; transform: scale(var(--zoom,1)); }
#login { position: relative; }
@media (prefers-reduced-motion: no-preference) {
  .feature-index li, .tagline, .primary-start { animation: rise-in .72s var(--ease) backwards; animation-delay: var(--wait,.9s); }
  @keyframes rise-in { from { opacity: 0; transform: translateY(12px); } }
  .fjord-row { opacity: 0; transform: translateY(14px); transition: opacity .65s, transform .65s var(--ease); }
  .fjord.arrived .fjord-row { opacity: 1; transform: none; }
}
@media (max-width: 820px) {
  .welcome-nav { inset: 12px var(--gut) auto; height: 52px; padding-left: 15px; }
  .scene-links { display: none; }
  .nav-action.expanded, .nav-action .start { width: 106px; }
  .opening { min-height: 510px; }
  .opening h1 { top: 19%; font-size: clamp(30px,7.6vw,48px); }
  .tagline { top: 42%; }
  .feature-index { inset: 52% var(--gut) 22%; }
  .feature-index li { flex-direction: column; gap: 5px; font-size: 12px; }
  .feature-index li:nth-child(4n+1) { border-left: 0; }
  .primary-start { height: 51px; bottom: 6%; font-size: 15px; }
  .primary-start i { width: 36px; height: 36px; margin-top: -18px; }
  .narrative h2 { font-size: clamp(19px,4.6vw,27px); line-height: 1.4; text-wrap: balance; }
  .fjord { grid-template-columns: 1fr; }
  .fjord-copy h2 { padding-top: max(100px,16svh); }
  .fjord-row { grid-template-columns: 1fr; gap: 12px; padding-bottom: 36px; }
  .fjord-photo { min-height: 64svh; }
}
@media (prefers-reduced-motion: reduce) {
  .narrative { height: auto; margin: 0; }
  .narrative-pin { position: relative; height: 70svh; }
  .narrative h2, .fjord-art { transform: none; }
  .story-anchor { top: 0; }
  .nav-action, .nav-action .start > span, .start i::before, .start .el-icon { transition: none; }
}
</style>
