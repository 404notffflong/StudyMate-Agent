<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { api, errorText, streamPost, type Goal, type Plan, type PlanView, type Task } from '@/api'
import AdjustmentComparison, { type AdjustmentPreview, type AdjustmentSelection } from '@/components/AdjustmentComparison.vue'
import WeeklySchedule from '@/components/WeeklySchedule.vue'
import TaskEditor from '@/components/TaskEditor.vue'
import { localDateKey } from '@/format'

const route = useRoute(), router = useRouter()
const goals = ref<Goal[]>([]), plans = ref<Plan[]>([])
const selected = ref<PlanView|null>(null), editor = ref<Task|null>(null)
const history = ref<{feedback:string;reply:string}[]>([])
const input = ref(''), status = ref(''), busy = ref(false), loading = ref(true)
const loadError = ref('')
const detailLoading = ref(false)
const requestedPlan = ref<number | null>(null)
const preview = ref<AdjustmentPreview | null>(null)
const today = localDateKey()
const goalName = (id:number) => goals.value.find(g=>g.id===id)?.title
let request = 0

async function select(id:number) {
  const current = ++request
  requestedPlan.value = id
  detailLoading.value = true
  loadError.value = ''
  selected.value=null; history.value=[]; input.value=''; preview.value=null; editor.value=null
  try {
    const [view,chat] = await Promise.all([api.get<PlanView>('/plans/'+id), api.get('/plans/'+id+'/feedback')])
    if (current !== request) return
    selected.value=view.data; history.value=chat.data
    await router.replace({query:{selected:String(id)}})
  } catch(e){
    if(current===request) loadError.value = errorText(e)
  } finally {
    if(current===request) detailLoading.value = false
  }
}
async function load() {
  loading.value = true
  loadError.value = ''
  requestedPlan.value = null
  try {
    const [p,g]=await Promise.all([api.get<Plan[]>('/plans'),api.get<Goal[]>('/goals')])
    goals.value=g.data
    plans.value=g.data.flatMap(goal=>{
      const rows=p.data.filter(plan=>plan.goalId===goal.id)
      const one=rows.find(plan=>plan.status==='ACTIVE') || rows.find(plan=>plan.status==='DRAFT')
      return one?[one]:[]
    })
    const requestedGoal=p.data.find(plan=>plan.id===Number(route.query.selected))?.goalId
    const initial=plans.value.find(plan=>plan.goalId===requestedGoal) || plans.value[0]
    if(initial) await select(initial.id)
  } catch(e){loadError.value = errorText(e)} finally {loading.value=false}
}
function retry() {
  return requestedPlan.value === null ? load() : select(requestedPlan.value)
}
onMounted(load)
const days=computed(()=>{
  const groups=new Map<string,Task[]>()
  for(const t of selected.value?.tasks || []){
    if(!groups.has(t.taskDate)) groups.set(t.taskDate,[])
    groups.get(t.taskDate)!.push(t)
  }
  return [...groups]
})

