<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Aim, Box, Delete, EditPen, ArrowRight, Calendar, Clock, Plus } from '@element-plus/icons-vue'
import { api, errorText, streamPost, type Goal, type Task, type Plan, type PlanView } from '@/api'
import { permanentlyDeleteGoal } from '@/goalActions'
import { completion } from '@/checklist'
import { localDateKey } from '@/format'
import { goalDeadline, goalDurationDays } from '@/goalDates'

const router = useRouter()
const route = useRoute()
const goals = ref<Goal[]>([])
const tasks = ref<Task[]>([])
const plans = ref<Plan[]>([])
const loading = ref(true)
const saving = ref(false)
const generating = ref<number | null>(null)
const agentStatus = ref('')
const dialog = ref(false)
const editingId = ref<number | null>(null)
const autoDeadline = ref(false)
const form = reactive({
  title: '', description: '', startDate: localDateKey(), deadline: '',
  dailyMinutes: 120, currentLevel: '初学者', expectedOutcome: '',
})
const activeCount = computed(() => goals.value.filter((goal) => goal.status === 'ACTIVE').length)
const durationDays = computed(() => goalDurationDays(form.title))
const suggestedDeadline = computed(() => durationDays.value ? goalDeadline(form.startDate, durationDays.value) : '')

watch([() => form.startDate, durationDays], () => {
  if (autoDeadline.value) form.deadline = goalDeadline(form.startDate, durationDays.value ?? 15)
}, { flush: 'sync' })

function mismatchInfo(goal: Goal): { days: number; suggested: string } | null {
  const days = goalDurationDays(goal.title)
  if (!days) return null
  const suggested = goalDeadline(goal.startDate, days)
  return suggested && suggested !== goal.deadline ? { days, suggested } : null
}

async function syncDeadline(goal: Goal) {
  const info = mismatchInfo(goal)
  if (!info) return
  try {
    await api.put('/goals/' + goal.id, {
      title: goal.title,
      description: goal.description,
      startDate: goal.startDate,
      deadline: info.suggested,
      dailyMinutes: goal.dailyMinutes,
      currentLevel: goal.currentLevel,
      expectedOutcome: goal.expectedOutcome,
    })
    ElMessage.success(`截止日期已按「${info.days} 天」更新为 ${info.suggested}`)
    await load()
  } catch (error) {
    ElMessage.error(errorText(error))
  }
}

function dateFixText(goal: Goal) {
  const info = mismatchInfo(goal)
  return info ? `标题写了 ${info.days} 天，但日期只到 ${goal.deadline}，建议截止 ${info.suggested}。` : ''
}

function hasPlan(goal: Goal) {
  return plans.value.find((plan) => plan.goalId === goal.id && plan.status === 'ACTIVE') || plans.value.find((plan) => plan.goalId === goal.id && plan.status === 'DRAFT')
}

async function load() {
  loading.value = true
  try {
    const [goalRows, taskRows, planRows] = await Promise.all([api.get('/goals'), api.get('/tasks'), api.get('/plans')])
    goals.value = goalRows.data
    tasks.value = taskRows.data
    plans.value = planRows.data
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    loading.value = false
  }
}

function resetForm(goal?: Goal) {
  autoDeadline.value = false
  editingId.value = goal?.id || null
  form.title = goal?.title || ''
  form.description = goal?.description || ''
  form.startDate = goal?.startDate || localDateKey()
  form.deadline = goal?.deadline || goalDeadline(form.startDate, 15)
  form.dailyMinutes = goal?.dailyMinutes || 120
  form.currentLevel = goal?.currentLevel || '初学者'
  form.expectedOutcome = goal?.expectedOutcome || ''
  autoDeadline.value = !goal
  dialog.value = true
}

