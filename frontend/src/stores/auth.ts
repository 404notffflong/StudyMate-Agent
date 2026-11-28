import { defineStore } from 'pinia'
import { ref } from 'vue'
import { api, type User } from '@/api'
import { isAxiosError } from 'axios'

function readSavedUser(): User | null {
  try { return JSON.parse(localStorage.getItem('studymate-user') || 'null') }
  catch { return null }
}

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem('studymate-token') || '')
  const user = ref<User | null>(token.value ? readSavedUser() : null)
  let checked = false
  let checking: Promise<void> | null = null

  async function bootstrap() {
    if (checked) return
    if (!token.value) {
      checked = true
      return
    }
    if (!checking) {
      const attemptedToken = token.value
      checking = api.get<User>('/auth/me', { timeout: 5000 }).then(({ data }) => {
        if (attemptedToken !== token.value) return
        updateUser(data)
        checked = true
      }).catch((error: unknown) => {
        if (attemptedToken !== token.value || !isAxiosError(error)) return
        if (error.response?.status === 401 || error.response?.status === 403) clearSession()
      }).finally(() => {
        checking = null
      })
    }
    await checking
  }

  async function signIn(username: string, password: string) {
    const { data } = await api.post('/auth/login', { username, password })
    accept(data.token, data.user)
  }

  async function register(payload: { username: string; password: string; email?: string }) {
    const { data } = await api.post('/auth/register', payload)
    accept(data.token, data.user)
  }

  async function signOut() {
    try {
      await api.post('/auth/logout')
    } finally {
      clearSession()
    }
  }

  function clearSession() {
    token.value = ''
    user.value = null
    localStorage.removeItem('studymate-token')
    localStorage.removeItem('studymate-user')
    checked = false
  }

  function accept(newToken: string, newUser: User) {
    token.value = newToken
    updateUser(newUser)
    localStorage.setItem('studymate-token', newToken)
    checked = true
  }

  function updateUser(newUser: User) {
    user.value = newUser
    localStorage.setItem('studymate-user', JSON.stringify(newUser))
  }

  return { token, user, bootstrap, signIn, register, signOut, updateUser }
})
