<script setup lang="ts">
import { nextTick, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'

const router = useRouter()

function scrollToTop() {
  window.scrollTo({ top: 0, left: 0, behavior: 'instant' })
}

const removeNavigationHook = router.afterEach((to, from, failure) => {
  if (failure || to.path === from.path || to.hash) return
  void nextTick(scrollToTop)
})
onBeforeUnmount(removeNavigationHook)
</script>

<template>
  <RouterView />
</template>
