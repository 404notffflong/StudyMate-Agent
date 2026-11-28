<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  ArrowLeft, Bell, Box, Collection, Cpu, Delete, EditPen,  Plus, Sunny, Upload, User,
} from '@element-plus/icons-vue'
import { api, errorText, type CustomModel, type SettingsView, type User as UserData } from '@/api'
import { preference, setTheme } from '@/theme'
import WorkspaceWallpaper from './WorkspaceWallpaper.vue'
import { useAuthStore } from '@/stores/auth'
import ArchivedGoals from './ArchivedGoals.vue'
import MemoryPanel from './MemoryPanel.vue'
import ReminderSettings from '@/views/SettingsView.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import SecretInput from '@/components/SecretInput.vue'

type SectionId = 'profile' | 'models' | 'memories' | 'appearance' | 'archive' | 'preferences'
type ProviderPreset = { id: string; name: string; shortName: string; baseUrl: string; model: string; protocol: 'openai-compatible' | 'anthropic' }
const props = withDefaults(defineProps<{ visible: boolean; initialSection?: SectionId }>(), { initialSection: 'profile' })
const emit = defineEmits<{ (event: 'close'): void; (event: 'changed'): void }>()
const auth = useAuthStore()
const root = ref<HTMLElement | null>(null)
const backButton = ref<HTMLButtonElement | null>(null)
const content = ref<HTMLElement | null>(null)
const activeSection = ref<SectionId>(props.initialSection)
const loading = ref(false)
const models = ref<CustomModel[]>([])
const settings = ref<SettingsView>({ theme: 'system', modelId: null })
const saving = ref(false)

