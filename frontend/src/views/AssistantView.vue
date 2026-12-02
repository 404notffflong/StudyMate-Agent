<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  CircleClose, Close, Delete, Document, EditPen, Loading, Paperclip, Promotion, Refresh,
} from '@element-plus/icons-vue'
import { api, errorText, type ChatAttachment, type ChatMessage, type CustomModel, type SettingsView } from '@/api'
import { chatHtml } from '@/format'
import { useAuthStore } from '@/stores/auth'
import StudyMateAvatar from '@/components/StudyMateAvatar.vue'
import UserAvatar from '@/components/UserAvatar.vue'

type ChatJob = { id: string; status: 'RUNNING' | 'COMPLETED' | 'FAILED' | 'STOPPED'; reply?: string; provider?: string; error?: string; history: ChatMessage[]; memoryUpdate?: { status: string; message: string } }
const auth = useAuthStore()
const messages = ref<ChatMessage[]>([])
const draft = ref('')
const sending = ref(false)
const stopping = ref(false)
const agentStatus = ref('')
const operationError = ref('')
const editing = ref<{ id: number; text: string } | null>(null)
const editInput = ref<HTMLTextAreaElement | null>(null)
const memoryNotice = ref<{ status: string; message: string } | null>(null)
const followOutput = ref(true)
const scroller = ref<HTMLElement | null>(null)
const composerInput = ref<HTMLTextAreaElement | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const attachments = ref<ChatAttachment[]>([])
const uploading = ref(0)
const previewUrls = ref<Record<number, string>>({})
const settings = ref<SettingsView>({ theme: 'system', modelId: null })
const models = ref<CustomModel[]>([])
const modelPopover = ref()
const activeJobId = ref('')
const prompts = ['帮我把今天的学习安排得更轻松一些', '结合我的进度，给我一个本周复盘', '如果任务延期了，计划会怎么调整？']
let pollTimer: number | undefined

const selectedModel = computed(() => {
  const custom = settings.value.modelId
    ? models.value.find((item) => item.id === settings.value.modelId && item.configured)
    : null
  if (custom) return custom
  return settings.value.defaultModel?.configured ? settings.value.defaultModel : null
})
const selectedModelName = computed(() => {
  if (selectedModel.value?.id == null && selectedModel.value) return selectedModel.value.model
  if (selectedModel.value) return `${selectedModel.value.name} · ${selectedModel.value.model}`
  return settings.value.defaultModel || models.value.length ? '未配置可用模型' : '模型状态读取中'
})
const latestUserMessage = computed(() => messages.value.filter(message => message.role === 'user').at(-1))
const canSend = computed(() => !sending.value && !editing.value && uploading.value === 0 && Boolean(selectedModel.value) && Boolean(draft.value.trim() || attachments.value.length))

function rendered(content: string) { return chatHtml(content) }
function handleScroll() {
  if (!scroller.value) return
  const distance = scroller.value.scrollHeight - scroller.value.scrollTop - scroller.value.clientHeight
  followOutput.value = distance <= 72
}
async function scrollBottom(force = false) {
  if (!force && !followOutput.value) return
  await nextTick()
  if (scroller.value) scroller.value.scrollTo({ top: scroller.value.scrollHeight, behavior: 'instant' })
}
function resizeComposer() {
  const input = composerInput.value
  if (!input) return
  input.style.height = 'auto'
  input.style.height = Math.min(Math.max(input.scrollHeight, 46), 150) + 'px'
  input.style.overflowY = input.scrollHeight > 150 ? 'auto' : 'hidden'
}
function onComposerKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    void send()
  }
}
function jobStorageKey() { return `studymate-chat-job-${auth.user?.id || 'current'}` }
function rememberJob(id: string) {
  activeJobId.value = id
  sessionStorage.setItem(jobStorageKey(), id)
}
function forgetJob() {
  sessionStorage.removeItem(jobStorageKey())
  activeJobId.value = ''
  if (pollTimer) window.clearTimeout(pollTimer)
  pollTimer = undefined
}

