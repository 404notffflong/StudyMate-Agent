import { effectScope, ref, watch } from 'vue'
import { api } from '@/api'
import { useAuthStore } from '@/stores/auth'

const avatarUrl = ref('')
const watchedStores = new WeakSet<object>()
let objectUrl = ''
let requestSequence = 0

function clearAvatar() {
  if (objectUrl) URL.revokeObjectURL(objectUrl)
  objectUrl = ''
  avatarUrl.value = ''
}

async function loadAvatar() {
  const sequence = ++requestSequence
  try {
    const { data } = await api.get('/auth/avatar', { responseType: 'blob' })
    if (sequence !== requestSequence) return
    const nextUrl = URL.createObjectURL(data)
    if (objectUrl) URL.revokeObjectURL(objectUrl)
    objectUrl = nextUrl
    avatarUrl.value = nextUrl
  } catch {
    if (sequence === requestSequence) clearAvatar()
  }
}

export function useUserAvatar() {
  const auth = useAuthStore()
  if (!watchedStores.has(auth)) {
    watchedStores.add(auth)
    effectScope(true).run(() => watch(
      () => [auth.token, auth.user?.id, auth.user?.avatarVersion],
      ([token, userId, avatarVersion]) => {
        requestSequence += 1
        clearAvatar()
        if (token && userId && avatarVersion) void loadAvatar()
      },
      { immediate: true },
    ))
  }
  return { avatarUrl, refreshAvatar: loadAvatar }
}
