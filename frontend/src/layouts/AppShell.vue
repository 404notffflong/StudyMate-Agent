<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import FocusClock from '@/components/FocusClock.vue'
import { usePomodoro } from '@/composables/usePomodoro'
import { useAuthStore } from '@/stores/auth'
import {
  Aim, Bell, Calendar, ChatDotRound, Collection, DataBoard, List, MoreFilled, Setting, SwitchButton, TrendCharts, UserFilled,
} from '@element-plus/icons-vue'
import WorkspaceWallpaper from '@/components/WorkspaceWallpaper.vue'
import SettingsDialog from '@/components/SettingsDialog.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import { api } from '@/api'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const { connect } = usePomodoro()
watch(() => auth.user?.id, connect, { immediate: true })
const menuOpen = ref(false)
const sidebarCollapsed = ref(localStorage.getItem('studymate-sidebar-collapsed') === '1')
const settingsOpen = ref(false)
const accountOpen = ref(false)
const isMobile = ref(window.matchMedia('(max-width: 760px)').matches)
const accountButton = ref<HTMLButtonElement | null>(null)
const accountMenu = ref<HTMLElement | null>(null)
const navigationButton = ref<HTMLButtonElement | null>(null)
const accountMenuStyle = ref<Record<string, string>>({})
const navigationExpanded = computed(() => isMobile.value ? menuOpen.value : !sidebarCollapsed.value)
const navigationLabel = computed(() => navigationExpanded.value ? '收起侧边导航' : '展开侧边导航')
const navigationGroups = [
  { label: '学习管理', links: [
    { path: '/dashboard', label: '今日概览', icon: DataBoard },
    { path: '/goals', label: '学习目标', icon: Aim },
    { path: '/plans', label: '学习计划', icon: Calendar },
    { path: '/tasks', label: '学习任务', icon: List },
  ] },
  { label: '工具与协作', links: [
    { path: '/assistant', label: '学习助手', icon: ChatDotRound },
    { path: '/knowledge', label: '资料知识库', icon: Collection },
    { path: '/groups', label: '学习小组', icon: UserFilled },
    { path: '/review', label: '学习复盘', icon: TrendCharts },
    { path: '/settings', label: '提醒与日历', icon: Bell },
  ] },
]
let mobileMedia: MediaQueryList | null = null
const groupsUnread = ref(0)
let groupsPollTimer: number | undefined

async function refreshGroupsUnread() {
  try {
    const { data } = await api.get<Array<{ unreadCount?: number }>>('/groups')
    groupsUnread.value = (data || []).reduce((sum, item) => sum + (item.unreadCount || 0), 0)
  } catch { /* 静默：未登录或无小组时保持为 0 */ }
}

function syncNavigationMode() {
  if (!mobileMedia) return
  isMobile.value = mobileMedia.matches
  if (!isMobile.value) menuOpen.value = false
  closeAccount(false)
}
function toggleNavigation() {
  closeAccount(false)
  if (isMobile.value) menuOpen.value = !menuOpen.value
  else {
    sidebarCollapsed.value = !sidebarCollapsed.value
    localStorage.setItem('studymate-sidebar-collapsed', sidebarCollapsed.value ? '1' : '0')
  }
}
function closeMobileNavigation() { if (isMobile.value) menuOpen.value = false }
function closeAccount(restoreFocus = false) {
  if (!accountOpen.value) return
  accountOpen.value = false
  if (restoreFocus) nextTick(() => accountButton.value?.focus())
}
function positionAccountMenu() {
  if (!accountOpen.value || !accountButton.value) return
  const rect = accountButton.value.getBoundingClientRect()
  const width = Math.min(232, window.innerWidth - 16)
  const height = accountMenu.value?.offsetHeight || 178
  const left = Math.max(8, Math.min(rect.left, window.innerWidth - width - 8))
  const above = rect.top - height - 10
  const below = rect.bottom + 10
  const top = above >= 8 ? above : Math.max(8, Math.min(below, window.innerHeight - height - 8))
  accountMenuStyle.value = { left: `${Math.round(left)}px`, top: `${Math.round(top)}px`, width: `${width}px` }
}
function toggleAccount() {
  if (accountOpen.value) { closeAccount(true); return }
  accountOpen.value = true
  nextTick(() => {
    positionAccountMenu()
    accountMenu.value?.querySelector<HTMLButtonElement>('[role="menuitem"]')?.focus()
  })
}
function onAccountKeydown(event: KeyboardEvent) {
  const items = Array.from(accountMenu.value?.querySelectorAll<HTMLButtonElement>('[role="menuitem"]:not(:disabled)') || [])
  if (!items.length) return
  const current = items.indexOf(document.activeElement as HTMLButtonElement)
  let next = current
  if (event.key === 'ArrowDown') next = (current + 1 + items.length) % items.length
  else if (event.key === 'ArrowUp') next = (current - 1 + items.length) % items.length
  else if (event.key === 'Home') next = 0
  else if (event.key === 'End') next = items.length - 1
  else return
  event.preventDefault()
  items[next]?.focus()
}
function onDocumentPointerDown(event: PointerEvent) {
  if (!accountOpen.value) return
  const target = event.target as Node
  if (accountMenu.value?.contains(target) || accountButton.value?.contains(target)) return
  closeAccount(false)
}
function onDocumentKeydown(event: KeyboardEvent) {
  if (event.key !== 'Escape') return
  if (accountOpen.value) {
    event.preventDefault(); closeAccount(true)
  } else if (isMobile.value && menuOpen.value && !settingsOpen.value) {
    event.preventDefault(); menuOpen.value = false
    nextTick(() => navigationButton.value?.focus())
  }
}
function openSettings() { closeAccount(false); settingsOpen.value = true }
function closeSettings() { settingsOpen.value = false; nextTick(() => accountButton.value?.focus()) }
async function confirmLogout() {
  closeAccount(false)
  try {
    await ElMessageBox.confirm('退出后需要重新登录才能继续查看学习数据。', '确认退出登录', {
      confirmButtonText: '退出登录', cancelButtonText: '取消', type: 'warning',
    })
  } catch { accountButton.value?.focus(); return }
  try { await auth.signOut() } finally { await router.replace('/') }
}