const view = ref<'agenda' | 'week'>('agenda')
const todayCandidate = computed(() => {
  const plan = selected.value
  const goal = goals.value.find(g => g.id === plan?.plan.goalId)
  if (!goal || goal.startDate > today || goal.deadline < today || plan?.plan.status !== 'ACTIVE'
      || plan.tasks.some(t => t.taskDate === today)) return
  return plan.tasks.find(t => t.taskDate > today && t.status === 'TODO' && !t.actualMinutes && !t.checklist?.some(step => step.done) && t.estimatedMinutes <= goal.dailyMinutes)
})
async function activate(){
  if(!selected.value || busy.value)return
  busy.value=true
  try{selected.value=(await api.post<PlanView>('/plans/'+selected.value.plan.id+'/confirm')).data}
  catch(e){ElMessage.error(errorText(e))}finally{busy.value=false}
}
async function adjust(){
  if(!selected.value || !input.value.trim() || busy.value)return
  const message=input.value.trim()
  busy.value=true; status.value='正在读取你的计划…'
  try{
    preview.value=await streamPost<NonNullable<typeof preview.value>>('/agent/plans/adjust/preview/stream',
      {goalId:selected.value.plan.goalId,feedback:message},s=>{status.value=s})
  }catch(e){ElMessage.error(errorText(e))}finally{busy.value=false;status.value=''}
}
async function applyPreview(selection: AdjustmentSelection) {
  if (!selected.value || !preview.value || busy.value) return
  busy.value = true
  try {
    const { data } = await api.post<PlanView>('/plans/'+selected.value.plan.id+'/adjustments/'+preview.value.token, selection)
    selected.value=data
    history.value.push({feedback:input.value.trim(),reply:data.plan.summary})
    preview.value=null
    input.value=''
    ElMessage.success('后续安排已更新')
  }catch(e){ElMessage.error(errorText(e))}finally{busy.value=false;status.value=''}
}
function saved(task:Task){
  if(selected.value)selected.value.tasks=selected.value.tasks.map(t=>t.id===task.id?task:t).sort((a,b)=>a.taskDate.localeCompare(b.taskDate)||a.id-b.id)
  editor.value=null
}
</script>
<template>
<div class="plans-page">
  <div class="page-heading"><div><h1>学习计划</h1></div>

  </div>
  <div class="plan-tools">
      <div class="view-switch workbench-options" :style="{ '--choice': view === 'agenda' ? 0 : 1 }" role="tablist" aria-label="计划展示方式">
        <button type="button" role="tab" :disabled="busy" :aria-selected="view==='agenda'" :class="{ active: view==='agenda' }" @click="view='agenda'">目标日程</button>
        <button type="button" role="tab" :disabled="busy" :aria-selected="view==='week'" :class="{ active: view==='week' }" @click="view='week'">总周视图</button>
      </div>

    <label v-if="plans.length && view==='agenda'" class="plan-goal-picker">
      <span>学习目标</span>
      <select :value="requestedPlan" :disabled="busy || loading" @change="select(Number(($event.target as HTMLSelectElement).value))">
        <option v-for="plan in plans" :key="plan.id" :value="plan.id">{{ goalName(plan.goalId) }}</option>
      </select>
    </label>
  </div>
  <WeeklySchedule v-if="view==='week'" :goals="goals" />
  <div v-else-if="loading || detailLoading" class="panel empty-state" role="status">正在读取计划…</div>
  <div v-else-if="loadError" class="panel empty-state" role="alert">
    <p>{{ loadError }}</p>
    <button type="button" class="secondary-button" @click="retry">重新读取计划</button>
  </div>
  <div v-else-if="!plans.length" class="panel empty-state plans-onboarding">
    <h2>还没有学习计划</h2>
    <p>在学习目标里选择一个目标并生成计划。</p>
    <RouterLink to="/goals" class="secondary-button">前往学习目标</RouterLink>
  </div>
  <div v-if="selected && view==='agenda'" class="schedule">
    <section class="panel agenda"><header><h2>{{ goalName(selected.plan.goalId) }}</h2><small>{{ days.length }} 天</small></header>
      <button v-if="selected.plan.status==='DRAFT'" class="primary-button" :disabled="busy" @click="activate">启用这份已有计划</button>
      <p v-if="todayCandidate" class="today-gap">今天尚无安排
        <button class="small-action" @click="editor={...todayCandidate, taskDate:today}">将下一项任务移到今天</button>
      </p>
      <details v-if="selected.trace?.length" :key="selected.plan.id" class="workflow-trace">
        <summary>本次计划如何生成</summary>
        <ol><li v-for="line in selected.trace" :key="line">{{ line }}</li></ol>
      </details>

        <div v-for="[day,items] in days" :key="day" class="agenda-day">
          <div class="date-cell"><strong>{{ day.slice(5).replace('-',' / ') }}</strong><small>{{ day===today ? '今天' : new Date(day+'T12:00').toLocaleDateString('zh-CN',{weekday:'short'}) }}</small></div>
          <div><div v-for="task in items" :key="task.id" class="day-item">
            <div><strong>{{ task.title }}</strong><small>{{ task.status==='DONE' ? '已完成' : task.status==='IN_PROGRESS' ? '进行中' : task.status==='SKIPPED' ? '已跳过' : '待开始' }}</small></div>
            <button v-if="selected.plan.status==='ACTIVE'" class="small-action" :disabled="busy" :aria-label="'编辑 '+task.title" @click="editor=task">编辑</button>
          </div></div>
        </div>


    </section>
    <section class="panel plan-chat"><h2>和 AI 调整计划</h2>
      <p v-if="!history.length" class="hint">最近学到哪里了？接下来有多少时间？</p>
      <div v-else class="thread" aria-label="计划对话记录"><div v-for="(turn,i) in [...history].reverse()" :key="history.length-i"><p class="learner">{{ turn.feedback }}</p><p class="reply">{{ turn.reply }}</p></div></div>
      <form @submit.prevent="adjust"><label for="plan-feedback">学习进度与近况</label>
        <textarea id="plan-feedback" v-model="input" rows="3" maxlength="1600" placeholder="例如：循环已经学会了，接下来三天每天只有半小时。" :disabled="busy || selected.plan.status!=='ACTIVE'"></textarea>
        <button class="primary-button" :disabled="busy || !!preview || !input.trim() || selected.plan.status!=='ACTIVE'">{{ busy ? '正在生成…' : '预览后续调整' }}</button>
        <small v-if="status" role="status">{{ status }}</small>
      </form>
    </section>
  </div>
  <TaskEditor v-if="editor" :task="editor" @close="editor=null" @saved="saved"/>
  <AdjustmentComparison v-if="preview" :key="preview.token" :preview="preview" :busy="busy"
    @cancel="preview=null" @apply="applyPreview" />
