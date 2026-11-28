<script setup lang="ts">
withDefaults(defineProps<{ size?: number }>(), { size: 32 })
</script>

<template>
  <svg class="studymate-avatar" :width="size" :height="size" viewBox="0 0 22 22" aria-hidden="true">
    <circle cx="11" cy="11" r="11" fill="#2563eb" />
    <path d="M5 10.2c2.3-1.6 4.7-1.6 7 0s4.7 1.6 7 0" stroke="#fff" stroke-width="1.8" stroke-linecap="round" fill="none" />
    <path d="M5 14.2c2.3-1.6 4.7-1.6 7 0s4.7 1.6 7 0" stroke="#fff" stroke-width="1.8" stroke-linecap="round" fill="none" />
  </svg>
</template>

<style scoped>
.studymate-avatar{display:block;flex:0 0 auto;border-radius:50%}
</style>
