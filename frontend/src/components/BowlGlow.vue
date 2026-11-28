<template>
  <div class="atmo" :class="{ fixed: scroll }"><canvas ref="bgCanvas" :class="{ arrive: scroll && !instant }" width="96" height="60" aria-hidden="true"></canvas></div>
</template>

<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'

const props = withDefaults(defineProps<{ scroll?: boolean; instant?: boolean }>(), { scroll: false, instant: false })
const bgCanvas = ref<HTMLCanvasElement>()

type RGB = [number, number, number]
const WHITE: RGB = [255, 255, 255]
const RIM: RGB = [210, 218, 255]
const CORE: RGB = [143, 213, 241]

const clamp01 = (v: number) => Math.max(0, Math.min(1, v))
const smooth = (v: number) => { const x = clamp01(v); return x * x * (3 - 2 * x) }
const mix = (a: RGB, b: RGB, t: number): RGB => [a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t]

const KEYS = [
  { q: 0, tip: 0.30, half: 0.34, soft: 0.22 },
  { q: 0.03, tip: 0.45, half: 0.38, soft: 0.26 },
  { q: 0.08, tip: 0.65, half: 0.38, soft: 0.22 },
  { q: 0.18, tip: 0.80, half: 0.38, soft: 0.22 },
  { q: 0.40, tip: 0.95, half: 0.38, soft: 0.19 },
  { q: 0.66, tip: 1.05, half: 0.46, soft: 0.16 },
  { q: 0.87, tip: 1.05, half: 0.66, soft: 0.13 },
  { q: 1.15, tip: 1.10, half: 0.59, soft: 0.18 },
  { q: 1.43, tip: 0.98, half: 0.61, soft: 0.19 },
  { q: 1.8, tip: 0.87, half: 0.53, soft: 0.21 },
  { q: 2.45, tip: 0.63, half: 0.43, soft: 0.22 },
  { q: 3.12, tip: 0.84, half: 0.54, soft: 0.22 },
  { q: 3.78, tip: 0.67, half: 0.48, soft: 0.24 },
  { q: 4.75, tip: 0.49, half: 0.39, soft: 0.25 },
]

function scrollPosition() {
  const viewport = window.innerHeight
  const scrolled = Math.max(0, window.scrollY / viewport)
  const max = Math.max(0, document.documentElement.scrollHeight / viewport - 1)
  const bend = Math.min(0.87, max / 2)
  if (scrolled <= bend || max <= bend) return scrolled

  // Keep the original entrance timing, then fit the remaining shapes to the page length.
  const progress = clamp01((scrolled - bend) / (max - bend))
  const end = KEYS[KEYS.length - 1].q
  return bend + progress * (end - bend)
}

function bowlTargets(q: number) {
  if (q <= KEYS[0].q) return { ...KEYS[0] }
  for (let i = 1; i < KEYS.length; i++) {
    if (q <= KEYS[i].q) {
      const a = KEYS[i - 1]
      const b = KEYS[i]
      const t = (q - a.q) / (b.q - a.q)
      return { tip: a.tip + (b.tip - a.tip) * t, half: a.half + (b.half - a.half) * t, soft: a.soft + (b.soft - a.soft) * t }
    }
  }
  return { ...KEYS[KEYS.length - 1] }
}

let frame = 0
let invalidate: (() => void) | undefined
const motion = window.matchMedia('(prefers-reduced-motion: reduce)')

onMounted(() => {
  const canvas = bgCanvas.value!
  const ctx = canvas.getContext('2d', { alpha: false })
  if (!ctx) return
  const { width, height } = canvas
  const image = ctx.createImageData(width, height)
  const palette = Array.from({ length: 256 }, (_, i) => {
    const g = i / 255
    return g < .38 ? mix(WHITE, RIM, smooth(g / .38)) : mix(RIM, CORE, smooth((g - .38) / .62))
  })
  let previousQ = -1
  let previousAspect = 0

  function draw() {
    frame = 0
    const aspect = window.innerWidth / window.innerHeight
    const target = props.scroll && !motion.matches ? scrollPosition() : 0
    const easing = previousQ >= 0 && !motion.matches && Math.abs(target - previousQ) > .001
    const q = easing ? previousQ + (target - previousQ) * .2 : target
    if (q === previousQ && aspect === previousAspect) return
    previousQ = q
    previousAspect = aspect
    const { tip, half, soft } = bowlTargets(q)
    const wall = (y: number) => half * aspect * Math.pow(Math.max(0, 1 - y / tip), .72)
    const segments = Array.from({ length: 48 }, (_, i) => {
      const dy = (tip + .3) / 48
      const y = -.3 + i * dy
      const x = wall(y)
      const dx = wall(y + dy) - x
      return { x, y, dx, dy, length2: dx * dx + dy * dy }
    })
    // The bowl is symmetric. Rasterise one half into a complete image before presenting it.
    for (let row = 0; row < height; row++) {
      const y = (row + .5) / height
      const edge = wall(y)
      for (let col = 0; col < width / 2; col++) {
        const x = (.5 - (col + .5) / width) * aspect
        let distance2 = Infinity
        for (const segment of segments) {
          const rx = x - segment.x
          const ry = y - segment.y
          const u = clamp01((rx * segment.dx + ry * segment.dy) / segment.length2)
          distance2 = Math.min(distance2, (rx - u * segment.dx) ** 2 + (ry - u * segment.dy) ** 2)
        }
        const signed = (y < tip && x < edge ? -1 : 1) * Math.sqrt(distance2) - .25
        const rgb = palette[Math.round(255 * (1 - smooth((signed + soft) / (2 * soft))))]
        const left = (row * width + col) * 4
        const right = (row * width + width - 1 - col) * 4
        for (let c = 0; c < 3; c++) image.data[left + c] = image.data[right + c] = rgb[c]
        image.data[left + 3] = image.data[right + 3] = 255
      }
    }
    ctx!.putImageData(image, 0, 0)
    if (easing) frame = requestAnimationFrame(draw)
  }

  invalidate = () => { if (!frame) frame = requestAnimationFrame(draw) }
  draw()
  if (props.scroll) window.addEventListener('scroll', invalidate, { passive: true })
  window.addEventListener('resize', invalidate)
  motion.addEventListener('change', invalidate)
})

onUnmounted(() => {
  cancelAnimationFrame(frame)
  if (!invalidate) return
  window.removeEventListener('scroll', invalidate)
  window.removeEventListener('resize', invalidate)
  motion.removeEventListener('change', invalidate)
})
</script>

<style scoped>
.atmo { position: absolute; inset: 0; pointer-events: none; overflow: hidden; background: white; }
.atmo.fixed { position: fixed; }
.atmo canvas { width: 100%; height: 100%; display: block; }
@media (prefers-reduced-motion: no-preference) {
  .arrive { animation: bowl-arrive 1.15s cubic-bezier(.32,.03,.22,1) both; }
  @keyframes bowl-arrive { from { transform: translateY(-77%); } to { transform: translateY(0); } }
}
</style>