async function switchAccount() {
  closeAccount(false)
  try { await auth.signOut() } finally { await router.replace('/login') }
}

onMounted(() => {
  mobileMedia = window.matchMedia('(max-width: 760px)')
  syncNavigationMode()
  mobileMedia.addEventListener('change', syncNavigationMode)
  document.addEventListener('pointerdown', onDocumentPointerDown)
  document.addEventListener('keydown', onDocumentKeydown)
  window.addEventListener('resize', positionAccountMenu)
  window.addEventListener('scroll', positionAccountMenu, true)
  if (auth.token) {
    void refreshGroupsUnread()
    groupsPollTimer = window.setInterval(() => { if (!document.hidden) void refreshGroupsUnread() }, 20000)
  }
})
onBeforeUnmount(() => {
  mobileMedia?.removeEventListener('change', syncNavigationMode)
  document.removeEventListener('pointerdown', onDocumentPointerDown)
  document.removeEventListener('keydown', onDocumentKeydown)
  window.removeEventListener('resize', positionAccountMenu)
  window.removeEventListener('scroll', positionAccountMenu, true)
  if (groupsPollTimer) window.clearInterval(groupsPollTimer)
})
</script>

<template>
  <div class="app-shell" :class="{ 'sidebar-collapsed': !navigationExpanded, 'assistant-route': route.path === '/assistant' }">
    <Transition name="mobile-overlay">
      <div v-if="isMobile && menuOpen" class="mobile-scrim" aria-hidden="true" @click="menuOpen = false"></div>
    </Transition>
    <aside id="studymate-sidebar" class="sidebar" :class="{ 'sidebar-open': menuOpen }" :inert="settingsOpen">
      <div class="rail-heading">
        <button ref="navigationButton" type="button" class="rail-toggle" :aria-label="navigationLabel" :title="navigationLabel" aria-controls="workspace-links" :aria-expanded="navigationExpanded" @click="toggleNavigation">
          <svg width="21" height="21" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" aria-hidden="true"><rect x="3" y="4.5" width="18" height="15" rx="3"/><path d="M9 5v14"/></svg>
          <span aria-hidden="true">收起边栏</span>
        </button>
      </div>
      <nav id="workspace-links" class="main-nav" aria-label="学习工作台导航">
        <div v-for="group in navigationGroups" :key="group.label" class="nav-group">
          <p class="side-label">{{ group.label }}</p>
          <RouterLink v-for="link in group.links" :key="link.path" :to="link.path" class="nav-link" :aria-label="link.label" :title="navigationExpanded ? undefined : link.label" @click="closeMobileNavigation">
            <el-icon><component :is="link.icon" /></el-icon>
            <span>{{ link.label }}</span>
            <span v-if="link.path === '/groups' && groupsUnread" class="nav-badge" :title="groupsUnread + ' 条未读群消息'">{{ groupsUnread > 99 ? '99+' : groupsUnread }}</span>
          </RouterLink>
        </div>
      </nav>
      <div class="sidebar-bottom">
        <div class="account-area">
          <button ref="accountButton" type="button" class="account-trigger" title="账户菜单" aria-label="账户菜单" aria-controls="studymate-account-menu" :aria-expanded="accountOpen" @click="toggleAccount">
            <UserAvatar :size="35" :rounded="false" />
            <span class="account-trigger-copy"><strong>{{ auth.user?.username || '学习者' }}</strong></span>
            <el-icon class="account-more"><MoreFilled /></el-icon>
          </button>
        </div>
      </div>
    </aside>

    <Teleport to="body">
      <Transition name="account-float">
      <div v-if="accountOpen" id="studymate-account-menu" ref="accountMenu" class="account-menu-teleported" :style="accountMenuStyle" role="menu" aria-label="账户菜单" @keydown="onAccountKeydown">
        <div class="account-menu-user"><UserAvatar :size="36" :rounded="false" /><div><strong>{{ auth.user?.username || '学习者' }}</strong></div></div>
        <button type="button" role="menuitem" @click="openSettings"><el-icon><Setting /></el-icon><span>设置</span></button>
        <button type="button" role="menuitem" @click="switchAccount"><el-icon><UserFilled /></el-icon><span>切换账号</span></button>
        <button type="button" role="menuitem" class="account-logout" @click="confirmLogout"><el-icon><SwitchButton /></el-icon><span>退出登录</span></button>
      </div>
      </Transition>
    </Teleport>

    <main class="main-area" :inert="settingsOpen || (isMobile && menuOpen)">
      <WorkspaceWallpaper />
      <section class="page-content">
        <RouterView />
      </section>
    </main>
    <FocusClock />
    <SettingsDialog :visible="settingsOpen" initial-section="profile" @close="closeSettings" />
  </div>
