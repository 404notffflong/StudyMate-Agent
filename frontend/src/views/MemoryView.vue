<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, Collection, Delete, EditPen, Plus, Refresh } from '@element-plus/icons-vue'
import { api, errorText, type MemoryDraft, type MemoryItem, type MemoryPage } from '@/api'
import StudyMateAvatar from '@/components/StudyMateAvatar.vue'

const router = useRouter()

const items = ref<MemoryItem[]>([])
const status = ref<MemoryPage['status']>({ status: 'IDLE' })
const loading = ref(true)
const saving = ref(false)
const generating = ref(false)
const retrying = ref(false)
const editorOpen = ref(false)
const editingId = ref<number | null>(null)
const editor = reactive({ title: '', content: '' })
const previewOpen = ref(false)
const drafts = ref<MemoryDraft[]>([])
const aiCount = computed(() => items.value.filter((item) => item.source === 'AI').length)
const customCount = computed(() => items.value.filter((item) => item.source === 'CUSTOM').length)

function acceptPage(data: MemoryPage) {
  items.value = data.items
  status.value = data.status
}
async function load(silent = false) {
  if (!silent) loading.value = true
  try { acceptPage((await api.get('/memories')).data) }
  catch (error) { ElMessage.error(errorText(error)) }
  finally { loading.value = false }
}
function openCreate() {
  editingId.value = null
  Object.assign(editor, { title: '', content: '' })
  editorOpen.value = true
}
function openEdit(item: MemoryItem) {
  editingId.value = item.id
  Object.assign(editor, { title: item.title, content: item.content })
  editorOpen.value = true
  window.scrollTo({ top: 0, behavior: 'smooth' })
}
async function saveEditor() {
  if (saving.value) return
  if (!editor.title.trim() || !editor.content.trim()) { ElMessage.warning('请填写记忆标题和内容'); return }
  saving.value = true
  try {
    if (editingId.value) await api.put('/memories/' + editingId.value, { title: editor.title.trim(), content: editor.content.trim() })
    else await api.post('/memories', { title: editor.title.trim(), content: editor.content.trim() })
    editorOpen.value = false
    await load(true)
    ElMessage.success(editingId.value ? '记忆已保存为自定义记忆' : '自定义记忆已保存')
    editingId.value = null
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { saving.value = false }
}
async function removeMemory(item: MemoryItem) {
  try {
    await ElMessageBox.confirm(`只删除记忆「${item.title}」，不会删除任何聊天记录。确定继续吗？`, '删除长期记忆', {
      confirmButtonText: '删除记忆', cancelButtonText: '取消', type: 'warning',
    })
  } catch { return }
  try {
    await api.delete('/memories/' + item.id)
    items.value = items.value.filter((row) => row.id !== item.id)
    ElMessage.success('记忆已单独删除，聊天记录未改变')
  } catch (error) { ElMessage.error(errorText(error)) }
}
async function generatePreview() {
  if (generating.value) return
  generating.value = true
  try {
    const { data } = await api.post('/memories/generate', {}, { timeout: 120000 })
    drafts.value = data.items.map((item: MemoryDraft) => ({ ...item }))
    previewOpen.value = true
    if (!drafts.value.length) ElMessage.info('模型没有整理出可保存的新记忆，你可以新增自定义记忆')
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { generating.value = false }
}
async function saveGenerated() {
  const safeDrafts = drafts.value.map((item) => ({ title: item.title.trim(), content: item.content.trim() })).filter((item) => item.title && item.content)
  if (!safeDrafts.length) { ElMessage.warning('至少保留一条标题和内容完整的记忆'); return }
  saving.value = true
  try {
    const { data } = await api.post('/memories/generated', { memories: safeDrafts })
    acceptPage(data)
    previewOpen.value = false
    drafts.value = []
    ElMessage.success('确认后的 AI 记忆已持久化保存，自定义记忆未改变')
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { saving.value = false }
}
async function retryAutomatic() {
  if (retrying.value) return
  retrying.value = true
  try {
    acceptPage((await api.post('/memories/auto-retry', {}, { timeout: 120000 })).data)
    ElMessage.success('长期记忆已根据最近对话重新整理')
  } catch (error) {
    ElMessage.error(errorText(error))
    await load(true)
  } finally { retrying.value = false }
}
function formatTime(value?: string) {
  if (!value) return '尚未更新'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN', { hour12: false })
}
function goBack() {
  if (window.history.state.back) router.back()
  else router.push('/assistant')
}
onMounted(() => load())
</script>

<template>
  <div class="memory-screen">
    <header class="memory-topbar">
      <button type="button" class="memory-back" aria-label="返回上一页" @click="goBack"><el-icon><ArrowLeft /></el-icon>返回</button>
      <div class="memory-brand"><StudyMateAvatar :size="28" /><span>StudyMate</span><strong>AI 记忆</strong></div>
    </header>
    <main class="memory-page">
    <header class="memory-hero">
      <div class="memory-hero-title"><StudyMateAvatar :size="46" /><div><span class="memory-kicker">StudyMate Memory</span><h1>AI 长期记忆</h1></div></div>
      <div class="memory-hero-actions"><button type="button" class="secondary-button" :disabled="generating" @click="generatePreview"><el-icon :class="{ spinning: generating }"><Refresh /></el-icon>{{ generating ? '正在整理对话…' : '根据以往对话生成' }}</button><button type="button" class="primary-button" @click="openCreate"><el-icon><Plus /></el-icon>新增记忆</button></div>
    </header>

    <div v-if="status.status === 'FAILED'" class="memory-status failed" role="alert"><div><strong>上次自动整理未完成</strong><p>{{ status.error || '模型调用失败，请稍后重试。' }}</p></div><button type="button" class="secondary-button" :disabled="retrying" @click="retryAutomatic">{{ retrying ? '正在重试…' : '重试自动更新' }}</button></div>
    <div v-else-if="status.status === 'UPDATING'" class="memory-status" role="status">正在根据最近完成的对话更新长期记忆…</div>
    <div v-else-if="status.status === 'SUCCESS'" class="memory-status success" role="status">最近自动整理成功 · {{ formatTime(status.updatedAt) }}</div>

    <section v-if="editorOpen" class="memory-editor" aria-labelledby="memory-editor-title">
      <div class="memory-section-heading"><div><h2 id="memory-editor-title">{{ editingId ? '编辑记忆' : '新增自定义记忆' }}</h2></div><button type="button" class="text-button" @click="editorOpen = false">取消</button></div>
      <label>标题<input v-model="editor.title" maxlength="120" placeholder="例如：考研英语学习目标" /></label>
      <label>内容<textarea v-model="editor.content" rows="5" maxlength="2000" placeholder="例如：正在准备 2028 年考研，当前重点补齐英语基础，希望讲解时逐句分析。"></textarea><small>{{ editor.content.length }}/2000</small></label>
      <div class="memory-editor-actions"><button type="button" class="secondary-button" :disabled="saving" @click="editorOpen = false">取消</button><button type="button" class="primary-button" :disabled="saving" @click="saveEditor">{{ saving ? '正在保存…' : '确认保存' }}</button></div>
    </section>

    <section v-if="previewOpen" class="memory-preview" aria-labelledby="memory-preview-title">
      <div class="memory-section-heading"><div><h2 id="memory-preview-title">确认 AI 即将保存的记忆</h2></div><button type="button" class="text-button" @click="previewOpen = false">取消</button></div>
      <div v-if="!drafts.length" class="memory-preview-empty">没有可保存的记忆。可以关闭预览后新增自定义记忆。</div>
      <article v-for="(draft, index) in drafts" :key="index" class="memory-draft"><div class="draft-heading"><span>待确认 · {{ index + 1 }}</span><button type="button" :aria-label="'移除第 ' + (index + 1) + ' 条预览'" @click="drafts.splice(index, 1)"><el-icon><Delete /></el-icon></button></div><input v-model="draft.title" maxlength="120" :aria-label="'第 ' + (index + 1) + ' 条记忆标题'" /><textarea v-model="draft.content" rows="4" maxlength="2000" :aria-label="'第 ' + (index + 1) + ' 条记忆内容'"></textarea></article>
      <div class="memory-editor-actions"><button type="button" class="secondary-button" :disabled="saving" @click="previewOpen = false">取消，不保存</button><button type="button" class="primary-button" :disabled="saving || !drafts.length" @click="saveGenerated">{{ saving ? '正在保存…' : '确认并保存这些记忆' }}</button></div>
    </section>

    <div class="memory-summary"><span><el-icon><Collection /></el-icon>全部 {{ items.length }}</span><span>AI 自动整理 {{ aiCount }}</span><span>自定义 {{ customCount }}</span><button type="button" class="text-button" :disabled="loading" @click="load()"><el-icon><Refresh /></el-icon>刷新</button></div>
    <div v-if="loading" class="memory-empty">正在读取当前账号的长期记忆…</div>
    <div v-else-if="!items.length" class="memory-empty"><StudyMateAvatar :size="48" /><h2>还没有长期记忆</h2><p>与学习助手完成对话后会自动整理，也可以立即新增一条自定义记忆。</p><button type="button" class="primary-button" @click="openCreate">新增第一条记忆</button></div>
    <section v-else class="memory-grid" aria-label="已保存的长期记忆">
      <article v-for="item in items" :key="item.id" class="memory-card"><div class="memory-card-top"><span class="memory-source" :class="item.source === 'CUSTOM' ? 'custom' : 'ai'">{{ item.source === 'CUSTOM' ? '自定义记忆' : 'AI 自动整理' }}</span><div><button type="button" title="编辑记忆" :aria-label="'编辑 ' + item.title" @click="openEdit(item)"><el-icon><EditPen /></el-icon></button><button type="button" class="danger-action" title="删除记忆" :aria-label="'删除 ' + item.title" @click="removeMemory(item)"><el-icon><Delete /></el-icon></button></div></div><h2>{{ item.title }}</h2><p>{{ item.content }}</p><footer><time :datetime="item.updatedAt">更新于 {{ formatTime(item.updatedAt) }}</time></footer></article>
    </section>
    </main>
  </div>
</template>

<style scoped>
.memory-screen{position:relative;min-height:100dvh;overflow-x:clip;background:#fff}.memory-atmo{position:fixed;z-index:0}.memory-topbar{position:sticky;top:0;z-index:10;display:flex;align-items:center;gap:22px;min-height:64px;padding:10px clamp(16px,3vw,40px);border-bottom:1px solid var(--line);background:color-mix(in srgb,var(--surface) 86%,transparent);backdrop-filter:none}.memory-back{display:inline-flex;align-items:center;gap:7px;min-height:38px;padding:8px 12px;border:1px solid var(--line);border-radius:9px;color:var(--text-secondary);background:var(--surface)}.memory-back:hover{color:var(--accent-strong);border-color:var(--accent)}.memory-brand{display:flex;align-items:center;gap:9px;color:var(--ink)}.memory-brand>span{font-weight:600}.memory-brand>strong{padding-left:10px;border-left:1px solid var(--line);color:var(--muted);font-size:13px;font-weight:500}.memory-page{position:relative;z-index:1;width:100%;max-width:1380px;min-height:calc(100dvh - 64px);margin:0 auto;padding:28px clamp(16px,3vw,40px) 30px}:global(html[data-theme='dark']) .memory-screen{background:var(--page-bg)}:global(html[data-theme='dark']) .memory-atmo{display:none}.memory-hero{display:flex;align-items:flex-start;justify-content:space-between;gap:24px;margin-bottom:20px}.memory-hero-title{display:flex;align-items:flex-start;gap:14px}.memory-kicker{color:var(--accent);font-size:12px;font-weight:600;letter-spacing:.08em}.memory-hero h1{margin:3px 0 6px;color:var(--ink);font-size:30px!important}.memory-hero-actions{display:flex;justify-content:flex-end;gap:8px;flex-wrap:wrap}.memory-status{display:flex;align-items:center;justify-content:space-between;gap:16px;margin-bottom:14px;padding:12px 15px;border-radius:10px;color:var(--text-secondary);background:var(--surface);font-size:13px}.memory-status.failed{border:1px solid color-mix(in srgb,var(--negative) 25%,var(--line))}.memory-status.success{border:1px solid color-mix(in srgb,var(--positive) 25%,var(--line))}.memory-status strong{color:var(--ink)}.memory-status p{margin:4px 0 0;font-size:12px!important}.memory-editor,.memory-preview{margin-bottom:18px;padding:20px;border:1px solid var(--accent);border-radius:14px;background:var(--surface)}.memory-section-heading{display:flex;align-items:flex-start;justify-content:space-between;gap:16px;margin-bottom:16px}.memory-section-heading h2{margin:0;color:var(--ink);font-size:19px!important}.memory-editor>label{display:flex;flex-direction:column;gap:6px;margin-top:13px;color:var(--text-secondary);font-size:13px;font-weight:500}.memory-editor input,.memory-editor textarea,.memory-draft input,.memory-draft textarea{width:100%;padding:10px 12px;border:1px solid var(--line);border-radius:9px;outline:0;color:var(--ink);background:var(--surface);font:inherit;font-size:14px;resize:vertical}.memory-editor input:focus,.memory-editor textarea:focus,.memory-draft input:focus,.memory-draft textarea:focus{border-color:var(--accent);box-shadow:0 0 0 2px var(--accent-soft)}.memory-editor label small{align-self:flex-end;color:var(--muted);font-size:11px!important}.memory-editor-actions{display:flex;justify-content:flex-end;gap:9px;margin-top:15px}.memory-draft{margin-top:10px;padding:14px;border:1px solid var(--line);border-radius:10px;background:var(--surface-raised)}.memory-draft textarea{margin-top:8px}.draft-heading{display:flex;align-items:center;justify-content:space-between;margin-bottom:8px;color:var(--muted);font-size:12px}.draft-heading button,.memory-card-top button{display:grid;place-items:center;width:30px;height:30px;padding:0;border:0;border-radius:7px;color:var(--muted);background:transparent}.draft-heading button:hover,.memory-card-top button:hover{color:var(--accent);background:var(--accent-soft)}.memory-card-top button.danger-action:hover{color:var(--negative)}.memory-preview-empty{padding:18px;color:var(--muted);text-align:center}.memory-summary{display:flex;align-items:center;gap:16px;margin:22px 0 13px;color:var(--muted);font-size:13px}.memory-summary span{display:flex;align-items:center;gap:5px}.memory-summary .text-button{display:flex;align-items:center;gap:5px;margin-left:auto}.memory-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:14px}.memory-card{display:flex;flex-direction:column;min-width:0;min-height:218px;padding:18px;border:1px solid var(--line);border-radius:14px;background:var(--surface)}.memory-card-top{display:flex;align-items:center;justify-content:space-between;gap:12px}.memory-card-top>div{display:flex;gap:2px}.memory-source{display:inline-flex;padding:4px 8px;border-radius:4px;color:var(--accent-strong);background:var(--accent-soft);font-size:11px}.memory-source.custom{color:var(--text-secondary);background:var(--surface-raised)}.memory-card h2{margin:13px 0 7px;color:var(--ink);font-size:17px!important;overflow-wrap:anywhere}.memory-card>p{margin:0;color:var(--text-secondary);font-size:14px!important;line-height:1.7;white-space:pre-wrap;overflow-wrap:anywhere}.memory-card footer{display:flex;align-items:flex-start;flex-direction:column;gap:3px;margin-top:auto;padding-top:15px;color:var(--muted);font-size:11px}.memory-empty{display:flex;align-items:center;flex-direction:column;justify-content:center;min-height:280px;padding:30px;border:1px solid var(--line);border-radius:14px;color:var(--muted);background:var(--surface);text-align:center}.memory-empty h2{margin:13px 0 6px;color:var(--ink);font-size:19px!important}.memory-empty p{margin:0 0 16px;font-size:13px!important}.spinning{animation:memory-rotate 1s linear infinite}@keyframes memory-rotate{to{transform:rotate(360deg)}}
@media(max-width:1000px){.memory-hero{flex-direction:column}.memory-hero-actions{justify-content:flex-start}.memory-grid{grid-template-columns:1fr}}
@media(max-width:600px){.memory-hero-title{gap:10px}.memory-hero h1{font-size:25px!important}.memory-hero-actions{display:grid;grid-template-columns:1fr;width:100%}.memory-hero-actions button{width:100%}.memory-section-heading{flex-direction:column}.memory-summary{flex-wrap:wrap;gap:9px 13px}.memory-summary .text-button{margin-left:0}.memory-editor-actions{flex-direction:column-reverse}.memory-editor-actions button{width:100%}.memory-status{align-items:flex-start;flex-direction:column}}
</style>
