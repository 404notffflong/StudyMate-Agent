import { ref } from 'vue'
import type { Router } from 'vue-router'

const key = 'studymate-appearance'
export type ThemePreference = 'light' | 'dark' | 'system'
const saved = localStorage.getItem(key) || localStorage.getItem('studymate-theme')
export const preference = ref<ThemePreference>(saved === 'dark' || saved === 'system' ? saved : 'light')
const system = window.matchMedia('(prefers-color-scheme: dark)')
let workspace = false

function apply() {
  const dark = workspace && (preference.value === 'dark' || (preference.value === 'system' && system.matches))
  document.documentElement.dataset.theme = dark ? 'dark' : 'light'
  document.documentElement.classList.toggle('dark', dark)
  document.documentElement.style.colorScheme = dark ? 'dark' : 'light'
}

export function setTheme(value: ThemePreference) {
  preference.value = value
  localStorage.setItem(key, value)
  apply()
}

export function bootTheme(router: Router) {
  apply()
  router.afterEach(to => {
    workspace = to.matched.some(record => record.path === '/app') || to.path === '/memories'
    apply()
  })
  system.addEventListener('change', apply)
}