async function ensureAttachmentPreviews() {
  const all = [...messages.value.flatMap((item) => item.attachments || []), ...attachments.value]
  for (const attachment of all) {
    if (!attachment.image || previewUrls.value[attachment.id]) continue
    try {
      const { data } = await api.get(`/assistant/attachments/${attachment.id}/preview`, { responseType: 'blob' })
      if (!previewUrls.value[attachment.id]) previewUrls.value[attachment.id] = URL.createObjectURL(data)
    } catch { /* 文件名仍然可见，预览失败不会伪装成图片内容。 */ }
  }
}
async function loadHistory() {
  try {
    messages.value = (await api.get('/agent/chat')).data
    followOutput.value = true
    await ensureAttachmentPreviews()
    await scrollBottom(true)
  } catch (error) { operationError.value = errorText(error) }
}
async function loadModels() {
  try {
    const [settingRows, modelRows] = await Promise.all([api.get('/app/settings'), api.get('/app/models')])
    settings.value = settingRows.data
    models.value = modelRows.data
  } catch (error) { operationError.value = errorText(error) }
}
async function selectModel(id: number | null) {
  if (sending.value) return
  const candidate = id === null ? settings.value.defaultModel : models.value.find((item) => item.id === id)
  if (!candidate?.configured) { ElMessage.warning('这个模型尚未配置有效 API key，不能设为当前模型'); return }
  try {
    settings.value = (await api.put('/app/settings', { modelId: id ?? 0, theme: settings.value.theme })).data
    models.value = (await api.get('/app/models')).data
    modelPopover.value?.hide()
    ElMessage.success('模型已切换，下一次发送会使用新配置')
  } catch (error) { ElMessage.error(errorText(error)) }
}

async function chooseFiles(event: Event) {
  const input = event.target as HTMLInputElement
  const files = Array.from(input.files || [])
  input.value = ''
  if (!files.length) return
  operationError.value = ''
  const remaining = 4 - attachments.value.length
  if (files.length > remaining) ElMessage.warning(`每条消息最多添加 4 个附件，本次只处理前 ${Math.max(0, remaining)} 个`)
  for (const file of files.slice(0, Math.max(0, remaining))) {
    if (file.size === 0 || file.size > 5 * 1024 * 1024) {
      operationError.value = `「${file.name}」为空或超过 5 MB，未上传`
      ElMessage.error(operationError.value)
      continue
    }
    uploading.value += 1
    try {
      const body = new FormData()
      body.append('file', file)
      const { data } = await api.post('/assistant/attachments', body, { timeout: 60000 })
      attachments.value.push(data)
      await ensureAttachmentPreviews()
    } catch (error) {
      operationError.value = `附件「${file.name}」上传失败：${errorText(error)}`
      ElMessage.error(operationError.value)
    } finally { uploading.value -= 1 }
  }
  await nextTick(resizeComposer)
}
async function removeAttachment(attachment: ChatAttachment) {
  if (sending.value) return
  try {
    await api.delete('/assistant/attachments/' + attachment.id)
    attachments.value = attachments.value.filter((item) => item.id !== attachment.id)
    const url = previewUrls.value[attachment.id]
    if (url) URL.revokeObjectURL(url)
    delete previewUrls.value[attachment.id]
  } catch (error) { ElMessage.error(errorText(error)) }
}

async function send(text = draft.value) {
  const value = text.trim()
  if (sending.value || editing.value || uploading.value) return
  if (!selectedModel.value) { operationError.value = '尚未配置可用模型。请在“设置 → AI 模型”中保存自己的 API key 并选择模型。'; return }
  if (!value && !attachments.value.length) { ElMessage.warning('请输入内容或选择至少一个附件'); return }
  operationError.value = ''
  memoryNotice.value = null
  const attachmentIds = attachments.value.map((item) => item.id)
  draft.value = ''
  followOutput.value = true
  sending.value = true
  agentStatus.value = `正在保存消息并调用 ${selectedModelName.value}`
  await scrollBottom(true)
  try {
    const { data } = await api.post<ChatJob>('/agent/chat/jobs', { text: value, attachmentIds })
    attachments.value = []
    await acceptJob(data)
  } catch (error) {
    operationError.value = errorText(error)
    sending.value = false
    agentStatus.value = ''
    draft.value = value
    await loadHistory()
    const linkedIds = new Set(messages.value.flatMap((item) => (item.attachments || []).map((item) => item.id)))
    attachments.value = attachments.value.filter((item) => !linkedIds.has(item.id))
  } finally {
    if (!activeJobId.value) {
      sending.value = false
      agentStatus.value = ''
      nextTick(() => composerInput.value?.focus())
    }
  }
}

