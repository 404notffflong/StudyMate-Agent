<script setup lang="ts">
import { ref } from 'vue'
import { Hide, View } from '@element-plus/icons-vue'

withDefaults(defineProps<{
  modelValue: string
  placeholder?: string
  autocomplete?: string
  maxlength?: number
  disabled?: boolean
  inputName?: string
  inputId?: string
  ariaLabel?: string
  required?: boolean
  minlength?: number
}>(), { placeholder: '', autocomplete: 'new-password', maxlength: 300, disabled: false, inputName: '', ariaLabel: '密钥或密码', required: false, minlength: undefined })
const emit = defineEmits<{ (event: 'update:modelValue', value: string): void }>()
const visible = ref(false)
</script>

<template>
  <div class="secret-control">
    <input
      :id="inputId"
      :value="modelValue"
      :type="visible ? 'text' : 'password'"
      :placeholder="placeholder"
      :autocomplete="autocomplete"
      :maxlength="maxlength"
      :disabled="disabled"
      :name="inputName || undefined"
      :aria-label="ariaLabel"
      :required="required"
      :minlength="minlength"
      @input="emit('update:modelValue', ($event.target as HTMLInputElement).value)"
    />
    <button
      type="button"
      class="secret-toggle"
      :disabled="disabled"
      :aria-label="visible ? '隐藏输入内容' : '显示输入内容'"
      :title="visible ? '隐藏' : '显示'"
      :aria-pressed="visible"
      @click="visible = !visible"
    >
      <el-icon><Hide v-if="visible" /><View v-else /></el-icon>
    </button>
  </div>
</template>

<style scoped>
.secret-control{position:relative;display:block;width:100%}.secret-control input{padding-right:46px!important}.secret-toggle{position:absolute;top:50%;right:5px;display:grid;place-items:center;width:36px;height:36px;padding:0;transform:translateY(-50%);border:0;border-radius:8px;color:var(--muted,var(--muted));background:transparent;cursor:pointer}.secret-toggle:hover,.secret-toggle:focus-visible{color:var(--accent,#2563eb);background:var(--accent-soft,var(--blue-50))}.secret-toggle:focus-visible{outline:2px solid var(--accent,#2563eb);outline-offset:1px}.secret-toggle:disabled{cursor:not-allowed;opacity:.5}
</style>