async function saveGoal() {
  if (saving.value) return
  if (!/\p{L}/u.test(form.title)) return ElMessage.warning('目标名称需要写明学习内容，例如「30 天掌握 Python 基础」')
  if (form.description.trim() && !/\p{L}/u.test(form.description)) return ElMessage.warning('目标描述需要说明学习内容，也可以留空')
  if (!form.deadline || form.deadline < form.startDate) return ElMessage.warning('截止日期需要晚于开始日期')
  saving.value = true
  try {
    if (editingId.value) await api.put('/goals/' + editingId.value, { ...form })
    else await api.post('/goals', { ...form })
    ElMessage.success(editingId.value ? '目标已更新' : '目标已创建')
    dialog.value = false
    await load()
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    saving.value = false
  }
}

async function makePlan(goal: Goal) {
  if (generating.value !== null) return
  const existing = hasPlan(goal)
  if (existing) return router.push({path: '/plans', query: { selected: existing.id }})
  generating.value = goal.id
  agentStatus.value = '正在连接多 Agent 工作流…'
  try {
    const data = await streamPost<PlanView>('/agent/plans/generate/stream', { goalId: goal.id }, (message) => { agentStatus.value = message })
    ElMessage.success('学习计划已生成')
    router.push({ path: '/plans', query: { selected: data.plan.id } })
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    generating.value = null
    agentStatus.value = ''
  }
}

async function archiveGoal(goal: Goal) {
  try {
    await api.delete('/goals/' + goal.id)
    ElMessage.success('已归档，可在「设置 → 已归档目标」查看')
    await load()
  } catch (error) {
    ElMessage.error(errorText(error))
  }
}

async function removeGoal(goal: Goal) {
  try {
    if (await permanentlyDeleteGoal(goal)) { ElMessage.success('目标已永久删除'); await load() }
  } catch (error) { ElMessage.error(errorText(error)) }
}

function progress(goal: Goal) {
  const rows = tasks.value.filter((task) => task.goalId === goal.id)
  return completion(rows).percent
}
function remaining(goal: Goal) {
  const left = Math.ceil((new Date(goal.deadline + 'T00:00:00').getTime() - Date.now()) / 86400000)
  return Math.max(0, left)
}

watch(() => route.query.action, action => {
  if (action !== 'create') return
  resetForm()
  const query = { ...route.query }
  delete query.action
  void router.replace({ query })
}, { immediate: true })
onMounted(load)
</script>

