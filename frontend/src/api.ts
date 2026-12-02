import axios, { AxiosError } from 'axios'

export const api = axios.create({
  baseURL: '/api',
  timeout: 30000,
})

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('studymate-token')
  if (token) config.headers.Authorization = 'Bearer ' + token
  return config
})

api.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error.response?.status
    const action = error.config?.url
    const publicAuth = ['/auth/login', '/auth/register', '/auth/me'].includes(action)
    const requestToken = error.config?.headers?.Authorization
    if (status === 401 && !publicAuth && requestToken === 'Bearer ' + localStorage.getItem('studymate-token')) {
      expireSession()
    }
    const message = error.response?.data?.message || '连接暂时中断，请稍后再试'
    return Promise.reject(new AxiosError(message, error.code, error.config, error.request, error.response))
  },
)

export function expireSession() {
  localStorage.removeItem('studymate-token')
  localStorage.removeItem('studymate-user')
  const next = location.pathname + location.search
  location.assign('/login?next=' + encodeURIComponent(next))
}

export type User = { id: number; username: string; email?: string; avatarVersion?: string | null }
export type Goal = {
  id: number
  title: string
  description: string
  startDate: string
  deadline: string
  dailyMinutes: number
  currentLevel: string
  expectedOutcome: string
  status: string
}
export type Task = {
  checklist: { key: string; text: string; done: boolean; pomodoroMinutes?: number }[]
  id: number
  goalId: number
  planId: number
  taskDate: string
  title: string
  description: string
  stage: string
  estimatedMinutes: number
  actualMinutes: number
  priority: string
  status: string
}
export type Plan = {
  id: number
  goalId: number
  version: number
  status: string
  summary: string
  provider: string
  createdAt: string
}
export type Overview = {
  activeGoals: number
  totalTasks: number
  completedTasks: number
  todayTasks: number
  todayCompleted: number
  totalStudyMinutes: number
  weekStudyMinutes: number
  completionRate: number
  week: { date: string; minutes: number; completed: number }[]
}
export type PlanView = { plan: Plan; tasks: Task[]; trace?: string[] }
export type SettingsView = { theme: string; modelId: number | null; defaultModel?: CustomModel }
export type CustomModel = {
  id: number | null
  name: string
  provider: string
  baseUrl: string
  model: string
  protocol: 'openai-compatible' | 'anthropic'
  apiKey: string
  configured: boolean
  active: boolean
  status: string
  updatedAt?: string | null
}
export type ChatAttachment = { id: number; fileName: string; mimeType: string; image: boolean; uploading?: boolean }
export type ChatMessage = {
  id?: number
  role: 'user' | 'assistant'
  content: string
  createdAt?: string
  provider?: string
  attachments?: ChatAttachment[]
  memoryUpdate?: { status: string; message: string }
}
export type MemoryItem = { id: number; title: string; content: string; source: 'AI' | 'CUSTOM'; createdAt: string; updatedAt: string }
export type MemoryDraft = { title: string; content: string }
export type MemoryPage = {
  items: MemoryItem[]
  status: { status: string; error?: string; updatedAt?: string }
  conversationCount: number
}

export function errorText(error: unknown) {
  return error instanceof Error ? error.message : '请求没有完成'
}

type StreamMessage =
  | { type: 'status'; step: string; message: string }
  | { type: 'result'; data: any }
  | { type: 'error'; message: string }

export async function streamPost<T>(
  path: string,
  body: unknown,
  onStatus: (message: string, step: string) => void,
): Promise<T> {
  const token = localStorage.getItem('studymate-token')
  const headers: Record<string, string> = { 'Content-Type': 'application/json' }
  if (token) headers.Authorization = 'Bearer ' + token
  // Give the server's 300-second SSE timeout time to deliver its final event.
  const controller = new AbortController()
  let timedOut = false
  const timer = window.setTimeout(() => {
    timedOut = true
    controller.abort()
  }, 305_000)
  const timeoutMessage = '响应超时，请稍后重试'
  try {
    let response: Response
    try {
      response = await fetch('/api' + path, {
        method: 'POST',
        headers,
        body: JSON.stringify(body),
        signal: controller.signal,
      })
    } catch (error) {
      if (timedOut) throw new Error(timeoutMessage)
      throw error
    }
    if (response.status === 401) {
      if (token && token === localStorage.getItem('studymate-token')) expireSession()
      throw new Error('登录已失效，请重新登录')
    }
    if (!response.ok) {
      let message = 'Agent 请求失败'
      try {
        const value = await response.json()
        message = value.message || value.detail || message
      } catch {}
      throw new Error(message)
    }
    if (!response.body) throw new Error('浏览器未能建立实时状态流')
    const reader = response.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''
    let result: T | undefined
    let streamError = ''
    try {
      while (true) {
        const { value, done } = await reader.read()
        buffer += decoder.decode(value || new Uint8Array(), { stream: !done })
        const events = buffer.split(/\r?\n\r?\n/)
        buffer = events.pop() || ''
        for (const eventText of events) {
          let name = 'message'
          const data: string[] = []
          for (const line of eventText.split(/\r?\n/)) {
            if (line.startsWith('event:')) name = line.slice(6).trim()
            if (line.startsWith('data:')) data.push(line.slice(5).trim())
          }
          if (!data.length) continue
          const payload = JSON.parse(data.join('\n'))
          if (name === 'status') onStatus(payload.message || 'Agent 正在处理', payload.step || 'agent')
          if (name === 'result') result = payload as T
          if (name === 'error') streamError = payload.message || 'Agent 执行失败'
        }
        if (done) break
      }
    } catch (error) {
      if (result !== undefined && !streamError) {
        // 结果事件已经收到，但连接被服务端提前关闭：按成功处理
        return result
      }
      throw new Error(streamError || (timedOut ? timeoutMessage : '实时状态流连接中断，请稍后重试'))
    }
    if (streamError) throw new Error(streamError)
    if (result === undefined) throw new Error('Agent 状态流结束，但没有返回结果')
    return result
  } finally {
    window.clearTimeout(timer)
  }
}