async function acceptJob(job: ChatJob) {
  messages.value = job.history
  rememberJob(job.id)
  await scrollBottom(true)
  void ensureAttachmentPreviews()
  await pollJob(job.id)
}

async function editMessage(message: ChatMessage) {
  if (!message.id || message.id !== latestUserMessage.value?.id || sending.value) return
  editing.value = { id: message.id, text: message.content }
  await nextTick()
  editInput.value?.focus()
}

async function saveEdit() {
  const replacement = editing.value
  const message = latestUserMessage.value
  if (!replacement || !message || replacement.id !== message.id || sending.value || !selectedModel.value) return
  const text = replacement.text.trim()
  if (!text && !message.attachments?.length) return
  operationError.value = ''
  memoryNotice.value = null
  sending.value = true
  followOutput.value = true
  agentStatus.value = '正在保存修改并重新生成'
  try {
    const { data } = await api.post<ChatJob>(`/agent/chat/messages/${replacement.id}/edit`, { text })
    editing.value = null
    await acceptJob(data)
  } catch (error) {
    operationError.value = errorText(error)
    sending.value = false
    agentStatus.value = ''
  }
}

async function pollJob(id: string) {
  if (activeJobId.value !== id) return
  try {
    const { data } = await api.get(`/agent/chat/jobs/${id}`, { timeout: 15000 }) as { data: ChatJob }
    if (activeJobId.value !== id || stopping.value) return
    if (data.reply && data.status === 'RUNNING') agentStatus.value = '正在完成回复'
    if (data.status === 'RUNNING') {
      pollTimer = window.setTimeout(() => void pollJob(id), 850)
      return
    }
    messages.value = data.history
    if (data.provider && messages.value.length) messages.value[messages.value.length - 1].provider = data.provider
    memoryNotice.value = data.memoryUpdate?.status === 'FAILED' ? data.memoryUpdate : null
    if (data.status === 'FAILED') operationError.value = data.error || '模型调用失败，请检查配置后重试'
    if (data.status === 'STOPPED') ElMessage.info('已停止生成，未完成的回复没有保存')
    forgetJob()
    sending.value = false
    stopping.value = false
    agentStatus.value = ''
    await ensureAttachmentPreviews()
    await scrollBottom()
    nextTick(() => composerInput.value?.focus())
  } catch (error) {
    if (activeJobId.value !== id || stopping.value) return
    operationError.value = `生成状态读取失败：${errorText(error)}。请刷新聊天记录确认结果。`
    forgetJob()
    sending.value = false
    stopping.value = false
    agentStatus.value = ''
    await loadHistory()
  }
}
async function stopGeneration() {
  const id = activeJobId.value
  if (!id || stopping.value) return
  stopping.value = true
  if (pollTimer) window.clearTimeout(pollTimer)
  try {
    const { data } = await api.post<ChatJob>(`/agent/chat/jobs/${id}/stop`)
    if (data.status !== 'STOPPED') return
    messages.value = data.history
    forgetJob()
    sending.value = false
    stopping.value = false
    agentStatus.value = ''
    ElMessage.info('已停止生成，未完成的回复没有保存')
  } catch (error) {
    operationError.value = errorText(error)
  } finally {
    stopping.value = false
    if (activeJobId.value === id) void pollJob(id)
  }
}