const formOpen = ref(false)
const editingId = ref<number | null>(null)
const testing = ref('')
const testResult = ref<{ id: string; success: boolean; message: string } | null>(null)
const avatarInput = ref<HTMLInputElement | null>(null)
const avatarFile = ref<File | null>(null)
const avatarPreview = ref('')
const avatarSaving = ref(false)
const passwordSaving = ref(false)
const passwordForm = reactive({ currentPassword: '', newPassword: '' })
const form = reactive({ provider: 'deepseek', name: '', baseUrl: '', model: '', protocol: 'openai-compatible' as 'openai-compatible' | 'anthropic', apiKey: '' })
const sections = [
  { id: 'profile' as const, label: '个人信息', icon: User },
  { id: 'models' as const, label: 'AI 模型', icon: Cpu },
  { id: 'memories' as const, label: 'AI 记忆', icon: Collection },
  { id: 'archive' as const, label: '已归档目标', icon: Box },
  { id: 'appearance' as const, label: '外观', icon: Sunny },
  { id: 'preferences' as const, label: '提醒与日历', icon: Bell },
]
const providerOptions: ProviderPreset[] = [
  { id: 'deepseek', name: 'DeepSeek', shortName: 'DeepSeek', baseUrl: 'https://api.deepseek.com/v1', model: 'deepseek-chat', protocol: 'openai-compatible' },
  { id: 'openai', name: 'OpenAI', shortName: 'OpenAI', baseUrl: 'https://api.openai.com/v1', model: 'gpt-4o-mini', protocol: 'openai-compatible' },
  { id: 'anthropic', name: 'Anthropic / Claude', shortName: 'Claude', baseUrl: 'https://api.anthropic.com/v1', model: 'claude-sonnet-4-5', protocol: 'anthropic' },
  { id: 'gemini', name: 'Google Gemini', shortName: 'Gemini', baseUrl: 'https://generativelanguage.googleapis.com/v1beta/openai', model: 'gemini-2.5-flash', protocol: 'openai-compatible' },
  { id: 'qwen', name: '阿里云 Qwen / 通义千问', shortName: '通义千问', baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1', model: 'qwen-plus', protocol: 'openai-compatible' },
  { id: 'zhipu', name: '智谱 GLM', shortName: '智谱 GLM', baseUrl: 'https://open.bigmodel.cn/api/paas/v4', model: 'glm-4-flash', protocol: 'openai-compatible' },
  { id: 'moonshot', name: 'Moonshot / Kimi', shortName: 'Kimi', baseUrl: 'https://api.moonshot.cn/v1', model: 'moonshot-v1-8k', protocol: 'openai-compatible' },
  { id: 'wenxin', name: '百度文心', shortName: '文心', baseUrl: 'https://qianfan.baidubce.com/v2', model: 'ernie-4.0-8k', protocol: 'openai-compatible' },
]
const activeTitle = computed(() => sections.find((item) => item.id === activeSection.value)?.label || '设置')
let previousBodyOverflow = ''

async function load() {
  loading.value = true
  try {
    const [settingRows, modelRows] = await Promise.all([api.get('/app/settings'), api.get('/app/models')])
    settings.value = settingRows.data
    models.value = modelRows.data
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    loading.value = false
  }
}

async function selectSection(id: SectionId) {
  activeSection.value = id
  await nextTick()
  if (content.value) content.value.scrollTop = 0
}

async function selectModel(id: number | null) {
  if (saving.value) return
  saving.value = true
  try {
    settings.value = (await api.put('/app/settings', { modelId: id ?? 0, theme: settings.value.theme })).data
    models.value = (await api.get('/app/models')).data
    emit('changed')
    ElMessage.success('当前模型已切换，后续聊天与计划请求会使用新选择')
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    saving.value = false
  }
}


function chooseProvider(preset: ProviderPreset) {
  const changed = form.provider !== preset.id
  form.provider = preset.id
  if (changed || !form.baseUrl) {
    form.baseUrl = preset.baseUrl
    form.model = preset.model
    form.protocol = preset.protocol
    if (!editingId.value) form.name = preset.shortName
  }
}

function openAddForm() {
  editingId.value = null
  Object.assign(form, { provider: 'deepseek', name: 'DeepSeek', baseUrl: providerOptions[0].baseUrl, model: providerOptions[0].model, protocol: providerOptions[0].protocol, apiKey: '' })
  testResult.value = null
  formOpen.value = true
}

function editModel(item: CustomModel) {
  editingId.value = item.id
  Object.assign(form, { provider: item.provider || 'custom', name: item.name, baseUrl: item.baseUrl, model: item.model, protocol: item.protocol || (item.provider === 'anthropic' ? 'anthropic' : 'openai-compatible'), apiKey: '' })
  testResult.value = null
  formOpen.value = true
  nextTick(() => content.value?.scrollTo({ top: content.value.scrollHeight, behavior: 'smooth' }))
}

function cancelModelForm() {
  Object.assign(form, { provider: 'deepseek', name: '', baseUrl: '', model: '', apiKey: '' })
  editingId.value = null
  formOpen.value = false
}

async function saveModel() {
  if (saving.value) return
  if (!form.name.trim() || !form.baseUrl.trim() || !form.model.trim() || (!editingId.value && !form.apiKey.trim())) {
    ElMessage.warning(editingId.value ? '请填写显示名称、API 地址和模型 ID；API key 留空会保持原值' : '请填写显示名称、API 地址、模型 ID 和你自己的 API key')
    return
  }
  saving.value = true
  try {
    const payload = { provider: form.provider, name: form.name.trim(), baseUrl: form.baseUrl.trim(), model: form.model.trim(), apiKey: form.apiKey.trim() }
    const { data } = editingId.value
      ? await api.put('/app/models/' + editingId.value, payload)
      : await api.post('/app/models', payload)
    const wasNew = !editingId.value
    cancelModelForm()
    await load()
    if (wasNew && data.id) settings.value = (await api.put('/app/settings', { modelId: data.id, theme: settings.value.theme })).data
    emit('changed')
    ElMessage.success(wasNew ? `「${data.name}」已保存并启用` : '模型配置已更新')
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    saving.value = false
  }
}

async function testModel(item?: CustomModel) {
  const key = item?.id ? String(item.id) : 'default'
  testing.value = key
  testResult.value = null
  try {
    const { data } = await api.post(item?.id ? `/app/models/${item.id}/test` : '/app/models/default/test')
    testResult.value = { id: key, success: data.success, message: data.message }
  } catch (error) {
    testResult.value = { id: key, success: false, message: errorText(error) }
  } finally {
    testing.value = ''
  }
}

async function removeModel(item: CustomModel) {
  if (saving.value || !item.id) return
  try {
    await ElMessageBox.confirm(`只删除「${item.name}」的模型配置，不会删除聊天记录或 AI 记忆。确定继续吗？`, '删除模型', {
      confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning',
    })
  } catch { return }
  saving.value = true
  try {
    await api.delete('/app/models/' + item.id)
    await load()
    emit('changed')
    ElMessage.success('模型配置已删除')
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    saving.value = false
  }
}

function selectAvatar(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  const allowed = ['image/png', 'image/jpeg', 'image/webp', 'image/gif']
  if (!allowed.includes(file.type)) {
    ElMessage.error('头像仅支持 PNG、JPEG、WebP 或 GIF 图片')
    return
  }
  if (file.size > 2 * 1024 * 1024) {
    ElMessage.error('头像图片不能超过 2 MB，请压缩后重试')
    return
  }
  cancelAvatarPreview()
  avatarFile.value = file
  avatarPreview.value = URL.createObjectURL(file)
}

function cancelAvatarPreview() {
  if (avatarPreview.value) URL.revokeObjectURL(avatarPreview.value)
  avatarPreview.value = ''
  avatarFile.value = null
}

async function saveAvatar() {
  if (!avatarFile.value || avatarSaving.value) return
  avatarSaving.value = true
  try {
    const body = new FormData()
    body.append('file', avatarFile.value)
    const { data } = await api.put('/auth/avatar', body)
    auth.updateUser(data as UserData)
    cancelAvatarPreview()
    ElMessage.success('头像已保存，并同步到工作台和聊天')
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    avatarSaving.value = false
  }
}

async function removeAvatar() {
  if (avatarSaving.value) return
  avatarSaving.value = true
  try {
    const { data } = await api.delete('/auth/avatar')
    auth.updateUser(data as UserData)
    cancelAvatarPreview()
    ElMessage.success('已恢复默认头像')
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    avatarSaving.value = false
  }
}

async function changePassword() {
  if (passwordSaving.value) return
  if (!passwordForm.currentPassword || passwordForm.newPassword.length < 8) {
    ElMessage.warning('请输入当前密码，新密码至少需要 8 个字符')
    return
  }
  passwordSaving.value = true
  try {
    await api.put('/auth/password', { ...passwordForm })
    passwordForm.currentPassword = ''
    passwordForm.newPassword = ''
    ElMessage.success('密码已修改，当前登录状态保持有效')
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    passwordSaving.value = false
  }
}

function close() { emit('close') }

function onWorkspaceKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') {
    event.preventDefault()
    close()
    return
  }
  if (event.key !== 'Tab' || !root.value) return
  const focusable = Array.from(root.value.querySelectorAll<HTMLElement>(
    'button:not(:disabled), a[href], input:not(:disabled), textarea:not(:disabled), select:not(:disabled), [tabindex]:not([tabindex="-1"])',
  )).filter((element) => element.getClientRects().length > 0)
  if (!focusable.length) return
  const first = focusable[0]
  const last = focusable[focusable.length - 1]
  if (event.shiftKey && (document.activeElement === first || !root.value.contains(document.activeElement))) {
    event.preventDefault(); last.focus()
  } else if (!event.shiftKey && document.activeElement === last) {
    event.preventDefault(); first.focus()
  }
}