<template>
  <div class="goals-page">
    <div class="page-heading">
      <div><h1>学习目标</h1></div>
      <button class="primary-button" @click="resetForm()"><el-icon><Plus /></el-icon>新建目标</button>
    </div>
    <div class="goal-summary"><div><span class="summary-label">进行中的目标</span><strong>{{ activeCount }}</strong></div><div class="summary-divider"></div><div><span class="summary-label">已排入计划的任务</span><strong>{{ tasks.length }}</strong></div></div>
    <div v-if="agentStatus" class="agent-progress panel"><span class="progress-spinner"></span><div><strong>多 Agent 正在协作</strong><small>{{ agentStatus }}</small></div></div>
    <div v-if="loading" class="panel empty-state">正在读取你的目标…</div>
    <div v-else-if="goals.length" class="goal-grid">
      <article v-for="(goal, index) in goals" :key="goal.id" class="goal-card panel">
        <div class="goal-card-head"><div class="goal-symbol" :class="'symbol-' + (index % 4)"><el-icon><Aim /></el-icon></div><div class="goal-card-actions"><button @click="resetForm(goal)"><el-icon><EditPen/></el-icon>编辑</button><button title="归档后可在设置中查看" @click="archiveGoal(goal)"><el-icon><Box/></el-icon>归档</button><button class="goal-delete" :aria-label="'删除 '+goal.title" @click="removeGoal(goal)"><el-icon><Delete/></el-icon>删除</button></div></div>
        <div class="goal-badges"><span class="soft-tag">{{ goal.currentLevel || '未填写基础' }}</span><span class="goal-days">{{ remaining(goal) }} 天剩余</span></div>
        <h2>{{ goal.title }}</h2><p class="goal-description">{{ goal.description || goal.expectedOutcome || '继续推进这个学习目标。' }}</p>
        <div class="goal-progress-line"><div><span>{{ progress(goal) === 100 ? '已完成' : '当前计划进度' }}</span><b>{{ progress(goal) }}%</b></div><div class="goal-progress"><span :style="{ width: progress(goal) + '%' }"></span></div></div>
        <div class="goal-meta"><span><el-icon><Calendar /></el-icon>{{ goal.startDate }} — {{ goal.deadline }}</span><span><el-icon><Clock /></el-icon>每天 {{ goal.dailyMinutes }} 分钟</span></div>
        <div v-if="mismatchInfo(goal)" class="goal-date-fix">
          <span>{{ dateFixText(goal) }}</span>
          <button type="button" class="goal-date-fix-button" @click="syncDeadline(goal)">一键更正</button>
        </div>
        <div class="goal-card-footer"><span class="outcome-text">{{ goal.expectedOutcome || '预期成果待补充' }}</span><button class="plan-button" :disabled="generating === goal.id" :title="hasPlan(goal) ? '查看或调整学习计划' : '生成学习计划'" @click="makePlan(goal)"><el-icon><Calendar /></el-icon>{{ generating === goal.id ? (hasPlan(goal) ? '正在重新规划…' : '正在规划…') : (hasPlan(goal) ? '打开计划' : '生成计划') }} <el-icon><ArrowRight /></el-icon></button></div>
      </article>
    </div>
    <div v-else class="panel goals-empty"><div class="empty-icon"><el-icon><Aim /></el-icon></div><h2>给学习一个清晰的方向</h2><p>添加目标、截止日期和每日时间，StudyMate 会安排每天的学习任务。</p><button class="primary-button" @click="resetForm()"><el-icon><Plus /></el-icon>新建第一个目标</button></div>

    <el-dialog v-model="dialog" :title="editingId ? '编辑学习目标' : '创建学习目标'" width="min(520px, 94vw)" destroy-on-close>
      <div class="goal-form">
        <label>目标名称<input v-model="form.title" maxlength="180" placeholder="例如：30 天掌握 Python 基础" /></label>
        <label>目标描述<textarea v-model="form.description" maxlength="2000" rows="3" placeholder="学习范围、重点内容或你现在遇到的困难"></textarea></label>
        <div class="form-row"><label>开始日期<input v-model="form.startDate" type="date" /></label><label>截止日期<input v-model="form.deadline" type="date" :min="form.startDate" @input="autoDeadline = false" /></label></div>
        <div v-if="suggestedDeadline && suggestedDeadline !== form.deadline" class="goal-date-hint">
          <span>标题写了 {{ durationDays }} 天，建议截止日期为 {{ suggestedDeadline }}（含开始当天）。</span>
          <button type="button" class="goal-date-review" @click="form.deadline = suggestedDeadline">使用建议日期</button>
        </div>
        <div class="form-row"><label>每日可用时间（分钟）<input v-model.number="form.dailyMinutes" type="number" min="15" max="720" step="15" /></label><label>当前基础<select v-model="form.currentLevel"><option>初学者</option><option>有一些基础</option><option>正在进阶</option><option>复习巩固</option></select></label></div>
        <label>预期成果<input v-model="form.expectedOutcome" maxlength="500" placeholder="例如：完成一个可以展示的项目" /></label>
      </div>
      <template #footer><div class="dialog-actions"><button class="secondary-button" @click="dialog = false">取消</button><button class="primary-button" :disabled="saving" @click="saveGoal">{{ saving ? '正在保存…' : '保存目标' }}</button></div></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.goal-date-hint{display:flex;flex-wrap:wrap;align-items:baseline;column-gap:12px;row-gap:4px;color:var(--text-secondary);font-size:13px}