async function removeMessage(message: ChatMessage) {
  if (!message.id || sending.value) return
  try {
    await ElMessageBox.confirm('只删除这一条聊天记录，AI 长期记忆仍然保留。确定继续吗？', '删除聊天记录', { confirmButtonText: '删除记录', cancelButtonText: '取消', type: 'warning' })
  } catch { return }
  try {
    await api.delete('/agent/chat/messages/' + message.id)
    if (editing.value?.id === message.id) editing.value = null
    messages.value = messages.value.filter((item) => item.id !== message.id)
    ElMessage.success('聊天记录已删除，长期记忆未改变')
  } catch (error) { ElMessage.error(errorText(error)) }
}
async function clearHistory() {
  if (!messages.value.length || sending.value) return
  try {
    await ElMessageBox.confirm('将删除当前账号的全部学习助手聊天记录，但不会删除 AI 长期记忆。记忆仍可在“AI 记忆”页单独管理。确定继续吗？', '清空聊天记录', { confirmButtonText: '只清空聊天记录', cancelButtonText: '取消', type: 'warning' })
  } catch { return }
  try {
    await api.delete('/agent/chat')
    editing.value = null
    messages.value = []
    ElMessage.success('聊天记录已清空，AI 长期记忆仍然保留')
  } catch (error) { ElMessage.error(errorText(error)) }
}
watch(draft, async () => { await nextTick(); resizeComposer() })
onMounted(async () => {
  await Promise.all([loadHistory(), loadModels()])
  const pending = sessionStorage.getItem('studymate-pending-prompt')
  if (pending) { sessionStorage.removeItem('studymate-pending-prompt'); draft.value = pending }
  const jobId = sessionStorage.getItem(jobStorageKey())
  if (jobId) {
    rememberJob(jobId)
    sending.value = true
    agentStatus.value = '正在恢复上次生成任务的状态'
    void pollJob(jobId)
  }
  nextTick(() => { resizeComposer(); composerInput.value?.focus() })
})
onBeforeUnmount(() => {
  if (pollTimer) window.clearTimeout(pollTimer)
  activeJobId.value = ''
  for (const url of Object.values(previewUrls.value)) URL.revokeObjectURL(url)
})
</script>

