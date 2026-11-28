<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{
  lines: string[]
  intro?: boolean
  accent?: string
}>()

const rows = computed(() => {
  let index = 0
  const total = Array.from(props.lines.join('')).length
  return props.lines.map(line => {
    const start = props.accent ? line.indexOf(props.accent) : -1
    return Array.from(line, (value, column) => ({
      value,
      delay: (index++ / total) * (props.intro ? 880 : 1000),
      accented: start >= 0 && column >= start && column < start + props.accent!.length,
    }))
  })
})
</script>

<template>
  <span class="reveal" :class="{ intro }" aria-hidden="true">
    <span v-for="(row, line) in rows" :key="line" class="reveal-line">
      <span v-for="(letter, i) in row" :key="i" class="letter" :class="{ accented: letter.accented }"
        :style="{ '--delay': letter.delay + 'ms' }">{{ letter.value }}</span>
    </span>
  </span>
</template>

<style scoped>
.reveal-line { display: block; }
.letter { white-space: pre-wrap; }
.accented { --final: #5b7cf0; color: var(--final); }
@media (prefers-reduced-motion: no-preference) {
  .letter { animation: develop 220ms linear both paused; animation-delay: calc(var(--delay) - var(--elapsed, 0ms)); }
  .intro .letter { animation-duration: 380ms; animation-play-state: running; animation-delay: var(--delay); }
  @keyframes develop {
    0% { opacity: 0; color: var(--ghost,white); }
    35% { opacity: .9; color: var(--ghost,white); text-shadow: 0 0 3px currentColor; }
    70% { opacity: 1; color: var(--accent-ink,#3f7cff); text-shadow: none; }
    100% { opacity: 1; color: var(--final,#0b1d3a); }
  }
}
</style>
