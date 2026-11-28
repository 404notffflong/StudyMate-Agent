import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

// 滚动位置由 App.vue 在路由切换时统一管理，关掉浏览器的自动恢复，避免前进/后退时把页面又拽回旧位置
if ('scrollRestoration' in history) history.scrollRestoration = 'manual'

const staticDemo = import.meta.env.MODE === 'pages'
const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: staticDemo ? [
    { path: '/', component: () => import('@/components/StaticPreview.vue'), meta: { title: 'StudyMate 学习工作台' } },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ] : [
    { path: '/', component: () => import('@/views/LandingView.vue'), meta: { public: true, title: 'StudyMate · 你的 AI 学习搭档' } },
    { path: '/login', component: () => import('@/views/AuthView.vue'), meta: { guest: true } },
    { path: '/register', component: () => import('@/views/AuthView.vue'), meta: { guest: true } },
    { path: '/memories', component: () => import('@/views/MemoryView.vue'), meta: { title: 'AI 记忆' } },
    {
      path: '/app',
      component: () => import('@/layouts/AppShell.vue'),
      children: [
        { path: '', redirect: '/dashboard' },
        { path: '/dashboard', component: () => import('@/views/DashboardView.vue'), meta: { title: '今日概览' } },
        { path: '/goals', component: () => import('@/views/GoalsView.vue'), meta: { title: '学习目标' } },
        { path: '/plans', component: () => import('@/views/PlansView.vue'), meta: { title: '学习计划' } },
        { path: '/tasks', component: () => import('@/views/TasksView.vue'), meta: { title: '学习任务' } },
        { path: '/groups', component: () => import('@/views/GroupView.vue'), meta: { title: '学习小组' } },
        { path: '/assistant', component: () => import('@/views/AssistantView.vue'), meta: { title: '学习助手' } },
        { path: '/knowledge', component: () => import('@/views/KnowledgeView.vue'), meta: { title: '资料知识库' } },
        { path: '/review', component: () => import('@/views/ReviewView.vue'), meta: { title: '学习复盘' } },
        { path: '/settings', component: () => import('@/views/SettingsView.vue'), meta: { title: '提醒与日历' } },
      ],
    },
    { path: '/:pathMatch(.*)*', redirect: '/' },
  ],
})

router.beforeEach(async (to) => {
  if (staticDemo) return true
  const auth = useAuthStore()
  await auth.bootstrap()
  if (to.meta.public) return true
  if (!to.meta.guest && !auth.token) return { path: '/login', query: { next: to.fullPath } }
  if (to.meta.guest && auth.token) return '/dashboard'
})

export default router