<template>
  <div class="assistant-page">
    <section class="panel assistant-window" aria-label="StudyMate 学习助手">
      <div class="assistant-top">
        <StudyMateAvatar :size="36" />
        <div class="assistant-title"><strong>StudyMate 学习助手</strong><small><span :class="{ unavailable: !selectedModel }"></span>{{ selectedModelName }}</small></div>
        <button type="button" class="icon-text-button clear-chat" :disabled="!messages.length || sending" @click="clearHistory"><el-icon><Delete /></el-icon>清空聊天</button>
        <RouterLink class="secondary-button assistant-adjust" to="/plans"><el-icon><Refresh /></el-icon>前往计划调整</RouterLink>
      </div>

      <div v-if="operationError" class="chat-error" role="alert"><span>{{ operationError }}</span><button type="button" aria-label="关闭错误提示" @click="operationError = ''"><el-icon><Close /></el-icon></button></div>
      <div ref="scroller" class="chat-stream" role="log" aria-label="聊天记录" aria-live="polite" aria-relevant="additions" tabindex="0" @scroll.passive="handleScroll">
        <div v-if="!messages.length" class="assistant-welcome"><StudyMateAvatar :size="52" /><h2>你好，今天想先解决什么？</h2><div class="prompt-grid"><button v-for="prompt in prompts" :key="prompt" type="button" @click="send(prompt)">{{ prompt }}<el-icon><Promotion /></el-icon></button></div></div>
        <template v-else>
          <div v-for="(message, index) in messages" :key="message.id || index" class="chat-message" :class="message.role">
            <StudyMateAvatar v-if="message.role === 'assistant'" :size="30" />
            <div class="message-body">
              <div class="message-author">
                {{ message.role === 'assistant' ? 'StudyMate' : '我' }}
                <button v-if="message.id && message.id === latestUserMessage?.id && !sending && !editing"
                  type="button" class="message-edit" title="编辑这条消息" @click="editMessage(message)">
                  <el-icon aria-hidden="true"><EditPen /></el-icon>编辑
                </button>
                <button v-if="message.id" type="button" class="message-delete" :disabled="sending" :aria-label="'删除这条' + (message.role === 'assistant' ? '助手' : '用户') + '消息'" title="只删除这条聊天，保留长期记忆" @click="removeMessage(message)"><el-icon><Delete /></el-icon></button>
              </div>
              <form v-if="editing && editing.id === message.id" class="message-editor" @submit.prevent="saveEdit">
                <textarea :ref="(el: unknown) => { editInput = el as HTMLTextAreaElement | null }"
                  v-model="editing.text" rows="3" maxlength="4000" aria-label="编辑最新消息" :disabled="sending" />
                <div class="message-editor-actions">
                  <button type="button" class="secondary-button" :disabled="sending" @click="editing = null">取消</button>
                  <button type="submit" class="primary-button" :disabled="sending || !selectedModel || (!editing.text.trim() && !message.attachments?.length)">保存并重新生成</button>
                </div>
              </form>
              <div v-else class="message-bubble bubble-html" v-html="rendered(message.content)"></div>
              <div v-if="message.attachments?.length" class="message-attachments"><div v-for="attachment in message.attachments" :key="attachment.id" class="message-attachment"><img v-if="attachment.image && previewUrls[attachment.id]" :src="previewUrls[attachment.id]" :alt="attachment.fileName" /><el-icon v-else><Document /></el-icon><span>{{ attachment.fileName }}</span></div></div>
            </div>
            <UserAvatar v-if="message.role === 'user'" :size="30" :rounded="false" />
          </div>
          <div v-if="sending" class="chat-message assistant"><StudyMateAvatar :size="30" /><div class="message-body"><div class="message-author">StudyMate · {{ agentStatus || '正在思考' }}</div><div class="message-bubble typing"><i></i><i></i><i></i></div></div></div>
        </template>
      </div>

      <div class="composer-area">
        <div v-if="memoryNotice" class="memory-notice" :class="{ failed: memoryNotice.status === 'FAILED' }" role="status"><span>{{ memoryNotice.message }}</span><RouterLink to="/memories">打开 AI 记忆</RouterLink><button type="button" aria-label="关闭记忆状态" @click="memoryNotice = null"><el-icon><Close /></el-icon></button></div>
        <form class="chat-composer" @submit.prevent="send()">
          <div class="composer-toolbar">
              <el-popover ref="modelPopover" placement="top-start" trigger="click" :width="'min(360px, calc(100vw - 24px))'" popper-class="chat-model-popover">
                <template #reference><button type="button" class="model-picker" :disabled="sending" aria-label="选择当前聊天模型" :title="'当前模型：' + selectedModelName"><img v-if="selectedModel" src="/model-icon.svg" alt="" /><el-icon v-else><Refresh /></el-icon><span>{{ selectedModelName }}</span></button></template>
                <div class="model-menu"><strong>选择聊天与计划模型</strong><small v-if="!selectedModel" role="status">暂无可用模型，请先在“设置 → AI 模型”中配置自己的 API key。</small><button type="button" :disabled="!settings.defaultModel?.configured" :class="{ chosen: settings.defaultModel?.active }" @click="selectModel(null)"><img src="/model-icon.svg" alt="" /><span><b>{{ settings.defaultModel?.model || 'DeepSeek-V4.1-Flash' }}</b></span></button><button v-for="item in models" :key="String(item.id)" type="button" :disabled="!item.configured" :class="{ chosen: settings.modelId === item.id }" @click="selectModel(item.id)"><img src="/model-icon.svg" alt="" /><span><b>{{ item.name }} · {{ item.model }}</b></span></button></div>
              </el-popover>
          </div>
          <div v-if="attachments.length || uploading" class="pending-attachments" aria-label="待发送附件">
            <div v-for="attachment in attachments" :key="attachment.id" class="pending-attachment"><img v-if="attachment.image && previewUrls[attachment.id]" :src="previewUrls[attachment.id]" alt="" /><el-icon v-else><Document /></el-icon><span>{{ attachment.fileName }}</span><button type="button" :disabled="sending" :aria-label="'移除附件 ' + attachment.fileName" @click="removeAttachment(attachment)"><el-icon><Close /></el-icon></button></div>
            <span v-if="uploading" class="uploading-label"><el-icon class="is-loading"><Loading /></el-icon>正在上传 {{ uploading }} 个附件…</span>
          </div>
          <div class="composer-input-row">
            <input ref="fileInput" class="file-input" type="file" multiple accept="image/png,image/jpeg,image/webp,image/gif,.pdf,.txt,.md,.csv,.json,.log,.java,.py,.js,.ts,.html,.css,.xml,.yml,.yaml" aria-label="选择聊天附件" @change="chooseFiles" />
            <button type="button" class="tool-button" :disabled="sending || attachments.length >= 4" aria-label="添加文件或图片" title="添加文件或图片，单个最大 5 MB" @click="fileInput?.click()"><el-icon><Paperclip /></el-icon><span>附件</span></button>
            <textarea ref="composerInput" v-model="draft" rows="1" maxlength="4000" aria-label="输入学习问题" title="Enter 发送，Shift+Enter 换行" placeholder="输入学习问题，或添加图片、PDF、笔记…" @input="resizeComposer" @keydown="onComposerKeydown"></textarea>
            <button v-if="sending" type="button" class="stop-button" :disabled="stopping || !activeJobId" aria-label="停止生成" @click="stopGeneration"><el-icon><CircleClose /></el-icon><span>{{ stopping ? '正在停止…' : '停止生成' }}</span></button>
            <button v-else type="submit" class="send-button" :disabled="!canSend" aria-label="发送消息" :title="selectedModel ? '发送消息' : '请先配置并选择可用模型'"><el-icon><Promotion /></el-icon><span>发送</span></button>
          </div>
        </form>
      </div>
    </section>
  </div>
