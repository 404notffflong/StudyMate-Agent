<script setup lang="ts">
import { computed, ref, watch } from 'vue'

const props = defineProps<{ value: string }>()
const previous = ref(props.value)
watch(() => props.value, (_, old) => { previous.value = old })
const flipping = computed(() => previous.value !== props.value)
</script>

<template>
  <div class="flip-block" aria-hidden="true">
    <div class="half upper"><span>{{ value }}</span></div>
    <div class="half lower"><span>{{ value }}</span></div>
    <template v-if="flipping">
      <div :key="'out'+value" class="half upper outgoing"><span>{{ previous }}</span></div>
      <div :key="'in'+value" class="half lower incoming"><span>{{ value }}</span></div>
    </template>
  </div>
</template>

<style scoped>
.flip-block { position:relative; aspect-ratio:1.16; min-width:0; border-radius:clamp(14px,3vw,38px); perspective:1000px; }
.half { position:absolute; inset-inline:0; height:50%; overflow:hidden; backface-visibility:hidden; color:#e9e9eb; background:#262629; }
.half span { position:absolute; inset-inline:0; height:200%; display:grid; place-items:center; font-size:clamp(54px,19vw,310px); font-weight:750; font-variant-numeric:tabular-nums; line-height:1; }
.upper { top:0; border-radius:inherit; border-bottom-left-radius:0; border-bottom-right-radius:0; border-bottom:1px solid #111; transform-origin:50% 100%; }
.lower { bottom:0; border-radius:inherit; border-top-left-radius:0; border-top-right-radius:0; background:#222225; border-top:1px solid #111; transform-origin:50% 0; }
.upper span { top:0; } .lower span { bottom:0; }
.outgoing { animation:flip-out .25s ease-in both; }
.incoming { animation:flip-in .26s .25s ease-out both; }
@keyframes flip-out { from { transform:rotateX(0); visibility:visible; } to { transform:rotateX(-90deg); visibility:hidden; } }
@keyframes flip-in { from { transform:rotateX(90deg); } to { transform:rotateX(0); } }
@media(prefers-reduced-motion:reduce) { .outgoing,.incoming{display:none} }
</style>