</div>
</template>
<style scoped>
.plan-tools{display:flex;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:14px}.plan-tools .view-switch{margin-bottom:0}
.plan-goal-picker{display:flex;align-items:center;gap:8px;min-width:0;max-width:100%;color:var(--text-secondary);font-size:13px}
.plan-goal-picker span{white-space:nowrap}
.plan-goal-picker select{width:220px;min-width:0;min-height:40px;padding:7px 10px;border:1px solid var(--line-strong);border-radius:8px;background:var(--surface);color:var(--ink)}
.workflow-trace { margin:12px 0; color:var(--text-secondary); overflow-wrap:anywhere; }
.workflow-trace summary { cursor:pointer; }
.workflow-trace ol { padding-inline-start:1.6em; line-height:1.7; }
.plans-onboarding { display:grid; justify-items:center; gap:10px; }
.plans-onboarding h2 { font-size:18px; color:var(--ink); }
.plans-onboarding a { margin-top:4px; }
.page-heading select,.plan-chat textarea{border:1px solid #cadae3;border-radius:9px;background:white;color:#253e52;padding:9px 12px;max-width:100%}
.view-switch{display:inline-flex;gap:4px;padding:4px;background:var(--surface-raised);border-radius:10px;margin-bottom:14px}
.view-switch button{border:0;background:transparent;color:var(--text-secondary);padding:6px 14px;border-radius:8px;font-size:13px;cursor:pointer}
.view-switch button.active{background:var(--surface);color:var(--accent-strong);font-weight:600;box-shadow:0 1px 3px rgba(16,42,80,.14)}
.schedule{display:grid;grid-template-columns:minmax(0,1.6fr) minmax(270px,.85fr);align-items:start;gap:18px}
.agenda,.plan-chat{padding:clamp(18px,2.4vw,32px);min-width:0}.agenda header,.day-item{display:flex;align-items:center;justify-content:space-between;gap:12px}
.schedule h2{font-size:20px;line-height:1.35}.schedule small,.hint{color:#577080}.agenda header{padding-bottom:18px}.agenda-day{display:grid;grid-template-columns:75px 1fr;border-top:1px solid #e1e9ed;padding:14px 0}
.date-cell small,.day-item small{display:block;font-size:12px}.day-item+.day-item{margin-top:10px}.date-cell strong{color:#397275;font-variant-numeric:tabular-nums}
.small-action{border:1px solid #c8dce1;background:#f3f9fa;color:#29666a;padding:6px 12px;border-radius:8px;flex:none}
.plan-chat{position:sticky;top:15px}.plan-chat form{display:grid;gap:9px;margin-top:14px}.plan-chat textarea{width:100%;resize:vertical}.plan-chat label{font-size:13px;color:#3f5f69}.hint{margin:10px 0;font-size:14px}
.thread{display:flex;flex-direction:column-reverse;max-height:300px;overflow:auto;margin-top:16px}.thread>div{display:grid;gap:5px;padding-block:6px}.learner,.reply{padding:9px 12px;border-radius:10px;overflow-wrap:anywhere;white-space:pre-line}.learner{background:#e8f4ee;justify-self:end}.reply{background:#f2f6fa}
@media(max-width:850px){.schedule{grid-template-columns:1fr}.plan-chat{grid-row:1;position:static}.agenda-day{grid-template-columns:63px 1fr}.page-heading{flex-wrap:wrap}.page-heading select{max-width:min(100%,260px)}}
</style>
