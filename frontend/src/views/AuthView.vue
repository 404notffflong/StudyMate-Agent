<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { errorText } from '@/api'
import BowlGlow from '@/components/BowlGlow.vue'
import SecretInput from '@/components/SecretInput.vue'
import StudyMateAvatar from '@/components/StudyMateAvatar.vue'
import UserAvatar from '@/components/UserAvatar.vue'

const props = defineProps<{ embedded?: boolean }>()
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const registerMode = computed(() => !props.embedded && route.path === '/register')
const username = ref('')
const password = ref('')
const email = ref('')
const busy = ref(false)
const switchingAccount = ref(false)
const error = ref('')
const prefix = props.embedded ? 'welcome' : 'account'

watch(registerMode, () => { password.value = ''; error.value = '' })

async function switchAccount() {
  if (switchingAccount.value) return
  switchingAccount.value = true
  try {
    await auth.signOut().catch(() => {
      // The auth store clears the local session even if logout fails.
    })
    await router.push('/login')
  } finally {
    switchingAccount.value = false
  }
}

async function submit() {
  if (busy.value) return
  error.value = ''
  const name = username.value.trim()
  if (name.length < 3 || password.value.length < 8) {
    error.value = '用户名至少 3 个字符，密码至少 8 个字符'
    return
  }
  busy.value = true
  const registering = registerMode.value
  try {
    if (registering) {
      await auth.register({
        username: name,
        password: password.value,
        email: email.value.trim() || undefined,
      })
    } else {
      await auth.signIn(name, password.value)
    }
    const next = typeof route.query.next === 'string' ? router.resolve(route.query.next) : null
    await router.replace(next?.matched[0]?.path === '/app' || next?.path === '/memories' ? next.fullPath : '/dashboard')
  } catch (reason) {
    error.value = errorText(reason)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <component :is="embedded ? 'div' : 'main'" class="account-page" :class="{ embedded }">
    <BowlGlow v-if="!embedded" instant />
    <RouterLink v-if="!embedded" class="account-back" to="/" aria-label="StudyMate，返回介绍页"><StudyMateAvatar :size="22" /> StudyMate</RouterLink>
    <section class="account-card">
      <p class="account-caption">{{ registerMode ? '新用户注册' : '账户登录' }}</p>
      <template v-if="auth.token">
        <h2>继续你的学习计划</h2>
        <p class="account-help">打开工作台查看今天的任务和进度。</p>
        <div v-if="auth.user" class="account-identity">
          <UserAvatar :size="48" />
          <div class="account-identity-copy">
            <strong>{{ auth.user.username }}</strong>
          </div>
        </div>
        <RouterLink class="account-submit" to="/dashboard">进入工作台 <el-icon><ArrowRight /></el-icon></RouterLink>
        <button class="account-alternate" type="button" :disabled="switchingAccount" @click="switchAccount">{{ switchingAccount ? '正在切换…' : '切换账号' }}</button>
      </template>
      <template v-else>
        <component :is="embedded ? 'h2' : 'h1'">{{ registerMode ? '创建学习空间' : '欢迎回来' }}</component>
        <form class="account-form" @submit.prevent="submit">
          <div class="account-field">
            <label :for="prefix + '-username'">用户名</label>
            <input :id="prefix + '-username'" v-model="username" required minlength="3" maxlength="80" placeholder="至少 3 个字符" autocomplete="username" />
          </div>
          <div v-if="registerMode" class="account-field">
            <label :for="prefix + '-email'">邮箱 <small>可选</small></label>
            <input :id="prefix + '-email'" v-model="email" type="email" maxlength="160" autocomplete="email" />
          </div>
          <div class="account-field">
            <label :for="prefix + '-password'">密码</label>
            <SecretInput :input-id="prefix + '-password'" v-model="password" required :minlength="8" placeholder="至少 8 个字符" aria-label="密码" :autocomplete="registerMode ? 'new-password' : 'current-password'" />
          </div>
          <p v-if="error" class="account-error" role="alert">{{ error }}</p>
          <button class="account-submit" type="submit" :disabled="busy">
            {{ busy ? '正在提交…' : registerMode ? '创建账号' : '登录' }} <el-icon><ArrowRight /></el-icon>
          </button>
        </form>
        <div class="account-switch">
          {{ registerMode ? '已经有账号？' : '第一次使用？' }}
          <RouterLink :to="{ path: registerMode ? '/login' : '/register', query: route.query }">{{ registerMode ? '返回登录' : '创建账号' }}</RouterLink>
        </div>
      </template>
    </section>
    <p class="account-motto">把长期目标，拆成今天的一小步</p>
  </component>
</template>

<style scoped>
.account-page { position: relative; isolation: isolate; display: flex; flex-direction: column; align-items: center; justify-content: center; min-height: 100svh; padding: 110px 24px 64px; color: #0b1d3a; background: white; color-scheme: light; }
.account-page.embedded { background: transparent; }
.account-back { position: absolute; top: 26px; left: clamp(20px,5.7vw,82px); display: flex; align-items: center; gap: 9px; font-size: 17px; font-weight: 500; letter-spacing: -.03em; }
.account-back :deep(circle) { fill: #5b7cf0; }
.account-card { position: relative; width: min(460px,100%); padding: 38px 40px 30px; border-radius: 28px; background: white; box-shadow: 0 1px 0 #0b1d3a0a, 0 30px 70px -30px #0b1d3a47; }
.account-caption { margin: 0 0 12px; color: #435eba; font-size: 13px; font-weight: 550; }
.account-card h1,.account-card h2 { margin: 0 0 20px; font-size: 30px; font-weight: 500; letter-spacing: -.03em; line-height: 1.2; }
.account-help { margin: 8px 0 22px; color: #4d6482; font-size: 14px; }
.account-identity { display:flex; align-items:center; gap:13px; margin-bottom:16px; padding:12px 14px; border:1px solid #dde7f1; border-radius:13px; background:#f6f9fd; }
.account-identity-copy { min-width:0; overflow-wrap:anywhere; }
.account-identity-copy strong { font-size:16px; color:#0b1d3a; }
.account-alternate { display:block; margin:10px auto 0; min-height:40px; padding:0 14px; border:0; border-radius:8px; background:transparent; color:#355585; font-size:14px; }
.account-alternate:is(:hover,:focus-visible) { background:#eef4fa; color:#102a53; }
.account-alternate:disabled { cursor:wait; opacity:.65; }
.account-motto { position: relative; margin: 12px 0 0; color: #526780; font-size: 13px; }
.account-form { display: grid; gap: 14px; }
.account-field label { display: block; margin-bottom: 6px; color: #263d60; font-size: 14px; font-weight: 550; }
.account-field label small { color: #526989; font-weight: 400; }
.account-field input,.account-field :deep(input) { width: 100%; min-height: 46px; padding: 10px 12px; border: 1px solid #cbd8eb; border-radius: 9px; background: #fff; color: #0b1d3a; }
.account-field :deep(input:focus) { outline: 2px solid #8daff1; outline-offset: 1px; }
.account-field :deep(.secret-toggle) { color: #486186; }
.account-submit { display: flex; align-items: center; justify-content: space-between; gap: 10px; width: 100%; min-height: 48px; padding: 0 16px; border: 0; border-radius: 999px; background: #0b1d3a; color: white; font-weight: 600; transition: background-color .22s; }
.account-submit .el-icon { color: #65e8da; transition: transform .25s; }
.account-submit:is(:hover,:focus-visible) { background: #23477e; }
.account-submit:is(:hover,:focus-visible) .el-icon { transform: translateX(3px); }
.account-submit:disabled { opacity: .65; cursor: wait; }
.account-form .account-submit { position: relative; justify-content: center; min-height: 56px; margin-top: 6px; background: #deeffb; color: #0b1d3a; font-weight: 500; }
.account-form .account-submit::after { content: ''; position: absolute; right: 20px; width: 12px; height: 12px; border-radius: 50%; background: #2adacb; transition: transform .3s; }
.account-form .account-submit .el-icon { position: absolute; z-index: 1; right: 19px; color: #0b1d3a; opacity: 0; }
.account-form .account-submit:is(:hover,:focus-visible)::after { transform: scale(2.7); }
.account-form .account-submit:is(:hover,:focus-visible) .el-icon { opacity: 1; transform: none; }
.account-error { margin: 0; color: #a92237; font-size: 13px; }
.account-switch { text-align: center; margin-top: 20px; color: #4d6482; font-size: 14px; }
.account-switch a { margin-left: 5px; color: #2856bf; font-weight: 600; }
@media (max-width: 640px) {
  .account-card { padding: 30px 24px 24px; border-radius: 22px; }
  .account-back { top: 20px; }
}
@media (prefers-reduced-motion: reduce) { .account-submit,.account-submit .el-icon { transition: none; } }
</style>
