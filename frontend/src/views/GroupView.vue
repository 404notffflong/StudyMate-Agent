<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { isAxiosError } from 'axios'
import { UserFilled } from '@element-plus/icons-vue'
import { useUserAvatar } from '@/avatar'
import { ElMessage } from 'element-plus'
import { api, errorText } from '@/api'
import { useAuthStore } from '@/stores/auth'

type GroupRow = { id: number; name: string; inviteCode: string; role: string; memberCount: number; unreadCount: number; muted: boolean; createdAt?: string }
type MemberRow = { userId: number; username: string; displayName: string; role: string }
type RankRow = { userId: number; displayName: string; minutes: number }
type MessageRow = { id: number; userId: number; displayName: string; content: string; createdAt?: string }
type FileRow = { id: number; fileName: string; mimeType?: string; sizeBytes: number; userId: number; displayName: string; createdAt?: string }
type Detail = { group: GroupRow; members: MemberRow[]; ranking: RankRow[] }

const auth = useAuthStore()
const groups = ref<GroupRow[]>([])
const currentId = ref<number | null>(null)
const detail = ref<Detail | null>(null)
const tab = ref<'rank' | 'chat' | 'files'>('rank')
const loading = ref(true)
const createOpen = ref(false)
const joinOpen = ref(false)
const publicJoin = ref(false)
const memberLimit = ref(30)
const plazaOpen = ref(false)
type PublicGroup = { id: number; name: string; memberCount: number; memberLimit: number | null }
const publicGroups = ref<PublicGroup[]>([])
async function openPlaza() {
  try {
    publicGroups.value = (await api.get('/groups/public')).data
    plazaOpen.value = true
  } catch (error) { ElMessage.error(errorText(error)) }
}

async function enterPublic(group: PublicGroup) {
  try {
    await api.post(`/groups/${group.id}/join`)
    plazaOpen.value = false
    await loadGroups()
    await select(group.id)
  } catch (error) { ElMessage.error(errorText(error)); await openPlaza() }
}

async function changeMembership(member?: Pick<MemberRow, 'userId' | 'displayName'>) {
  const group = current.value
  if (!group) return
  const dissolve = !member && group.role === 'LEADER'
  const action = member ? '移除 ' + member.displayName : dissolve ? '解散小组并清除群消息和资料' : '退出小组'
  if (!window.confirm(`确定${action}（${group.name}）？`)) return
  try {
    const path = '/groups/' + group.id
    await api.delete(dissolve ? path : path + '/members/' + (member?.userId ?? auth.user?.id))
    if (!member) { currentId.value = null; detail.value = null; selection++ }
    await loadGroups()
    if (member) await select(group.id)
  } catch (error) { ElMessage.error(errorText(error)) }
}

const createName = ref('')
const inviteCode = ref('')
const saving = ref(false)
const messages = ref<MessageRow[]>([])
const draft = ref('')
const sending = ref(false)
const rows = ref<FileRow[]>([])
const uploading = ref(false)
const fileInput = ref<HTMLInputElement | null>(null)
const scroller = ref<HTMLElement | null>(null)
let pollTimer: number | undefined
let selection = 0
let active = true
let messageRequest = -1
let rankingRequest = -1
let lastRead = 0

const current = computed(() => groups.value.find((item) => item.id === currentId.value) || null)
const lastMessageId = computed(() => messages.value.length ? messages.value[messages.value.length - 1].id : 0)

async function markRead() {
  const id = currentId.value
  const last = lastMessageId.value
  if (id == null || !last || last === lastRead) return
  lastRead = last
  try {
    await api.put(`/groups/${id}/read`, { lastMessageId: last })
    const g = current.value
    if (g) g.unreadCount = 0
  } catch { /* 静默 */ }
}

async function toggleMute() {
  const g = current.value
  if (!g) return
  const next = !g.muted
  try {
    await api.put(`/groups/${g.id}/mute`, { muted: next })
    g.muted = next
    ElMessage.success(next ? '已开启消息免打扰' : '已关闭消息免打扰')
  } catch (error) { ElMessage.error(errorText(error)) }
}