watch(() => props.visible, async (visible) => {
  if (visible) {
    previousBodyOverflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    activeSection.value = props.initialSection
    cancelModelForm()
    cancelAvatarPreview()
    void load()
    await nextTick()
    backButton.value?.focus()
  } else {
    document.body.style.overflow = previousBodyOverflow
    cancelAvatarPreview()
  }
})

onBeforeUnmount(() => {
  if (props.visible) document.body.style.overflow = previousBodyOverflow
  cancelAvatarPreview()
})
</script>

<template>
  <div v-if="visible" ref="root" class="settings-workspace" role="dialog" aria-modal="true" aria-labelledby="studymate-settings-title" @keydown="onWorkspaceKeydown">
    <header class="workspace-header">
      <button ref="backButton" type="button" class="back-button" @click="close"><el-icon><ArrowLeft /></el-icon><span>返回</span></button>
      <div class="workspace-title"><strong id="studymate-settings-title">设置</strong></div>
    </header>

    <div class="settings-layout">
      <aside class="settings-categories" aria-label="设置分类">
        <button v-for="section in sections" :key="section.id" type="button" :class="{ active: activeSection === section.id }" :aria-pressed="activeSection === section.id" @click="selectSection(section.id)">
          <el-icon><component :is="section.icon" /></el-icon><span>{{ section.label }}</span>
        </button>
      </aside>

      <main ref="content" class="settings-content">
        <div class="settings-content-inner">
          <header class="settings-section-heading"><h1>{{ activeTitle }}</h1></header>
          <div v-if="loading && activeSection !== 'preferences' && activeSection !== 'memories'" class="settings-loading">正在读取设置…</div>
          <template v-else>
            <section v-if="activeSection === 'profile'" class="profile-sections">
              <div class="settings-section-card profile-card">
                <div class="profile-summary">
                  <UserAvatar :size="64" :rounded="false" />
                  <div><h2>{{ auth.user?.username || '学习者' }}</h2></div>
                  <button type="button" class="secondary-button avatar-choose" :disabled="avatarSaving" @click="avatarInput?.click()"><el-icon><Upload /></el-icon>选择本地图片</button>
                  <input ref="avatarInput" class="visually-hidden-input" type="file" accept="image/png,image/jpeg,image/webp,image/gif" aria-label="选择头像图片" @change="selectAvatar" />
                </div>
                <div v-if="avatarPreview" class="avatar-preview-panel">
                  <img :src="avatarPreview" alt="待保存的头像预览" />
                  <div><strong>确认使用这张头像？</strong><small>{{ avatarFile?.name }}</small></div>
                  <div class="avatar-preview-actions"><button type="button" class="secondary-button" :disabled="avatarSaving" @click="cancelAvatarPreview">取消</button><button type="button" class="primary-button" :disabled="avatarSaving" @click="saveAvatar">{{ avatarSaving ? '正在保存…' : '确认保存' }}</button></div>
                </div>
                <button v-if="auth.user?.avatarVersion" type="button" class="text-button" :disabled="avatarSaving" @click="removeAvatar">移除自定义头像，恢复默认</button>
                <dl class="profile-details">
                  <div><dt>用户名</dt><dd>{{ auth.user?.username }}</dd></div>
                  <div v-if="auth.user?.email"><dt>邮箱</dt><dd>{{ auth.user.email }}</dd></div>
                </dl>
              </div>
              <div class="settings-section-card password-card">
                <div class="section-card-heading"><div><h2>修改密码</h2></div></div>
                <form class="password-form" @submit.prevent="changePassword">
                  <label>当前密码<SecretInput v-model="passwordForm.currentPassword" autocomplete="current-password" aria-label="当前密码" required /></label>
                  <label>新密码<SecretInput v-model="passwordForm.newPassword" autocomplete="new-password" aria-label="新密码，至少 8 个字符" placeholder="至少 8 个字符" required :minlength="8" /></label>
                  <button type="submit" class="primary-button" :disabled="passwordSaving">{{ passwordSaving ? '正在修改…' : '保存新密码' }}</button>
                </form>
              </div>
            </section>

            <section v-else-if="activeSection === 'models'" class="settings-section-card">
              <div class="section-card-heading"><div><h2>对话与计划模型</h2></div><button v-if="!formOpen" type="button" class="secondary-button add-model-button" @click="openAddForm"><el-icon><Plus /></el-icon>新增配置</button></div>
              <div class="model-options" role="group" aria-label="已保存的模型配置">
                <article v-if="settings.defaultModel" class="model-option" :class="{ chosen: settings.defaultModel.active }">
                  <button type="button" class="model-select" :disabled="saving || !settings.defaultModel.configured" :aria-pressed="settings.defaultModel.active" @click="selectModel(null)">
                    <span class="provider-logo"><img src="/model-icon.svg" alt="" /></span>
                    <span class="model-option-copy"><strong>{{ settings.defaultModel.model }}</strong></span>
                    <span v-if="settings.defaultModel.active" class="soft-tag">当前使用</span>
                  </button>
                  <div class="model-actions"><button type="button" :disabled="testing === 'default'" @click="testModel()">{{ testing === 'default' ? '测试中…' : '测试连接' }}</button></div>
                </article>
                <div v-if="testResult?.id === 'default'" class="model-test-result" :class="{ failed: !testResult.success }" role="status">{{ testResult.message }}</div>
                <template v-for="item in models" :key="String(item.id)">
                  <article class="model-option" :class="{ chosen: settings.modelId === item.id }">
                    <button type="button" class="model-select" :disabled="saving || !item.configured" :aria-pressed="settings.modelId === item.id" @click="selectModel(item.id)">
                      <span class="provider-logo"><img src="/model-icon.svg" alt="" /></span>
                      <span class="model-option-copy"><strong>{{ item.name }} · {{ item.model }}</strong></span>
                      <span v-if="settings.modelId === item.id" class="soft-tag">当前使用</span>
                    </button>
                    <div class="model-actions">
                      <button type="button" :disabled="testing === String(item.id)" @click="testModel(item)">{{ testing === String(item.id) ? '测试中…' : '测试' }}</button>
                      <button type="button" title="编辑模型配置" :aria-label="'编辑 ' + item.name" @click="editModel(item)"><el-icon><EditPen /></el-icon></button>
                      <button type="button" class="danger-action" :disabled="saving" :title="'删除 ' + item.name" :aria-label="'删除 ' + item.name" @click="removeModel(item)"><el-icon><Delete /></el-icon></button>
                    </div>
                  </article>
                  <div v-if="testResult?.id === String(item.id)" class="model-test-result" :class="{ failed: !testResult.success }" role="status">{{ testResult.message }}</div>
                </template>
              </div>

              <div v-if="formOpen" class="model-form">
                <div class="model-form-heading"><div><h3>{{ editingId ? '编辑模型配置' : '选择提供商并新增配置' }}</h3></div><button type="button" class="text-button" @click="cancelModelForm">收起</button></div>
                <div class="provider-grid" role="group" aria-label="主流 AI 提供商预设">
                  <button v-for="preset in providerOptions" :key="preset.id" type="button" class="provider-preset" :class="{ chosen: form.provider === preset.id }" :aria-pressed="form.provider === preset.id" @click="chooseProvider(preset)"><img src="/model-icon.svg" alt="" /><span>{{ preset.name }}</span></button>
                </div>
                <div class="form-grid">
                  <label>设置页显示名称<input v-model="form.name" maxlength="80" placeholder="例如：我的 DeepSeek" autocomplete="off" /></label>
                  <label>模型 ID / 模型名称<input v-model="form.model" maxlength="120" placeholder="例如：deepseek-chat" autocomplete="off" /></label>
                </div>
                <label>API 协议<select v-model="form.protocol"><option value="openai-compatible">OpenAI 兼容 · /chat/completions</option><option value="anthropic">Anthropic Messages · /messages</option></select></label>
                <label>API 地址<input v-model="form.baseUrl" maxlength="255" placeholder="https://…" autocomplete="off" /></label>
                <label>API key <SecretInput v-model="form.apiKey" input-name="model_api_key" autocomplete="new-password" aria-label="模型 API key" :placeholder="editingId ? '留空保持已保存的 key' : '粘贴你在该提供商创建的 API key'" /></label>
                <div class="form-actions"><button type="button" class="secondary-button" :disabled="saving" @click="cancelModelForm">取消</button><button type="button" class="primary-button" :disabled="saving" @click="saveModel">{{ saving ? '保存中…' : editingId ? '保存修改' : '保存并启用' }}</button></div>
              </div>
            </section>

            <section v-else-if="activeSection === 'memories'" class="settings-section-card">
              <MemoryPanel />
            </section>

            <section v-else-if="activeSection === 'appearance'" class="settings-section-card">
              <fieldset class="appearance-theme">
                <legend>界面主题</legend>
                <div class="theme-grid">
                  <button v-for="[value, label] in ([['light','亮色'],['dark','暗色'],['system','跟随系统']] as const)" :key="value" type="button" class="theme-card" :class="{ chosen: preference === value }" :aria-pressed="preference === value" @click="setTheme(value)">
                    <span class="theme-copy"><strong>{{ label }}</strong></span><span class="theme-check" aria-hidden="true"><i /></span>
                  </button>
                </div>
              </fieldset>
              <WorkspaceWallpaper settings />
            </section>
            <ArchivedGoals v-else-if="activeSection === 'archive'" />
            <ReminderSettings v-else embedded />
          </template>
        </div>
      </main>
    </div>
  </div>