.goal-date-review{border:0;background:none;padding:0;color:var(--accent-strong);font:inherit;text-align:start;text-decoration:underline;text-underline-offset:3px}
.goal-card>.goal-date-review{margin-top:8px;font-size:12px}
.goal-date-fix{display:flex;align-items:center;justify-content:space-between;gap:10px;margin-top:12px;padding:9px 11px;border:1px solid color-mix(in srgb,var(--accent) 28%,var(--line));border-radius:8px;background:var(--accent-soft);color:var(--text-secondary);font-size:12px;line-height:1.5}
.goal-date-fix-button{flex:0 0 auto;border:1px solid var(--accent);background:var(--accent);color:#fff;border-radius:6px;padding:5px 10px;font-size:12px;font-weight:500;white-space:nowrap}
.goal-date-fix-button:hover{background:var(--accent-strong);border-color:var(--accent-strong)}
.goal-summary{background:var(--accent-soft);border:1px solid var(--line);border-radius:13px;display:flex;align-items:center;gap:21px;padding:14px 18px;margin-bottom:19px}.goal-summary>div:first-child,.goal-summary>div:nth-child(3){display:flex;align-items:center;gap:10px}.summary-label{font-size:11px;color:var(--muted)}.goal-summary strong{color:var(--ink);font-size:18px}.summary-divider{height:25px;width:1px;background:var(--line)}.summary-tip{margin-left:auto;color:var(--muted);font-size:11px;display:flex;align-items:center;gap:6px}.goal-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:15px}.goal-card{padding:19px 20px;min-width:0}.goal-card-head{display:flex;align-items:center;justify-content:space-between}.goal-symbol{width:38px;height:38px;border-radius:12px;display:grid;place-items:center;font-size:17px}.symbol-0{background:var(--accent-soft);color:var(--accent)}.symbol-1{background:var(--blue-50);color:var(--accent-strong)}.symbol-2{background:var(--blue-50);color:var(--accent-strong)}.symbol-3{background:var(--accent-soft);color:var(--accent)}.goal-card-actions{display:flex;gap:5px}.goal-card-actions button{border:0;background:transparent;color:var(--muted);font-size:11px;padding:5px}.goal-card-actions button:hover{color:var(--accent)}.goal-badges{display:flex;align-items:center;gap:9px;margin-top:14px}.goal-days{font-size:11px;color:var(--muted)}.goal-card h2{margin:10px 0 5px;font-size:16px;color:var(--ink)}.goal-description{margin:0;color:var(--text-secondary);font-size:11px;line-height:1.7;min-height:32px}.goal-progress-line{margin-top:16px}.goal-progress-line>div:first-child{display:flex;justify-content:space-between;font-size:11px;color:var(--muted);margin-bottom:7px}.goal-progress-line b{color:var(--accent)}.goal-meta{display:flex;justify-content:space-between;gap:8px;margin-top:14px;color:var(--muted);font-size:10px}.goal-meta span{display:flex;align-items:center;gap:4px}.goal-card-footer{border-top:1px solid var(--line);margin-top:14px;padding-top:12px;display:flex;align-items:center;justify-content:space-between;gap:8px}.outcome-text{color:var(--muted);font-size:10px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.plan-button{border:1px solid var(--accent);background:var(--accent);color:#fff;border-radius:6px;padding:8px 12px;white-space:nowrap;font-size:12px;font-weight:500;display:flex;align-items:center;gap:5px}.plan-button:hover{background:var(--accent-strong);border-color:var(--accent-strong)}.goals-empty{text-align:center;padding:55px 20px}.goals-empty h2{font-size:17px;margin:0 0 7px;color:var(--ink)}.goals-empty p{font-size:12px;color:var(--muted);max-width:380px;margin:0 auto 17px;line-height:1.8}.goal-form{display:flex;flex-direction:column;gap:14px}.goal-form label{display:flex;flex-direction:column;gap:6px;color:var(--text-secondary);font-size:11px;font-weight:600}.goal-form input,.goal-form textarea,.goal-form select{width:100%;border:1px solid var(--line);border-radius:8px;padding:10px 11px;color:var(--ink);background:white;font-size:12px;outline:none;resize:vertical}.goal-form input:focus,.goal-form textarea:focus,.goal-form select:focus{border-color:var(--accent)}.form-row{display:grid;grid-template-columns:1fr 1fr;gap:12px}.dialog-actions{display:flex;justify-content:flex-end;gap:8px}
@media(max-width:760px){.goal-grid{grid-template-columns:1fr}.goal-summary{gap:11px;padding:11px}.summary-tip{display:none}.goal-meta{flex-wrap:wrap}}
</style>
