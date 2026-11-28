<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api, errorText } from '@/api'

withDefaults(defineProps<{ embedded?: boolean }>(), { embedded: false })
const form = reactive({ dailyBudgetMinutes: 180, dailyTaskLimit: 5, reminderEnabled: false, reminderEmail: '', reminderTime: '08:00' })
const emailConfigured = ref(false)
const loading = ref(true)
const loadError = ref('')
const saving = ref(false)
const exporting = ref(false)

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    const { data } = await api.get('/settings')
    Object.assign(form, data)
    emailConfigured.value = data.emailConfigured
  } catch (error) {
    loadError.value = errorText(error)
  } finally {
    loading.value = false
  }
}

async function save() {
  if (saving.value || loading.value || loadError.value) return
  saving.value = true
  try {
    const { data } = await api.put('/settings', { ...form })
    Object.assign(form, data)
    emailConfigured.value = data.emailConfigured
    ElMessage.success('偏好设置已保存')
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    saving.value = false
  }
}

async function exportCalendar() {
  if (exporting.value) return
  exporting.value = true
  try {
    const { data } = await api.get('/calendar/export.ics', { responseType: 'blob' })
    const url = URL.createObjectURL(data)
    const link = document.createElement('a')
    link.href = url
    link.download = 'studymate-calendar.ics'
    link.click()
    URL.revokeObjectURL(url)
    ElMessage.success('日历文件已下载，可导入 Google、Outlook 或 Apple 日历')
  } catch (error) {
    ElMessage.error(errorText(error))
  } finally {
    exporting.value = false
  }
}

onMounted(load)
</script>

<template>
  <div :class="{ 'embedded-settings': embedded }">
    <div v-if="!embedded" class="page-heading"><div><h1>提醒与日历</h1></div></div>
    <div v-if="loading" class="panel empty-state">正在读取设置…</div>
    <div v-else-if="loadError" class="panel empty-state" role="alert">
      <p>{{ loadError }}</p>
      <button type="button" class="secondary-button" @click="load">重新读取设置</button>
    </div>
    <div v-else class="settings-grid">
      <section class="panel feature-card">
        <h2>在合适的时间提醒我</h2>
        <div class="setting-row">
          <div><strong>启用邮件提醒</strong></div>
          <label class="switch-control" :class="{ 'switch-disabled': !emailConfigured }">
            <input v-model="form.reminderEnabled" type="checkbox" aria-label="启用邮件提醒" :disabled="!emailConfigured"><span></span>
          </label>
        </div>
        <label class="field-label">接收邮箱<input v-model="form.reminderEmail" type="email" placeholder="name@example.com" :disabled="!emailConfigured || !form.reminderEnabled"></label>
        <label class="field-label">提醒时间<input v-model="form.reminderTime" type="time" :disabled="!emailConfigured || !form.reminderEnabled"></label>
        <div class="integration-state" :class="emailConfigured ? 'available' : 'unavailable'"><i></i>{{ emailConfigured ? '邮件服务已配置，保存后按设置发送' : '尚未配置 SMTP，配置后即可开启' }}</div>
      </section>
      <section class="panel feature-card">
        <h2>把计划带到你的日历</h2>
        <button type="button" class="secondary-button calendar-button" :disabled="exporting" @click="exportCalendar">{{ exporting ? '正在生成日历…' : '下载日历文件 (.ics)' }}</button>
      </section>
      <section class="panel feature-card">
        <h2>每天的学习总量</h2>
        <label class="field-label">所有目标合计分钟数<input type="number" min="15" max="1440" v-model.number="form.dailyBudgetMinutes"></label>
        <label class="field-label">每天最多几项任务<input type="number" min="1" max="50" v-model.number="form.dailyTaskLimit"></label>
      </section>
      <div class="settings-actions"><button type="button" class="primary-button" :disabled="saving" @click="save">{{ saving ? '正在保存…' : '保存设置' }}</button></div>
    </div>
  </div>
</template>

<style scoped>
.settings-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16px;align-items:start}.feature-card{min-width:0;padding:20px}.feature-card h2{margin:0 0 12px;font-size:18px!important}.setting-row{display:flex;align-items:center;justify-content:space-between;gap:16px;margin:16px 0;padding:16px 0;border-top:1px solid var(--line);border-bottom:1px solid var(--line)}.setting-row>div{min-width:0}.setting-row strong,.setting-row small{display:block}.setting-row small{margin-top:5px;line-height:1.55}.switch-control{position:relative;flex:0 0 auto;cursor:pointer}.switch-control input{position:absolute;width:1px;height:1px;opacity:0}.switch-control span{position:relative;display:block;width:42px;height:24px;border-radius:12px;background:var(--line-strong);transition:background-color .14s}.switch-control span::after{content:'';position:absolute;top:3px;left:3px;width:18px;height:18px;border-radius:50%;background:#fff;transition:transform .14s}.switch-control input:checked+span{background:var(--accent)}.switch-control input:checked+span::after{transform:translateX(18px)}.switch-control input:focus-visible+span{outline:3px solid color-mix(in srgb,var(--accent) 48%,transparent);outline-offset:2px}.switch-control.switch-disabled{cursor:not-allowed;opacity:.55}.field-label{display:flex;flex-direction:column;gap:6px;margin-top:13px;color:var(--text-secondary);font-size:14px;font-weight:500}.field-label input{width:100%;min-height:42px;padding:9px 11px;border:1px solid var(--line);border-radius:8px;color:var(--ink);background:var(--surface)}.field-label input:disabled{cursor:not-allowed;opacity:.65}.integration-state{display:flex;align-items:center;gap:8px;margin-top:16px;padding:10px 12px;border:1px solid var(--line);border-radius:8px;color:var(--text-secondary);background:var(--surface-raised);font-size:13px;line-height:1.5}.integration-state i{width:7px;height:7px;flex:0 0 auto;border-radius:50%;background:var(--positive)}.integration-state.unavailable i{background:var(--warning)}.calendar-button{margin-top:4px}.settings-actions{grid-column:1/-1;display:flex;align-items:center;justify-content:space-between;gap:16px;color:var(--muted);font-size:13px}.embedded-settings .settings-actions{padding-bottom:4px}
@media(max-width:1100px){.settings-grid{grid-template-columns:1fr}}
@media(max-width:520px){.feature-card{padding:16px}.setting-row{align-items:flex-start}.settings-actions{align-items:stretch;flex-direction:column}.settings-actions .primary-button{width:100%}}
</style>