watch(tab, async value => {
  if (value !== 'chat') return
  await nextTick()
  if (scroller.value) scroller.value.scrollTop = scroller.value.scrollHeight
  void markRead()
})

async function loadGroups() {
  loading.value = true
  try {
    groups.value = (await api.get('/groups')).data
    if (currentId.value == null && groups.value.length) await select(groups.value[0].id)
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    loading.value = false
  }
}

async function select(id: number) {
  clearMemberAvatars()
  const request = ++selection
  currentId.value = id
  detail.value = null
  messages.value = []
  rows.value = []
  draft.value = ''
  lastRead = 0
  try {
    const { data } = await api.get<Detail>('/groups/' + id)
    if (request !== selection) return
    detail.value = data
    await Promise.all([loadMessages(), loadFiles()])
  } catch (error) {
    if (request === selection) ElMessage.error(errorText(error))
  }
}

async function refreshRanking() {
  const groupId = currentId.value
  const request = selection
  if (!groupId || !detail.value || rankingRequest === request) return
  rankingRequest = request
  try {
    const { data } = await api.get<Detail>('/groups/' + groupId)
    if (request === selection && detail.value) detail.value.ranking = data.ranking
  } catch { /* 保留上次成功加载的排行 */ }
  finally { if (rankingRequest === request) rankingRequest = -1 }
}

async function loadMessages() {
  const id = currentId.value
  const request = selection
  if (id == null || messageRequest === request) return
  messageRequest = request
  try {
    const { data } = await api.get<MessageRow[]>(`/groups/${id}/messages`, { params: { after: lastMessageId.value } })
    if (request !== selection) return
    if (data.length) {
      const list = scroller.value
      const follow = !messages.value.length || !list || list.scrollHeight - list.scrollTop - list.clientHeight < 48
      messages.value = [...messages.value, ...data].slice(-200)
      if (follow) requestAnimationFrame(() => { if (scroller.value) scroller.value.scrollTop = scroller.value.scrollHeight })
      if (tab.value === 'chat') void markRead()
    }
  } catch (error) {
    if (request === selection) ElMessage.error(errorText(error))
  } finally {
    if (messageRequest === request) messageRequest = -1
  }
}

async function loadFiles() {
  const id = currentId.value
  const request = selection
  if (id == null) return
  try {
    const { data } = await api.get<FileRow[]>(`/groups/${id}/files`)
    if (request === selection) rows.value = data
  } catch (error) { if (request === selection) ElMessage.error(errorText(error)) }
}

