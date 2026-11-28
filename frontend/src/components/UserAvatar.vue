<script setup lang="ts">
import { computed } from 'vue'
import { useAuthStore } from '@/stores/auth'
import { useUserAvatar } from '@/avatar'

const props = withDefaults(defineProps<{ size?: number; rounded?: boolean }>(), { size: 32, rounded: true })
const auth = useAuthStore()
const { avatarUrl } = useUserAvatar()
const initial = computed(() => (auth.user?.username || '学').trim().slice(0, 1).toUpperCase())
const style = computed(() => ({
  width: `${props.size}px`,
  height: `${props.size}px`,
  borderRadius: props.rounded ? '50%' : `${Math.max(7, Math.round(props.size * 0.25))}px`,
  fontSize: `${Math.max(12, Math.round(props.size * 0.4))}px`,
}))
</script>

<template>
  <span class="user-avatar" :style="style" aria-hidden="true">
    <img v-if="avatarUrl" :src="avatarUrl" alt="" />
    <span v-else>{{ initial }}</span>
  </span>
</template>

<style scoped>
.user-avatar{display:grid;place-items:center;flex:0 0 auto;overflow:hidden;color:var(--accent-strong);background:var(--accent-soft);font-weight:600;line-height:1}.user-avatar img{display:block;width:100%;height:100%;object-fit:cover}
</style>
