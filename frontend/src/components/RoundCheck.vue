<script setup lang="ts">
defineProps<{ checked: boolean; disabled?: boolean }>()
</script>

<template>
  <button type="button" class="round-check" role="checkbox" :aria-checked="checked" :disabled="disabled">
    <svg viewBox="0 0 24 24" aria-hidden="true">
      <circle cx="12" cy="12" r="11" class="check-ring" />
      <path d="M6.5 12.8L9.8 16" class="check-mark check-mark-short" />
      <path d="M9.8 16L17.5 8.2" class="check-mark check-mark-long" />
    </svg>
  </button>
</template>

<style scoped>
.round-check {
  flex: none;
  width: 22px;
  height: 22px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
}
.round-check svg { display:block; width:100%; height:100%; }
.check-ring { fill:var(--surface); stroke:var(--line-strong); stroke-width:1.6; transition:fill .18s ease,stroke .18s ease; }
.round-check:hover:not(:disabled) .check-ring { stroke:var(--text-secondary); }
.round-check[aria-checked="true"] .check-ring { fill:#141414; stroke:#141414; }
.check-mark { fill:none; stroke:#fff; stroke-width:3.2; stroke-linecap:round; stroke-linejoin:round; }
.check-mark-short { stroke-dasharray:6; stroke-dashoffset:6; transition:stroke-dashoffset .14s ease-out; }
.check-mark-long { stroke-dasharray:13; stroke-dashoffset:13; transition:stroke-dashoffset .2s ease-out .12s; }
.round-check[aria-checked="true"] .check-mark { stroke-dashoffset:0; }
.round-check:focus-visible { outline:2px solid var(--accent); outline-offset:2px; }
@media (prefers-reduced-motion: reduce) {
  .check-ring,.check-mark { transition:none; }
}
</style>
