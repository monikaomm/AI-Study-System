<script setup>
import { reactive, ref, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const mode = ref('password') // password | sms
const form = reactive({ phone: '', password: '', code: '' })
const showPassword = ref(false)
const error = ref('')
const notice = ref('')
const submitting = ref(false)
const countdown = ref(0)
let timer = null

const isDev = import.meta.env.DEV
const demoAccounts = [
  { label: '学生', phone: '13800000001' },
  { label: '教师', phone: '13900000002' },
  { label: '家长', phone: '13700000003' },
]

function switchMode(m) {
  mode.value = m
  error.value = ''
  notice.value = ''
}

function fillDemo(a) {
  mode.value = 'password'
  form.phone = a.phone
  form.password = 'Test1234'
  error.value = ''
}

function validPhone() {
  if (!/^1\d{10}$/.test(form.phone)) {
    error.value = '请输入正确的手机号'
    return false
  }
  return true
}

async function sendCode() {
  error.value = ''
  if (!validPhone() || countdown.value > 0) return
  try {
    const r = await auth.sendLoginCode(form.phone)
    countdown.value = r.resendSeconds || 60
    timer = setInterval(() => {
      countdown.value -= 1
      if (countdown.value <= 0) clearInterval(timer)
    }, 1000)
    if (r.devCode) {
      form.code = r.devCode
      notice.value = '开发环境不发短信，验证码已自动填入'
    } else {
      notice.value = '验证码已发送'
    }
  } catch (e) {
    error.value = e.message
  }
}

async function submit() {
  error.value = ''
  if (!validPhone()) return
  if (mode.value === 'password' && !form.password) {
    error.value = '请输入密码'
    return
  }
  if (mode.value === 'sms' && !/^\d{6}$/.test(form.code)) {
    error.value = '验证码为 6 位数字'
    return
  }
  submitting.value = true
  try {
    if (mode.value === 'password') await auth.login(form.phone, form.password)
    else await auth.loginBySms(form.phone, form.code)
    const target = typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/') ? route.query.redirect : auth.homePath
    router.replace(target)
  } catch (e) {
    error.value = e.message
  } finally {
    submitting.value = false
  }
}

onBeforeUnmount(() => clearInterval(timer))
</script>

<template>
  <main class="login">
    <header class="brand">
      <h1 class="serif">错题本</h1>
      <p class="muted">整理错题，找出薄弱点，按周练习</p>
    </header>

    <form class="sheet" novalidate @submit.prevent="submit">
      <div class="modes" role="tablist">
        <button type="button" role="tab" :aria-selected="mode === 'password'" :class="{ on: mode === 'password' }" @click="switchMode('password')">
          密码登录
        </button>
        <button type="button" role="tab" :aria-selected="mode === 'sms'" :class="{ on: mode === 'sms' }" @click="switchMode('sms')">
          验证码登录
        </button>
      </div>

      <label class="field">
        <span class="label">手机号</span>
        <input v-model.trim="form.phone" type="tel" inputmode="numeric" maxlength="11" autocomplete="username" placeholder="11 位手机号" />
      </label>

      <label v-if="mode === 'password'" class="field">
        <span class="label">密码</span>
        <span class="row">
          <input
            v-model="form.password"
            :type="showPassword ? 'text' : 'password'"
            autocomplete="current-password"
            placeholder="8~20 位，含字母和数字"
          />
          <button type="button" class="link-btn small" @click="showPassword = !showPassword">{{ showPassword ? '隐藏' : '显示' }}</button>
        </span>
      </label>

      <label v-else class="field">
        <span class="label">验证码</span>
        <span class="row">
          <input v-model.trim="form.code" type="text" inputmode="numeric" maxlength="6" autocomplete="one-time-code" placeholder="6 位数字" />
          <button type="button" class="link-btn small" :disabled="countdown > 0" @click="sendCode">
            {{ countdown > 0 ? countdown + ' 秒后重发' : '获取验证码' }}
          </button>
        </span>
      </label>

      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <p v-else-if="notice" class="notice">{{ notice }}</p>

      <button class="btn submit" type="submit" :disabled="submitting">{{ submitting ? '登录中…' : '登录' }}</button>
    </form>

    <p v-if="isDev" class="demo muted">
      演示账号（开发环境）：
      <template v-for="(a, i) in demoAccounts" :key="a.phone">
        <span v-if="i > 0"> · </span>
        <button type="button" class="link-btn" @click="fillDemo(a)">{{ a.label }}</button>
      </template>
    </p>
  </main>
</template>

<style scoped>
.login {
  max-width: 400px;
  margin: 0 auto;
  padding: max(48px, 12vh) var(--gutter) 48px;
}

.brand {
  margin-bottom: 28px;
}

.brand h1 {
  font-size: 32px;
  letter-spacing: 2px;
}

.brand p {
  margin: 6px 0 0;
  font-size: 14px;
}

.sheet {
  padding: 8px 24px 24px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

/* 两个登录方式：文字标签 + 下划线，不做成按钮组 */
.modes {
  display: flex;
  gap: 24px;
  margin-bottom: 20px;
  border-bottom: 1px solid var(--rule);
}

.modes button {
  padding: 14px 0 10px;
  border: 0;
  border-bottom: 2px solid transparent;
  margin-bottom: -1px;
  background: none;
  color: var(--ink-3);
  font-size: 15px;
  cursor: pointer;
}

.modes button.on {
  border-bottom-color: var(--accent);
  color: var(--ink);
  font-weight: 600;
}

.field {
  display: block;
  margin-bottom: 18px;
}

.label {
  display: block;
  margin-bottom: 2px;
  color: var(--ink-3);
  font-size: 13px;
}

.row {
  display: flex;
  align-items: center;
  gap: 12px;
}

/* 输入框做成本子上的书写横线 */
input {
  width: 100%;
  height: 40px;
  padding: 0;
  border: 0;
  border-bottom: 1px solid var(--rule-strong);
  border-radius: 0;
  background: transparent;
  color: var(--ink);
  font: inherit;
  font-size: 17px;
  letter-spacing: 0.5px;
}

input::placeholder {
  color: #B4B0A6;
  font-size: 15px;
  letter-spacing: 0;
}

input:focus {
  outline: none;
  border-bottom: 1.5px solid var(--accent);
}

.small {
  flex-shrink: 0;
  font-size: 14px;
}

.link-btn:disabled {
  color: var(--ink-3);
  cursor: default;
  text-decoration: none;
}

.error,
.notice {
  margin: -6px 0 14px;
  font-size: 14px;
}

/* 错误提示：红笔批注 */
.error {
  color: var(--red);
}

.notice {
  color: var(--ink-2);
}

.submit {
  width: 100%;
  margin-top: 6px;
}

.demo {
  margin-top: 18px;
  font-size: 13px;
  text-align: center;
}

.demo .link-btn {
  font-size: 13px;
}
</style>