</template>

<style scoped>
.workspace-atmo{display:none}.nav-assistant-avatar{flex:0 0 20px}.navigation-toggle{display:inline-flex;align-items:center;justify-content:center;gap:7px;min-height:36px;margin-right:16px;padding:7px 10px;border:1px solid var(--line);border-radius:8px;color:var(--text-secondary);background:var(--surface);font-size:13px;white-space:nowrap}.navigation-toggle:hover{color:var(--accent-strong);border-color:var(--accent);background:var(--accent-soft)}.sidebar{background:var(--surface);backdrop-filter:none}.account-area{padding:12px 0 0;border-top:1px solid var(--line)}.account-trigger{display:flex;align-items:center;gap:9px;width:100%;min-width:0;padding:5px;border:0;border-radius:10px;color:var(--text-secondary);background:transparent;text-align:left}.account-trigger:hover,.account-trigger[aria-expanded='true']{background:var(--surface-raised)}.account-trigger[aria-expanded='true']{outline:2px solid var(--accent);outline-offset:1px}.account-trigger-copy{min-width:0;flex:1}.account-trigger-copy strong,.account-trigger-copy small{display:block;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.account-trigger-copy strong{color:var(--ink);font-size:13px;font-weight:500}.account-trigger-copy small{margin-top:2px;color:var(--muted);font-size:11px}.account-menu-teleported{position:fixed;z-index:80;padding:7px;border:1px solid var(--line);border-radius:12px;background:var(--surface);box-shadow:0 14px 36px rgba(11,29,58,.18);color:var(--ink)}.account-menu-user{display:flex;align-items:center;gap:10px;padding:9px 9px 12px;margin-bottom:5px;border-bottom:1px solid var(--line)}.account-menu-user>div{min-width:0}.account-menu-user strong,.account-menu-user small{display:block;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.account-menu-user strong{color:var(--ink);font-size:14px}.account-menu-user small{margin-top:2px;color:var(--muted);font-size:12px}.account-menu-teleported button{display:flex;align-items:center;gap:10px;width:100%;min-height:38px;padding:8px 10px;border:0;border-radius:7px;color:var(--text-secondary);background:transparent;text-align:left;font-size:14px}.account-menu-teleported button:hover,.account-menu-teleported button:focus-visible{color:var(--ink);background:var(--surface-raised)}.account-menu-teleported button.account-logout{color:var(--negative)}.app-shell.assistant-route{height:100dvh;min-height:0;overflow:hidden}.app-shell.assistant-route .main-area{height:100dvh;min-height:0}.app-shell.assistant-route .page-content{display:flex;flex:1 1 auto;width:100%;max-width:none;min-height:0;margin:0;padding:0;overflow:hidden}.app-shell.assistant-route .app-footer{display:none}
@media(max-width:760px){.navigation-toggle{margin-right:10px}.navigation-toggle span{display:none}}
@media(max-width:520px){.today-date{display:none}.breadcrumb>span:first-child,.crumb-separator{display:none}}
</style>