</template>

<style scoped>
.composer-input-row { display:flex; align-items:flex-end; gap:8px; }
#app .page-content .composer-input-row textarea { flex:1; min-width:0; }
.composer-input-row > button { flex:0 0 auto; margin-bottom:4px; }
.composer-toolbar { flex-wrap:wrap; padding-bottom:4px; border-bottom:1px solid var(--line); }
.assistant-page{position:relative;z-index:1;display:flex;flex:1 1 auto;flex-direction:column;width:100%;height:auto;min-height:0}#app .page-content .assistant-window{display:flex;flex:1 1 auto;flex-direction:column;width:100%;height:auto;min-height:0;padding:0;overflow:hidden;border:0;border-radius:0;background:transparent}.assistant-adjust{flex:0 0 auto;min-height:36px;padding:7px 12px}.assistant-title{min-width:0;flex:1}#app .page-content .assistant-top{display:flex;align-items:center;gap:12px;width:100%;height:auto;min-height:60px;padding:10px clamp(14px,3vw,36px);border-bottom:1px solid var(--line);background:color-mix(in srgb,var(--surface) 90%,transparent);flex:0 0 auto}.assistant-top strong,.assistant-top small{display:block;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.assistant-top small span{display:inline-block;width:6px;height:6px;margin-right:6px;border-radius:50%;background:var(--cyan)}.assistant-top small span.unavailable{background:var(--muted)}.icon-text-button{display:inline-flex;align-items:center;gap:5px;min-height:34px;padding:6px 9px;border:0;border-radius:8px;color:var(--muted);background:transparent;font-size:12px}.icon-text-button:hover{color:var(--negative);background:var(--surface-raised)}.chat-error{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:8px clamp(14px,3vw,36px);color:var(--negative);background:color-mix(in srgb,var(--negative) 7%,var(--surface));font-size:13px}.chat-error button,.memory-notice button{display:grid;place-items:center;width:28px;height:28px;padding:0;border:0;border-radius:6px;color:inherit;background:transparent}.chat-error span{overflow-wrap:anywhere}#app .page-content .chat-stream{flex:1 1 auto;min-height:0;padding:18px clamp(14px,3vw,36px);overflow-y:auto;overscroll-behavior:contain;background:color-mix(in srgb,var(--surface) 80%,transparent);scroll-behavior:smooth}.assistant-welcome{max-width:560px;margin:32px auto 0;text-align:center}.assistant-welcome>svg{margin:0 auto 14px}.assistant-welcome h2{margin:0}.assistant-welcome>p{color:var(--muted)}.prompt-grid{display:grid;grid-template-columns:1fr;gap:8px;max-width:460px;margin:22px auto 0}.prompt-grid button{display:flex;align-items:center;justify-content:space-between;gap:12px;text-align:left}.chat-message{display:flex;align-items:flex-start;gap:10px;width:100%;margin:15px 0}.chat-message.user{justify-content:flex-end}.message-body{display:flex;flex-direction:column;align-items:flex-start;min-width:0;max-width:min(78%,780px)}.chat-message.user .message-body{align-items:flex-end}.message-author{display:flex;align-items:center;gap:6px;margin:0 0 5px}.message-delete{display:grid;place-items:center;width:24px;height:24px;padding:0;border:0;border-radius:6px;color:var(--muted);background:transparent;opacity:0}.chat-message:hover .message-delete,.message-delete:focus-visible{opacity:1}.message-delete:hover{color:var(--negative);background:var(--surface-raised)}.message-bubble{width:fit-content;max-width:100%;min-height:0;padding:10px 14px;overflow-wrap:anywhere;word-break:break-word;border:1px solid var(--line);border-radius:4px 13px 13px 13px;color:var(--ink);background:var(--surface-raised);font-size:15.5px;line-height:1.6}.chat-message.user .message-bubble{border-radius:13px 4px 13px 13px}:deep(.bubble-html p){margin:0 0 8px}:deep(.bubble-html p:last-child){margin-bottom:0}:deep(.bubble-html ol),:deep(.bubble-html ul){margin:4px 0 9px;padding-left:21px}:deep(.bubble-html li){margin:3px 0}:deep(.bubble-html strong){font-weight:600}:deep(.bubble-html code){padding:1px 5px;border-radius:4px;color:var(--accent-strong);background:var(--accent-soft);font-size:.9em}:deep(.bubble-html pre){width:100%;max-width:100%;min-width:0;margin:9px 0;padding:12px 14px;overflow-x:auto;border-radius:9px;color:#e6edf7;background:#0b1d3a;font-size:13.5px;line-height:1.55;white-space:pre;overscroll-behavior-x:contain}:deep(.bubble-html pre code){padding:0;color:inherit;background:transparent;font-size:inherit;white-space:pre;overflow-wrap:normal;word-break:normal}:deep(.bubble-html blockquote){margin:8px 0;padding:7px 11px;border-left:3px solid var(--accent);border-radius:0 7px 7px 0;color:var(--text-secondary);background:var(--accent-soft)}#app .page-content .message-bubble :deep(:is(p,li)){color:inherit!important;font-size:15.5px!important;line-height:1.6}.typing{display:flex;align-items:center;gap:5px;min-height:40px}.typing i{width:5px;height:5px;border-radius:50%;background:var(--accent);animation:bounce 1s infinite alternate}.typing i:nth-child(2){animation-delay:.2s}.typing i:nth-child(3){animation-delay:.4s}@keyframes bounce{to{opacity:.35;transform:translateY(-3px)}}.message-attachments{display:flex;flex-wrap:wrap;gap:7px;margin-top:7px;max-width:100%}.message-attachment{display:flex;align-items:center;gap:6px;max-width:260px;padding:5px 8px;border:1px solid var(--line);border-radius:8px;color:var(--text-secondary);background:var(--surface);font-size:12px}.message-attachment img{width:40px;height:40px;border-radius:5px;object-fit:cover}.message-attachment span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.composer-area{flex:0 0 auto;padding:0 clamp(12px,3vw,36px) 12px;background:color-mix(in srgb,var(--surface) 91%,transparent)}.memory-notice{display:flex;align-items:center;gap:9px;margin:0 -4px 8px;padding:7px 10px;border-radius:8px;color:var(--positive);background:color-mix(in srgb,var(--positive) 7%,var(--surface));font-size:12px}.memory-notice.failed{color:var(--negative);background:color-mix(in srgb,var(--negative) 7%,var(--surface))}.memory-notice span{flex:1;min-width:0}.memory-notice a{color:inherit;font-weight:600;white-space:nowrap}#app .page-content .chat-composer{display:flex;flex-direction:column;gap:5px;margin:0;padding:9px 11px;border:1px solid var(--line);border-radius:14px;background:var(--surface);box-shadow:0 4px 18px rgba(11,29,58,.06)}#app .page-content .chat-composer textarea{display:block;width:100%;min-height:46px;max-height:150px;height:46px;padding:8px 4px;border:0;outline:0;resize:none;color:var(--ink);background:transparent;box-shadow:none;font-size:15px!important;line-height:1.55}#app .page-content .chat-composer textarea:focus{border:0;box-shadow:none}.chat-composer textarea::placeholder{color:var(--muted)}.pending-attachments{display:flex;align-items:center;gap:7px;flex-wrap:wrap;padding:2px 0 5px}.pending-attachment{display:flex;align-items:center;gap:6px;max-width:260px;padding:5px 6px 5px 8px;border:1px solid var(--line);border-radius:8px;color:var(--text-secondary);background:var(--surface-raised);font-size:12px}.pending-attachment>img{width:30px;height:30px;border-radius:5px;object-fit:cover}.pending-attachment>span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.pending-attachment button{display:grid;place-items:center;width:24px;height:24px;padding:0;flex:0 0 auto;border:0;border-radius:5px;color:var(--muted);background:transparent}.pending-attachment button:hover{color:var(--negative)}.uploading-label{display:flex;align-items:center;gap:5px;color:var(--muted);font-size:12px}.composer-toolbar{display:flex;align-items:center;gap:9px;min-width:0}.file-input{display:none}.tool-button,.model-picker,.stop-button{display:inline-flex;align-items:center;gap:6px;min-height:34px;padding:6px 9px;border:0;border-radius:8px;color:var(--text-secondary);background:transparent;font-size:12px;white-space:nowrap}.tool-button:hover,.model-picker:hover{color:var(--accent);background:var(--accent-soft)}.model-picker{max-width:310px;min-width:0;border:1px solid var(--line)}.model-picker img{width:18px;height:18px;flex:0 0 auto;object-fit:contain}.model-picker span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.stop-button{color:var(--negative);background:color-mix(in srgb,var(--negative) 8%,var(--surface))}#app .page-content .send-button{display:inline-flex;align-items:center;justify-content:center;gap:6px;min-width:76px;height:36px;min-height:36px;padding:6px 13px;flex:0 0 auto;border:0;border-radius:9px;color:#fff;background:var(--accent)}.send-button:disabled{cursor:not-allowed;opacity:.42}.is-loading{animation:rotate 1s linear infinite}@keyframes rotate{to{transform:rotate(360deg)}}.model-menu{display:flex;flex-direction:column;gap:5px;min-width:min(300px,78vw)}.model-menu>strong{color:var(--ink);font-size:14px}.model-menu>small{margin-bottom:6px;color:var(--muted);font-size:11px}.model-menu>button{display:flex;align-items:center;gap:10px;width:100%;padding:9px;border:0;border-radius:8px;color:var(--text-secondary);background:transparent;text-align:left}.model-menu>button:hover,.model-menu>button.chosen{background:var(--accent-soft)}.model-menu>button>img,.generic-provider{width:24px;height:24px;flex:0 0 auto;object-fit:contain}.generic-provider{display:grid;place-items:center;color:var(--muted);font-size:9px}.model-menu>button>span:last-child{min-width:0}.model-menu b{display:block;overflow-wrap:anywhere}.model-menu b{color:var(--ink);font-size:13px}
@media(max-width:900px){.clear-chat{font-size:0}.clear-chat .el-icon{font-size:15px}}
.message-edit { display:inline-flex;align-items:center;gap:4px;padding:3px 6px;border:0;border-radius:5px;background:transparent;color:var(--accent-strong);font-size:12px }
.message-edit:hover { background:var(--accent-soft) }
.chat-message.user .message-body:has(.message-editor) { width:460px }
.message-editor { display:grid;gap:8px;width:min(460px,100%);padding:10px;border:1px solid var(--line-strong);border-radius:10px;background:var(--surface) }
.message-editor textarea { width:100%;min-height:76px;resize:vertical }
.message-editor-actions { display:flex;justify-content:flex-end;flex-wrap:wrap;gap:6px }
@media(max-width:760px){#app .page-content .assistant-window{height:auto;min-height:0}.message-body{max-width:88%}.composer-area{padding-bottom:9px}.assistant-welcome{margin-top:26px}.model-picker{max-width:210px}.message-delete{opacity:1}}
@media(max-width:520px){#app .page-content .assistant-top{gap:8px;padding-inline:12px}.assistant-adjust{padding:7px 9px;font-size:0!important}.assistant-adjust .el-icon{font-size:15px}.assistant-top small{max-width:175px}.chat-message{gap:7px}.message-body{max-width:calc(100% - 36px)}#app .page-content .chat-stream{padding-inline:12px}.composer-area{padding-inline:9px}.tool-button span,.send-button span,.stop-button span{display:none}.tool-button{width:34px;justify-content:center}.model-picker{max-width:180px}.pending-attachment{max-width:100%}#app .page-content .send-button{min-width:38px;width:38px;padding:0}.stop-button{width:38px;justify-content:center;padding:0}.memory-notice{align-items:flex-start;flex-wrap:wrap}}
.message-bubble :deep(:is(h3,h4,h5,h6)){margin:12px 0 6px;font-weight:650;font-size:1.05em;line-height:1.45}.message-bubble :deep(:is(h3,h4,h5,h6):first-child){margin-top:0}
</style>
