<script setup lang="ts">
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api, errorText, type Task } from '@/api'
const props = defineProps<{ task: Task }>()
const emit = defineEmits<{ close: []; saved: [task: Task] }>()
const saving = ref(false)
const t = props.task
const editForm = reactive({ title: t.title, description: t.description || '', taskDate: t.taskDate,
  stage: t.stage || '', estimatedMinutes: t.estimatedMinutes, priority: t.priority, status: t.status })
async function saveEdit() {
  if (!editForm.title.trim() || !editForm.taskDate) return ElMessage.warning('请填写任务名称和日期')
  if (saving.value) return
  saving.value = true
  try {
    const { data } = await api.put<Task>('/tasks/' + t.id, editForm)
    emit('saved', data)
    ElMessage.success('计划和任务已同步')
  } catch (reason) { ElMessage.error(errorText(reason)) }
  finally { saving.value = false }
}
</script>
<template>
<el-dialog model-value @close="emit('close')" title="编辑任务" width="min(520px, 94vw)">
      <div class="edit-form">
        <label>任务名称<input v-model="editForm.title" maxlength="240" /></label>
        <label>任务描述<textarea v-model="editForm.description" rows="3" maxlength="2000" placeholder="学习内容、步骤或产出要求"></textarea></label>
        <div class="edit-row"><label>日期<input v-model="editForm.taskDate" type="date" /></label><label>阶段<input v-model="editForm.stage" maxlength="120" /></label></div>
        <div class="edit-row"><label>预计时长（分钟）<input v-model.number="editForm.estimatedMinutes" type="number" min="15" max="720" step="5" /></label><label>优先级<select v-model="editForm.priority"><option value="HIGH">重要</option><option value="MEDIUM">常规</option><option value="LOW">低优先级</option></select></label></div>
        <label>状态<select v-model="editForm.status"><option value="TODO">待开始</option><option value="IN_PROGRESS">进行中</option><option value="DONE">已完成</option><option value="SKIPPED">已跳过</option></select></label>
      </div>
      <template #footer><div class="dialog-actions"><button class="secondary-button" @click="emit('close')">取消</button><button class="primary-button" :disabled="saving" @click="saveEdit">{{ saving ? '正在保存…' : '保存任务' }}</button></div></template>
    </el-dialog>
</template>
<style scoped>
.edit-form,.edit-form label { display:grid;gap:7px }
.edit-form { gap:14px }
.edit-form input,.edit-form select,.edit-form textarea { width:100%; padding:10px; border:1px solid var(--line);border-radius:8px;background:white;color:var(--ink) }
.edit-row { display:grid; grid-template-columns:1fr 1fr;gap:12px }
.dialog-actions { display:flex;justify-content:flex-end;gap:10px }
</style>