</template>

<style scoped>
.settings-workspace{position:fixed;inset:0;z-index:100;display:flex;flex-direction:column;width:100%;height:100dvh;overflow:hidden;color:var(--ink);background:var(--page-bg)}.workspace-header{display:flex;align-items:center;gap:22px;min-height:68px;padding:12px 28px;border-bottom:1px solid var(--line);background:var(--surface);flex:0 0 auto}.back-button{display:inline-flex;align-items:center;gap:8px;min-height:38px;padding:8px 12px;border:1px solid var(--line);border-radius:9px;color:var(--text-secondary);background:var(--surface);font-size:14px}.back-button:hover{color:var(--accent-strong);border-color:var(--accent);background:var(--accent-soft)}.workspace-title strong,.workspace-title strong{font-size:20px;font-weight:600}.settings-layout{display:flex;flex:1 1 auto;min-height:0}.settings-categories{display:flex;flex-direction:column;gap:5px;width:224px;padding:20px 14px;border-right:1px solid var(--line);background:var(--surface);flex:0 0 auto}.settings-categories button{display:flex;align-items:center;gap:11px;width:100%;min-height:42px;padding:9px 13px;border:0;border-radius:9px;color:var(--text-secondary);background:transparent;text-align:left;font-size:14px}.settings-categories button:hover{color:var(--ink);background:var(--surface-raised)}.settings-categories button.active{color:var(--accent-strong);background:var(--accent-soft);font-weight:600}.settings-content{flex:1 1 auto;min-width:0;overflow-y:auto;padding:28px clamp(20px,3.2vw,48px) 40px}.settings-content-inner{width:100%;max-width:1240px;margin:0 auto}.settings-section-heading{margin-bottom:20px}.settings-section-heading h1{margin:0;color:var(--ink);font-size:28px;line-height:1.3;font-weight:600}.settings-section-card{padding:22px;border:1px solid var(--line);border-radius:14px;background:var(--surface)}.settings-loading{padding:36px 20px;border:1px solid var(--line);border-radius:14px;color:var(--muted);background:var(--surface);text-align:center}.profile-sections{display:grid;gap:16px}.profile-summary{display:flex;align-items:center;gap:16px;padding-bottom:18px;border-bottom:1px solid var(--line)}.profile-summary h2{margin:0;font-size:20px;font-weight:600}.profile-summary p{margin:4px 0 0;color:var(--muted);font-size:14px}.avatar-choose{margin-left:auto;flex:0 0 auto}.visually-hidden-input{position:absolute;width:1px;height:1px;overflow:hidden;clip:rect(0 0 0 0);clip-path:inset(50%);white-space:nowrap}.avatar-preview-panel{display:flex;align-items:center;gap:14px;margin-top:18px;padding:14px;border:1px solid var(--line);border-radius:11px;background:var(--surface-raised)}.avatar-preview-panel>img{width:64px;height:64px;flex:0 0 auto;border-radius:12px;object-fit:cover}.avatar-preview-panel>div:nth-child(2){flex:1;min-width:0}.avatar-preview-panel strong,.avatar-preview-panel small{display:block}.avatar-preview-panel small{margin-top:5px;color:var(--muted);font-size:12px;overflow-wrap:anywhere}.avatar-preview-actions{display:flex;gap:8px}.settings-note{margin:14px 0 0;color:var(--muted);font-size:13px;line-height:1.65}.text-button{padding:4px 0;border:0;color:var(--accent);background:transparent;font-size:13px;cursor:pointer}.profile-details{margin:14px 0 0}.profile-details>div{display:grid;grid-template-columns:150px minmax(0,1fr);gap:20px;padding:14px 0;border-bottom:1px solid var(--line)}.profile-details dt{color:var(--muted);font-size:14px}.profile-details dd{margin:0;color:var(--ink);font-size:15px;overflow-wrap:anywhere}.section-card-heading{display:flex;align-items:flex-start;justify-content:space-between;gap:16px;margin-bottom:18px}.section-card-heading h2{margin:0;font-size:18px;font-weight:600}.add-model-button{flex:0 0 auto}.model-options{display:flex;flex-direction:column;gap:9px}.model-option{display:flex;align-items:center;gap:6px;min-width:0;border:1px solid var(--line);border-radius:11px;background:var(--surface)}.model-option:hover{border-color:var(--accent)}.model-option.chosen{border-color:var(--accent);background:var(--accent-soft)}.model-select{display:flex;align-items:center;gap:12px;flex:1 1 auto;min-width:0;min-height:78px;padding:12px 14px;border:0;border-radius:10px;color:var(--text-secondary);background:transparent;text-align:left}.provider-logo{display:grid;place-items:center;width:38px;height:38px;flex:0 0 auto;border:1px solid var(--line);border-radius:10px;background:#fff;overflow:hidden}.provider-logo img{display:block;width:25px;height:25px;object-fit:contain}.provider-logo.fallback{color:var(--accent-strong);background:var(--surface-raised);font-size:10px;font-weight:600}.model-option-copy{flex:1;min-width:0}.model-option-copy strong{display:block;overflow-wrap:anywhere}.model-option-copy strong{color:var(--ink);font-size:14px}.model-actions{display:flex;align-items:center;gap:2px;margin-right:9px;flex:0 0 auto}.model-actions button{display:grid;place-items:center;min-width:31px;height:31px;padding:0 7px;border:0;border-radius:7px;color:var(--muted);background:transparent;font-size:12px;white-space:nowrap}.model-actions button:hover{color:var(--accent);background:var(--surface)}.model-actions button.danger-action:hover{color:var(--negative)}.model-test-result{margin:-3px 0 3px;padding:9px 12px;border-radius:8px;color:var(--positive);background:color-mix(in srgb,var(--positive) 8%,var(--surface));font-size:13px}.model-test-result.failed{color:var(--negative);background:color-mix(in srgb,var(--negative) 7%,var(--surface))}.model-form{display:flex;flex-direction:column;gap:14px;margin-top:18px;padding:18px;border:1px solid var(--line);border-radius:11px;background:var(--surface-raised)}.model-form-heading{display:flex;justify-content:space-between;gap:14px}.model-form-heading h3{margin:0;color:var(--ink);font-size:16px}.provider-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:9px}.provider-preset{display:flex;align-items:center;gap:9px;min-width:0;min-height:58px;padding:9px 10px;border:1px solid var(--line);border-radius:9px;color:var(--text-secondary);background:var(--surface);text-align:left;font-size:12px}.provider-preset img{width:25px;height:25px;flex:0 0 auto;object-fit:contain}.provider-preset span{min-width:0;line-height:1.35}.provider-preset:hover,.provider-preset.chosen{border-color:var(--accent);background:var(--accent-soft)}.form-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px}.model-form label,.password-form label{display:flex;flex-direction:column;gap:6px;min-width:0;color:var(--text-secondary);font-size:13px;font-weight:500}.model-form input,.model-form select,.password-form input{width:100%;min-width:0;min-height:42px;padding:9px 11px;border:1px solid var(--line);border-radius:8px;outline:0;color:var(--ink);background:var(--surface);font-size:14px}.model-form input:focus,.model-form select:focus,.password-form input:focus{border-color:var(--accent);box-shadow:0 0 0 2px var(--accent-soft)}.form-actions{display:flex;justify-content:flex-end;gap:9px}.password-form{display:grid;grid-template-columns:1fr 1fr auto;align-items:end;gap:14px}.memory-entry-card{display:flex;align-items:flex-start;gap:18px}.memory-entry-card h2{margin:0 0 8px;font-size:20px}.memory-entry-card .primary-button{margin-top:8px}.theme-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px}.theme-card{display:flex;align-items:flex-start;gap:12px;min-width:0;min-height:116px;padding:16px;border:1px solid var(--line);border-radius:11px;color:var(--text-secondary);background:var(--surface);text-align:left}.theme-card:hover{border-color:var(--accent)}.theme-card.chosen{border-color:var(--accent);background:var(--accent-soft)}.theme-icon{display:grid;place-items:center;width:34px;height:34px;flex:0 0 auto;border-radius:9px;color:var(--accent);background:var(--accent-soft);font-size:17px}.theme-copy{flex:1;min-width:0}.theme-copy strong,.theme-copy strong{color:var(--ink);font-size:15px}.theme-copy small{margin-top:6px;color:var(--muted);font-size:12px;line-height:1.5}.theme-check{display:grid;place-items:center;width:17px;height:17px;flex:0 0 auto;border:1.5px solid var(--muted);border-radius:50%}.theme-check i{width:8px;height:8px;border-radius:50%}.theme-card.chosen .theme-check{border-color:var(--accent)}.theme-card.chosen .theme-check i{background:var(--accent)}
@media(max-width:1000px){.provider-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.password-form{grid-template-columns:1fr 1fr}.password-form .primary-button{grid-column:1/-1;justify-self:start}.model-option{align-items:flex-start}.model-actions{flex-wrap:wrap;max-width:105px;margin-top:12px}}
@media(max-width:760px){.workspace-header{padding:12px 18px}.settings-categories{width:190px}.settings-content{padding:24px 20px 34px}.theme-grid{grid-template-columns:1fr}.theme-card{min-height:88px}.profile-summary{flex-wrap:wrap}.avatar-choose{margin-left:0}.avatar-preview-panel{align-items:flex-start;flex-wrap:wrap}.model-select{align-items:flex-start}.model-option{flex-direction:column;align-items:stretch}.model-actions{max-width:none;margin:0 12px 10px;justify-content:flex-end}.model-option .soft-tag{display:none}}
@media(max-width:600px){.workspace-header{gap:14px;min-height:62px;padding:10px 14px}.workspace-title strong{font-size:18px}.back-button{padding:8px 10px}.settings-layout{flex-direction:column}.settings-categories{flex-direction:row;width:100%;padding:8px 12px;overflow-x:auto;border-right:0;border-bottom:1px solid var(--line)}.settings-categories button{flex:0 0 auto;width:auto;min-height:38px;padding:8px 11px;white-space:nowrap}.settings-content{padding:20px 14px 30px}.settings-section-heading{margin-bottom:16px}.settings-section-heading h1{font-size:24px}.settings-section-card{padding:16px;border-radius:12px}.section-card-heading{flex-direction:column}.add-model-button{align-self:flex-start}.form-grid,.password-form{grid-template-columns:1fr}.password-form .primary-button{grid-column:auto;width:100%}.profile-details>div{grid-template-columns:100px minmax(0,1fr);gap:14px}.provider-grid{grid-template-columns:1fr 1fr}.provider-preset{min-height:54px}.model-select{padding-inline:11px}.memory-entry-card{flex-direction:column}.avatar-preview-actions{width:100%}.avatar-preview-actions button{flex:1}}
@media(max-width:380px){.provider-grid{grid-template-columns:1fr}.workspace-title{display:none}.profile-details>div{grid-template-columns:1fr;gap:5px}.form-actions{flex-direction:column-reverse}.form-actions button{width:100%}}
.appearance-theme{padding:0 0 20px;margin:0 0 20px;border:0;border-bottom:1px solid var(--line)}.appearance-theme legend{padding:0;margin:0 0 12px;font-weight:600}.appearance-theme .theme-card{min-height:52px;align-items:center}
</style>