async function createGroup() {
  if (!createName.value.trim()) { ElMessage.warning('请填写小组名称'); return }
  saving.value = true
  try {
    const created = (await api.post('/groups', { name: createName.value.trim(), publicJoin: publicJoin.value, memberLimit: memberLimit.value })).data as GroupRow
    createOpen.value = false
    createName.value = ''
    await loadGroups()
    await select(created.id)
    ElMessage.success('小组已创建')
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { saving.value = false }
}

async function joinGroup() {
  if (!inviteCode.value.trim()) { ElMessage.warning('请填写邀请码'); return }
  saving.value = true
  try {
    const joined = (await api.post('/groups/join', { inviteCode: inviteCode.value.trim() })).data as GroupRow
    joinOpen.value = false
    inviteCode.value = ''
    await loadGroups()
    await select(joined.id)
    ElMessage.success('已加入小组')
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { saving.value = false }
}

async function copyCode() {
  if (!current.value) return
  try {
    await navigator.clipboard.writeText(current.value.inviteCode)
    ElMessage.success('邀请码已复制')
  } catch {
    ElMessage.info('邀请码：' + current.value.inviteCode)
  }
}

async function sendMessage() {
  const id = currentId.value
  const request = selection
  const content = draft.value
  if (sending.value || !content.trim() || id == null) return
  sending.value = true
  try {
    await api.post(`/groups/${id}/messages`, { content: content.trim() })
    if (request === selection) {
      if (draft.value === content) draft.value = ''
      await loadMessages()
    }
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { sending.value = false }
}

async function chooseFile(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || currentId.value == null) return
  uploading.value = true
  try {
    const body = new FormData()
    body.append('file', file)
    await api.post(`/groups/${currentId.value}/files`, body)
    await loadFiles()
    ElMessage.success('文件已上传')
  } catch (error) { ElMessage.error(errorText(error)) }
  finally { uploading.value = false }
}

async function downloadFile(row: FileRow) {
  if (currentId.value == null) return
  try {
    const res = await api.get(`/groups/${currentId.value}/files/${row.id}/download`, { responseType: 'blob' })
    const url = URL.createObjectURL(res.data)
    const link = document.createElement('a')
    link.href = url
    link.download = row.fileName
    link.click()
    URL.revokeObjectURL(url)
  } catch (error) { ElMessage.error(errorText(error)) }
}

async function removeFile(row: FileRow) {
  if (currentId.value == null) return
  try {
    await api.delete(`/groups/${currentId.value}/files/${row.id}`)
    await loadFiles()
    ElMessage.success('文件已删除')
  } catch (error) { ElMessage.error(errorText(error)) }
}

const preview = ref<{ url: string; name: string; kind: 'image' | 'pdf' | 'other' } | null>(null)

async function previewFile(row: FileRow) {
  if (currentId.value == null) return
  try {
    const res = await api.get(`/groups/${currentId.value}/files/${row.id}/preview`, { responseType: 'blob' })
    const url = URL.createObjectURL(res.data)
    const lower = row.fileName.toLowerCase()
    const mime = row.mimeType || ''
    const kind = mime.startsWith('image/') || /\.(png|jpe?g|gif|webp|svg)$/.test(lower) ? 'image'
      : mime === 'application/pdf' || lower.endsWith('.pdf') ? 'pdf' : 'other'
    if (preview.value) URL.revokeObjectURL(preview.value.url)
    preview.value = { url, name: row.fileName, kind }
  } catch (error) { ElMessage.error(errorText(error)) }
}

function closePreview() {
  if (preview.value) URL.revokeObjectURL(preview.value.url)
  preview.value = null
}

function sizeText(bytes: number) {
  if (!bytes) return '0 B'
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  return (bytes / 1024 / 1024).toFixed(1) + ' MB'
}

function timeText(value?: string) {
  if (!value) return ''
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '' : date.toLocaleString('zh-CN', { hour12: false })
}

const { avatarUrl: ownAvatar } = useUserAvatar()
const memberAvatars = ref(new Map<number, string>())
let avatarVersions: Record<number, string> = {}
const requestedAvatars = new Set<number>()

function clearMemberAvatars() {
  for (const url of memberAvatars.value.values()) URL.revokeObjectURL(url)
  memberAvatars.value.clear()
  avatarVersions = {}
  requestedAvatars.clear()
}

function avatarFor(userId: number) {
  return userId === auth.user?.id ? ownAvatar.value : memberAvatars.value.get(userId)
}

async function loadMemberAvatar(groupId: number, userId: number, request: number) {
  if (requestedAvatars.has(userId) || userId === auth.user?.id) return
  requestedAvatars.add(userId)
  try {
    const { data } = await api.get<Blob>(`/groups/${groupId}/members/${userId}/avatar`, { responseType: 'blob' })
    if (request === selection && data.size) memberAvatars.value.set(userId, URL.createObjectURL(data))
  } catch {
    if (request === selection) requestedAvatars.delete(userId)
  }
}

const visibleAvatarUserIds = computed(() => {
  const visible = tab.value === 'rank' ? detail.value?.ranking ?? []
    : tab.value === 'chat' ? messages.value : rows.value
  return new Set(visible.map(item => item.userId))
})

watch(visibleAvatarUserIds, userIds => {
  const groupId = currentId.value
  if (!groupId) return
  for (const userId of userIds) {
    void loadMemberAvatar(groupId, userId, selection)
  }
})

let checkingVersions = false
async function refreshVersions() {
  const groupId = currentId.value
  const request = selection
  if (!groupId || checkingVersions) return
  checkingVersions = true
  try {
    const { data } = await api.get<Record<number, string>>(`/groups/${groupId}/avatar-versions`)
    if (request !== selection) return
    for (const id of visibleAvatarUserIds.value) {
      if (id === auth.user?.id || avatarVersions[id] === data[id]) continue
      requestedAvatars.delete(id)
      const old = memberAvatars.value.get(id)
      if (old) URL.revokeObjectURL(old)
      memberAvatars.value.delete(id)
      if (data[id]) await loadMemberAvatar(groupId, id, request)
      if (request !== selection) return
    }
    avatarVersions = data
  } catch (error) {
    if (request === selection && isAxiosError(error) && [403, 404].includes(error.response?.status ?? 0)) {
      selection++
      currentId.value = null
      detail.value = null
      clearMemberAvatars()
      await loadGroups()
    }
  }
  finally { checkingVersions = false }
}

onMounted(async () => {
  await loadGroups()
  if (active) pollTimer = window.setInterval(() => {
    if (!document.hidden) void refreshVersions()
    if (!document.hidden && tab.value === 'rank') void refreshRanking()
    if (!document.hidden && tab.value === 'chat') void loadMessages()
  }, 3000)
})
onBeforeUnmount(() => {
  clearMemberAvatars()
  active = false
  selection++
  if (pollTimer) window.clearInterval(pollTimer)
})
</script>

<template>
  <div class="groups-page">
    <div class="page-heading">
      <div><h1>学习小组</h1></div>
      <div class="heading-actions">
        <button class="secondary-button" @click="openPlaza">小组广场</button>
        <button class="secondary-button" @click="joinOpen = true">邀请码加入</button>
        <button class="primary-button" @click="createOpen = true">创建小组</button>
      </div>
    </div>

    <div v-if="loading" class="panel empty-state">正在读取小组…</div>
    <template v-else>
      <div class="group-bar">
        <button v-for="group in groups" :key="group.id" :class="{ active: group.id === currentId }" @click="select(group.id)">{{ group.name }}<small>{{ group.memberCount }} 人</small><span v-if="group.unreadCount" class="group-unread">{{ group.unreadCount }}</span></button>
        <span v-if="!groups.length" class="group-empty-hint">还没有加入任何小组</span>
      </div>

      <template v-if="detail && current">
        <section class="panel group-summary">
          <div><strong>{{ current.name }}</strong><span class="soft-tag">{{ current.role === 'LEADER' ? '组长' : '组员' }}</span></div>
          <div class="group-summary-right">
            <button class="mute-toggle" @click="changeMembership()">{{ current.role === 'LEADER' ? '解散小组' : '退出小组' }}</button>
            <button class="code-chip" @click="copyCode">邀请码 <b>{{ current.inviteCode }}</b></button>
            <button class="mute-toggle" :class="{ on: current.muted }" :aria-pressed="current.muted" :title="current.muted ? '点击恢复消息提醒' : '点击开启消息免打扰'" @click="toggleMute">{{ current.muted ? '已免打扰' : '消息提醒' }}</button>
          </div>
        </section>

        <div class="group-tabs workbench-options" :style="{ '--choice': tab === 'rank' ? 0 : tab === 'chat' ? 1 : 2 }">
          <button :class="{ active: tab === 'rank' }" :aria-pressed="tab === 'rank'" @click="tab = 'rank'">排行</button>
          <button :class="{ active: tab === 'chat' }" :aria-pressed="tab === 'chat'" @click="tab = 'chat'">群消息</button>
          <button :class="{ active: tab === 'files' }" :aria-pressed="tab === 'files'" @click="tab = 'files'">公共资料</button>
        </div>

        <section class="panel group-panel">
          <div v-if="tab === 'rank'" class="rank-list">
            <h2 class="rank-heading">今日番茄钟专注时长</h2>
            <div v-for="(row, index) in detail.ranking" :key="row.userId" class="rank-row" :class="{ me: row.userId === auth.user?.id }">
              <span class="rank-no">{{ index + 1 }}</span>
              <div class="rank-member">
                <span class="rank-avatar" aria-hidden="true">
                  <img v-if="avatarFor(row.userId)" :src="avatarFor(row.userId)" alt="" />
                  <UserFilled v-else />
                </span>
                <span class="rank-name">{{ row.displayName }}<small v-if="row.userId === auth.user?.id">我</small></span>
              </div>
              <b class="rank-duration">{{ row.minutes }} 分钟</b>
              <button v-if="current.role === 'LEADER' && row.userId !== auth.user?.id" class="text-button rank-remove" @click="changeMembership(row)">移除</button>
            </div>
            <div v-if="!detail.ranking.length" class="empty-state">暂无排行数据</div>
          </div>

          <div v-else-if="tab === 'chat'" class="chat-wrap">
            <div ref="scroller" class="group-chat-list">
              <div v-for="item in messages" :key="item.id" class="group-chat-row" :class="{ mine: item.userId === auth.user?.id }">
                <span class="group-chat-avatar" aria-hidden="true">
                <img v-if="avatarFor(item.userId)" :src="avatarFor(item.userId)" alt="" />
                <UserFilled v-else />
              </span>
                <div class="group-chat-body">
                  <div class="group-chat-meta"><strong>{{ item.displayName }}</strong><time>{{ timeText(item.createdAt) }}</time></div>
                  <div class="group-chat-bubble">{{ item.content }}</div>
                </div>
              </div>
              <div v-if="!messages.length" class="empty-state">还没有消息</div>
            </div>
            <form class="group-chat-form" @submit.prevent="sendMessage">
              <input v-model="draft" maxlength="2000" placeholder="输入群消息" />
              <button type="submit" class="primary-button" :disabled="sending || !draft.trim()">发送</button>
            </form>
          </div>

          <div v-else class="files-wrap">
            <div class="files-head">
              <input ref="fileInput" class="file-input" type="file" @change="chooseFile" />
              <button class="primary-button" :disabled="uploading" @click="fileInput?.click()">{{ uploading ? '上传中…' : '上传资料' }}</button>
            </div>
            <div v-for="row in rows" :key="row.id" class="file-row">
              <span class="file-avatar" aria-hidden="true">
                <img v-if="avatarFor(row.userId)" :src="avatarFor(row.userId)" alt="" />
                <UserFilled v-else />
              </span>
              <button class="file-name" type="button" :title="'预览 ' + row.fileName" @click="previewFile(row)">{{ row.fileName }}</button>
              <span class="file-meta">{{ sizeText(row.sizeBytes) }} · {{ row.displayName }}</span>
              <button class="text-button" @click="previewFile(row)">预览</button>
              <button class="text-button" @click="downloadFile(row)">下载</button>
              <button class="text-button danger-text" @click="removeFile(row)">删除</button>
            </div>
            <div v-if="!rows.length" class="empty-state">还没有公共资料</div>
          </div>
        </section>
      </template>
      <div v-else class="panel empty-state">创建或加入一个小组后即可查看内容</div>
    </template>

    <el-dialog v-model="plazaOpen" title="小组广场" width="min(480px, 94vw)">
      <p v-if="!publicGroups.length">暂时没有公开小组</p>
      <div v-for="group in publicGroups" :key="group.id" class="plaza-row">
        <strong>{{ group.name }}</strong><span>{{ group.memberCount }} / {{ group.memberLimit ?? '不限' }} 人</span>
        <button class="secondary-button" :disabled="groups.some(g => g.id === group.id) || (group.memberLimit !== null && group.memberCount >= group.memberLimit)" @click="enterPublic(group)">{{ groups.some(g => g.id === group.id) ? '已加入' : group.memberLimit === group.memberCount ? '已满' : '加入' }}</button>
      </div>
    </el-dialog>
    <el-dialog v-model="createOpen" title="创建学习小组" width="min(420px, 94vw)">
      <el-checkbox v-model="publicJoin">公开加入（在小组广场展示）</el-checkbox>
      <label class="group-form-label">人数上限（含组长）<el-input-number v-model="memberLimit" :min="2" :max="500" :precision="0" /></label>
      <label class="group-form-label">小组名称<input v-model="createName" maxlength="120" placeholder="例如：考研英语冲刺组" /></label>
      <template #footer><div class="dialog-actions"><button class="secondary-button" @click="createOpen = false">取消</button><button class="primary-button" :disabled="saving" @click="createGroup">创建</button></div></template>
    </el-dialog>
    <el-dialog v-model="joinOpen" title="用邀请码加入" width="min(420px, 94vw)">
      <label class="group-form-label">邀请码<input v-model="inviteCode" maxlength="16" placeholder="8 位邀请码" /></label>
      <template #footer><div class="dialog-actions"><button class="secondary-button" @click="openPlaza">小组广场</button>
        <button class="secondary-button" @click="joinOpen = false">取消</button><button class="primary-button" :disabled="saving" @click="joinGroup">加入</button></div></template>
    </el-dialog>

    <el-dialog :model-value="preview !== null" :title="preview?.name || '文件预览'" width="min(860px, 94vw)" align-center @close="closePreview" @closed="closePreview">
      <div v-if="preview" class="file-preview-body">
        <img v-if="preview.kind === 'image'" :src="preview.url" :alt="preview.name" />
        <iframe v-else-if="preview.kind === 'pdf'" :src="preview.url" class="file-preview-frame" title="PDF 预览"></iframe>
        <div v-else class="file-preview-unsupported">该文件类型暂不支持在线预览，请点击「下载」查看。</div>
      </div>
      <template #footer><div class="dialog-actions"><button class="primary-button" @click="closePreview">关闭</button></div></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.plaza-row { display:flex; align-items:center; flex-wrap:wrap; gap:12px; padding:10px 0 }
.plaza-row strong { flex:1; overflow-wrap:anywhere }
.group-summary-right,.heading-actions { flex-wrap:wrap }
.groups-page{display:block}
.heading-actions{display:flex;gap:8px}
.group-bar{display:flex;gap:8px;flex-wrap:wrap;margin-bottom:14px}
.group-bar button{display:inline-flex;align-items:center;gap:8px;padding:9px 14px;border:1px solid var(--line);border-radius:10px;color:var(--text-secondary);background:var(--surface);font-size:13px}
.group-bar button:hover,.group-bar button.active{border-color:var(--accent);color:var(--accent);background:var(--accent-soft)}
.group-bar button small{color:var(--muted);font-size:11px}
.group-empty-hint{color:var(--muted);font-size:13px;padding:9px 2px}
.group-summary{display:flex;align-items:center;justify-content:space-between;gap:14px;flex-wrap:wrap;padding:16px 18px;margin-bottom:14px}
.group-summary>div{display:flex;align-items:center;gap:10px}
.group-summary strong{color:var(--ink);font-size:17px}
.group-summary-right{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.mute-toggle{padding:8px 12px;border:1px solid var(--line);border-radius:9px;color:var(--text-secondary);background:var(--surface);font-size:12px;white-space:nowrap;cursor:pointer}
.mute-toggle:hover{border-color:var(--accent);color:var(--accent-strong)}
.mute-toggle.on{color:var(--muted);background:var(--surface-soft)}
.group-unread{display:inline-flex;align-items:center;justify-content:center;min-width:18px;height:18px;margin-left:6px;padding:0 5px;border-radius:9px;color:#fff;background:var(--negative);font-size:11px;font-weight:600;font-variant-numeric:tabular-nums}
.code-chip{padding:8px 12px;border:1px solid var(--line);border-radius:9px;color:var(--text-secondary);background:var(--surface-raised);font-size:12px}
.code-chip b{margin-left:6px;color:var(--accent);letter-spacing:.08em}
.group-tabs{display:flex;gap:6px;margin-bottom:12px}
.group-tabs button{padding:8px 16px;border:0;border-radius:9px;color:var(--text-secondary);background:transparent;font-size:13px}
.group-tabs button.active{color:var(--accent-strong);background:var(--accent-soft);font-weight:600}
.group-panel{padding:14px 18px}
.rank-heading{margin:0 0 10px;padding-inline:8px;color:var(--text-secondary);font-size:13px;font-weight:600}
.rank-row{border-top:1px solid var(--line)}
.rank-heading+.rank-row{border-top:0}
.rank-row.me{background:var(--accent-soft);border-radius:8px}
.rank-no{color:var(--accent);font-weight:600;font-variant-numeric:tabular-nums}
.rank-member{display:flex;align-items:center;gap:8px;min-width:0}
.rank-name{min-width:0;color:var(--ink);font-size:13px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.rank-name small{margin-left:6px;color:var(--accent);font-size:11px}
.rank-duration{text-align:right;font-size:14px;white-space:nowrap}
.rank-remove{justify-self:end;white-space:nowrap}
.group-chat-list{height:320px;overflow-y:auto;padding:4px 2px 10px}
.group-chat-row{display:flex;gap:9px;align-items:flex-start;margin-bottom:12px}
.group-chat-row.mine{flex-direction:row-reverse}
.rank-avatar img,.group-chat-avatar img,.file-avatar img{width:100%;height:100%;object-fit:cover;border-radius:50%}
.rank-avatar svg,.group-chat-avatar svg,.file-avatar svg{width:60%;height:60%}
.rank-avatar,.group-chat-avatar{width:30px;height:30px;flex:0 0 auto;display:grid;place-items:center;border-radius:50%;color:var(--accent-strong);background:var(--accent-soft);font-size:13px;font-weight:600}
.group-chat-body{min-width:0;max-width:76%;display:flex;flex-direction:column}
.group-chat-row.mine .group-chat-body{align-items:flex-end}
.group-chat-meta{display:flex;gap:8px;align-items:center;margin-bottom:4px;color:var(--muted);font-size:11px}
.group-chat-meta strong{color:var(--text-secondary);font-weight:600}
.group-chat-bubble{display:inline-block;max-width:100%;padding:8px 12px;border-radius:10px;color:var(--ink);background:var(--surface-raised);font-size:13px;line-height:1.6;text-align:left;overflow-wrap:break-word;word-break:break-word}
.group-chat-row.mine .group-chat-bubble{background:var(--accent-soft)}
.group-chat-form{display:flex;gap:8px;border-top:1px solid var(--line);padding-top:12px}
.group-chat-form input{flex:1;min-width:0;height:38px;padding:0 11px;border:1px solid var(--line);border-radius:9px;outline:0;color:var(--ink);background:var(--surface);font:inherit;font-size:13px}
.group-chat-form input:focus{border-color:var(--accent)}
.files-head{display:flex;justify-content:flex-end;margin-bottom:10px}
.file-input{display:none}
.file-row{display:flex;align-items:center;gap:10px;padding:10px 4px;border-top:1px solid var(--line)}
.file-avatar{width:26px;height:26px;flex:0 0 auto;display:grid;place-items:center;border-radius:50%;color:var(--accent-strong);background:var(--accent-soft);font-size:12px;font-weight:600}
.file-name{flex:1;min-width:0;border:0;background:none;padding:0;text-align:left;color:var(--ink);font-size:13px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;cursor:pointer}
.file-name:hover{color:var(--accent);text-decoration:underline;text-underline-offset:3px}
.file-preview-body{display:flex;align-items:center;justify-content:center;min-height:240px;background:var(--surface-raised);border-radius:8px;padding:10px}
.file-preview-body img{max-width:100%;max-height:70vh;object-fit:contain;border-radius:6px}
.file-preview-frame{width:100%;height:70vh;border:0;border-radius:6px;background:#fff}
.file-preview-unsupported{padding:48px 20px;color:var(--muted);text-align:center}
.file-meta{color:var(--muted);font-size:11px;white-space:nowrap}
.group-form-label{display:flex;flex-direction:column;gap:6px;color:var(--text-secondary);font-size:13px}
.group-form-label input{height:40px;padding:0 11px;border:1px solid var(--line);border-radius:9px;outline:0;color:var(--ink);background:var(--surface);font:inherit;font-size:14px}
.group-form-label input:focus{border-color:var(--accent)}
.dialog-actions{display:flex;justify-content:flex-end;gap:8px}
@media(max-width:600px){.group-summary{padding:13px}.group-chat-list{height:260px}.file-meta{display:none}.heading-actions{flex-direction:column}}
</style>
