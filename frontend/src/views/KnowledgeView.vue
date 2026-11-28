<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, errorText } from '@/api'

type DocumentRow = { id: number; fileName: string; pageCount: number; chunkCount: number; createdAt: string }
type Citation = { index: number; name: string; page: string | number }
const documents = ref<DocumentRow[]>([])
const file = ref<File | null>(null)
const fileInput = ref<HTMLInputElement | null>(null)
const fileError = ref('')
const loading = ref(true)
const loadError = ref('')
const deleting = ref<number | null>(null)
const question = ref('')
const selectedDocument = ref<number | null>(null)
const answer = ref('')
const citations = ref<Citation[]>([])
const busy = ref(false)
const asking = ref(false)

async function load() {
  loading.value = true
  loadError.value = ''
  try { documents.value = (await api.get('/knowledge/documents')).data }
  catch (error) { loadError.value = errorText(error) }
  finally { loading.value = false }
}
function chooseFile(event: Event) {
  const input = event.target as HTMLInputElement
  const candidate = input.files?.[0]
  fileError.value = ''
  file.value = null
  if (!candidate) return
  if (!/\.pdf$/i.test(candidate.name) || !candidate.size || candidate.size > 20 * 1024 * 1024) {
    input.value = ''
    fileError.value = '请选择有效的 PDF 文件，大小不超过 20 MB。'
    return
  }
  file.value = candidate
}
async function upload() {
  if (busy.value) return
  if (!file.value) return ElMessage.warning('先选择一份 PDF 资料')
  busy.value = true
  try {
    const body = new FormData()
    body.append('file', file.value)
    const { data } = await api.post('/knowledge/documents', body)
    ElMessage.success(`已索引 ${data.pageCount} 页，提取 ${data.chunkCount} 个知识片段`)
    file.value = null
    if (fileInput.value) fileInput.value.value = ''
    await load()
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { busy.value = false }
}
async function removeDocument(row: DocumentRow) {
  if (deleting.value !== null) return
  deleting.value = row.id
  try {
    try {
      await ElMessageBox.confirm('「' + row.fileName + '」及其检索索引将被删除。', '删除资料', {
        type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消',
      })
    } catch { return }
    await api.delete('/knowledge/documents/' + row.id)
    if (selectedDocument.value === row.id) selectedDocument.value = null
    ElMessage.success('资料和检索索引已删除')
    await load()
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { deleting.value = null }
}
async function ask() {
  if (asking.value || !question.value.trim() || !documents.value.length || loadError.value) return
  asking.value = true
  answer.value = ''
  citations.value = []
  try {
    const { data } = await api.post('/knowledge/ask', {
      question: question.value.trim(), documentId: selectedDocument.value,
    }, { timeout: 125_000 })
    answer.value = data.answer
    citations.value = data.citations || []
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { asking.value = false }
}
onMounted(load)
</script>

<template>
  <div>
    <div class="page-heading"><div><h1>资料知识库</h1></div></div>
    <div class="feature-grid knowledge-layout">
      <section class="panel feature-card">
        <h2>把课程资料放进来</h2>
        <label class="upload-zone"><input ref="fileInput" type="file" accept="application/pdf,.pdf" :disabled="busy" @change="chooseFile"><span class="upload-mark">PDF</span><strong>{{ file?.name || '点击选择 PDF 文件' }}</strong><small v-if="file">{{ (file.size / 1024 / 1024).toFixed(1) }} MB · 准备上传</small><small v-else>最多 20 MB · 需要可检索文本</small></label>
        <p v-if="fileError" role="alert">{{ fileError }}</p>
        <button class="primary-button" :disabled="busy || !file" @click="upload">{{ busy ? '正在解析并索引…' : '上传并建立索引' }}</button>
        <div class="list-heading"><h3>已入库资料</h3><span>{{ documents.length }} 份</span></div>
        <p v-if="loading" class="empty-inline" role="status">正在读取资料…</p>
        <div v-else-if="loadError" class="empty-inline" role="alert">{{ loadError }} <button class="secondary-button" @click="load">重试</button></div>
        <p v-else-if="!documents.length" class="empty-inline">还没有入库资料。上传一份 PDF 即可开始问答。</p>
        <article v-for="doc in documents" :key="doc.id" class="document-row"><div class="pdf-icon">PDF</div><div class="document-copy"><strong>{{ doc.fileName }}</strong><small>{{ doc.pageCount }} 页 · {{ doc.chunkCount }} 个片段</small></div><button class="text-button danger-text" :disabled="deleting !== null" :aria-label="'删除 ' + doc.fileName" @click="removeDocument(doc)">删除</button></article>
      </section>
      <section class="panel feature-card qa-card">
        <h2>问问你的资料</h2>
        <label class="document-scope">检索范围
          <select v-model="selectedDocument" :disabled="asking || loading || !documents.length">
            <option :value="null">全部已入库资料</option>
            <option v-for="document in documents" :key="document.id" :value="document.id">{{ document.fileName }}</option>
          </select>
        </label>
        <textarea v-model="question" aria-label="资料问题" class="feature-textarea" rows="4" maxlength="1200" :readonly="asking" placeholder="例如：这份资料怎样解释进程和线程的区别？"></textarea>
        <div class="ask-actions"><span>{{ question.length }}/1200</span><button class="primary-button" :disabled="asking || loading || !!loadError || !documents.length || !question.trim()" @click="ask">{{ asking ? '正在检索并回答…' : '检索并回答' }}</button></div>
        <div v-if="asking" class="thinking-line"><i></i>检索个人资料并请求 DeepSeek 归纳…</div>
        <div v-if="answer" class="answer-panel"><div class="answer-title">回答</div><p class="answer-text">{{ answer }}</p><div v-if="citations.length" class="citation-list"><span class="answer-title">引用来源</span><span v-for="cite in citations" :key="cite.index" class="citation-chip">[{{ cite.index }}] {{ cite.name }} · 第 {{ cite.page }} 页</span></div><div v-else class="empty-inline">没有找到可引用的资料片段。</div></div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.document-scope { display:grid;gap:5px;margin-bottom:12px;color:var(--text-secondary); }
.document-scope select { width:100%;min-height:38px;padding:6px 10px;border:1px solid var(--line);border-radius:8px;color:var(--ink);background:var(--surface); }
.upload-zone {
  display: grid;
  justify-items: center;
  align-content: center;
  gap: 7px;
  margin: 12px 0;
  text-align: center;
}
.upload-zone:focus-within { outline: 2px solid var(--accent); outline-offset: 2px; }
.upload-zone strong, .document-copy strong { overflow-wrap: anywhere; }
.upload-zone small { color: var(--text-secondary); }
</style>
