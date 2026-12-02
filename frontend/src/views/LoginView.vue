<script setup>
import { computed, reactive, ref, onBeforeUnmount, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

// 登录 / 注册 / 忘记密码共用一页，用 ?form= 区分：手机上点返回能回到登录
const view = computed(() => (['register', 'reset'].includes(route.query.form) ? route.query.form : 'login'))
const mode = ref('password') // 登录方式：password | sms
const form = reactive({ phone: '', password: '', code: '', confirmPassword: '', role: 'STUDENT', nickname: '', grade: '' })
const showPassword = ref(false)
const error = ref('')
const notice = ref('')
const submitting = ref(false)
const countdown = ref(0)
const countdownScene = ref('')
let timer = null

const PASSWORD_RE = /^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/
const ROLES = [
  { value: 'STUDENT', label: '学生' },
  { value: 'TEACHER', label: '教师' },
  { value: 'PARENT', label: '家长' },
]
const scene = computed(() => ({ login: 'LOGIN', register: 'REGISTER', reset: 'RESET' })[view.value])
const usesCode = computed(() => view.value !== 'login' || mode.value === 'sms')
const waiting = computed(() => countdown.value > 0 && countdownScene.value === scene.value)
const submitText = computed(() => {
  if (submitting.value) return '提交中…'
  return { login: '登录', register: '注册并登录', reset: '重置密码' }[view.value]
})

const isDev = import.meta.env.DEV
const demoAccounts = [
  { label: '学生', phone: '13800000001' },
  { label: '教师', phone: '13900000002' },
  { label: '家长', phone: '13700000003' },
  { label: '管理员', phone: '13600000004' },
]

// 切换表单时清掉密码和验证码，手机号保留
watch(view, () => {
  error.value = ''
  form.password = ''
  form.confirmPassword = ''
  form.code = ''
})

function goView(v, keepNotice = false) {
  const query = { ...route.query }
  if (v === 'login') delete query.form
  else query.form = v
  if (!keepNotice) notice.value = ''
  router.push({ query })
}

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
  if (!validPhone() || waiting.value) return
  try {
    const r = await auth.sendCode(form.phone, scene.value)
    clearInterval(timer)
    countdownScene.value = scene.value
    countdown.value = r.resendSeconds || 60
    timer = setInterval(() => {
      countdown.value -= 1
      if (countdown.value <= 0) clearInterval(timer)
    }, 1000)
    if (r.devCode) {
      form.code = r.devCode
      notice.value = '演示环境不发短信，验证码已自动填入'
    } else {
      notice.value = '验证码已发送'
    }
  } catch (e) {
    error.value = e.message
  }
}

/** 按后端同样的规则先校验一遍，省一次往返；最终以后端为准 */
function validate() {
  if (!validPhone()) return false
  if (view.value === 'login' && mode.value === 'password') {
    if (!form.password) error.value = '请输入密码'
  } else if (!/^\d{6}$/.test(form.code)) {
    error.value = '验证码为 6 位数字'
  } else if (view.value !== 'login' && !PASSWORD_RE.test(form.password)) {
    error.value = '密码需 8~20 位且包含字母和数字'
  } else if (view.value !== 'login' && form.password !== form.confirmPassword) {
    error.value = '两次输入的密码不一致'
  }
  return !error.value
}

function goHome() {
  // 只接受站内路径：以 / 开头，但不能是 //host 或 /\host 这种会被浏览器当成外站的写法
  const r = route.query.redirect
  const safe = typeof r === 'string' && r.startsWith('/') && !r.startsWith('//') && !r.startsWith('/\\')
  const target = safe ? r : auth.homePath
  router.replace(target)
}

async function submit() {
  error.value = ''
  if (!validate()) return
  submitting.value = true
  try {
    if (view.value === 'register') {
      await auth.register({
        phone: form.phone,
        code: form.code,
        password: form.password,
        confirmPassword: form.confirmPassword,
        role: form.role,
        nickname: form.nickname.trim() || undefined,
        grade: form.role === 'STUDENT' ? form.grade.trim() || undefined : undefined,
      })
      goHome()
    } else if (view.value === 'reset') {
      await auth.resetPassword({ phone: form.phone, code: form.code, newPassword: form.password, confirmPassword: form.confirmPassword })
      mode.value = 'password'
      notice.value = '密码已重置，请用新密码登录'
      goView('login', true)
    } else {
      if (mode.value === 'password') await auth.login(form.phone, form.password)
      else await auth.loginBySms(form.phone, form.code)
      goHome()
    }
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
    <section class="login-panel">
      <aside class="brand-side">
        <div class="brand-mark" aria-hidden="true">错</div>
        <h1 class="serif">错题本</h1>
        <p class="lede">整理错题，找出薄弱点，按周练习</p>
        <ul class="features">
          <li>拍照录入错题，自动识别知识点</li>
          <li>按薄弱点生成每周学习方案</li>
          <li>教师看班级学情，家长看学情周报</li>
        </ul>
      </aside>

      <div class="form-side">
        <form class="sheet" novalidate @submit.prevent="submit">
          <div v-if="view === 'login'" v-ink class="modes" role="tablist">
            <button type="button" role="tab" :aria-selected="mode === 'password'" :class="{ on: mode === 'password' }" @click="switchMode('password')">
              密码登录
            </button>
            <button type="button" role="tab" :aria-selected="mode === 'sms'" :class="{ on: mode === 'sms' }" @click="switchMode('sms')">
              验证码登录
            </button>
          </div>
          <div v-else class="form-head">
            <h2 class="serif">{{ view === 'register' ? '注册新账号' : '忘记密码' }}</h2>
            <button type="button" class="link-btn small" @click="goView('login')">返回登录</button>
          </div>

          <div v-if="view === 'register'" class="field">
            <span class="label">我是</span>
            <div class="roles" role="radiogroup" aria-label="身份">
              <button
                v-for="r in ROLES"
                :key="r.value"
                type="button"
                role="radio"
                :aria-checked="form.role === r.value"
                :class="{ on: form.role === r.value }"
                @click="form.role = r.value"
              >
                {{ r.label }}
              </button>
            </div>
          </div>

          <label class="field">
            <span class="label">手机号</span>
            <input v-model.trim="form.phone" type="tel" inputmode="numeric" maxlength="11" autocomplete="username" placeholder="11 位手机号" />
          </label>

          <!-- 登录时在「密码 / 验证码」之间淡出淡入；注册和找回要两个都填，不切换 -->
          <Transition name="swap" mode="out-in">
            <div :key="view === 'login' ? mode : 'multi'" class="field-swap">
              <label v-if="usesCode" class="field">
                <span class="label">验证码</span>
                <span class="row">
                  <input v-model.trim="form.code" type="text" inputmode="numeric" maxlength="6" autocomplete="one-time-code" placeholder="6 位数字" />
                  <button type="button" class="link-btn small" :disabled="waiting" @click="sendCode">
                    {{ waiting ? countdown + ' 秒后重发' : '获取验证码' }}
                  </button>
                </span>
              </label>
              <label v-if="!(view === 'login' && mode === 'sms')" class="field">
                <span class="label">{{ view === 'reset' ? '新密码' : '密码' }}</span>
                <span class="row">
                  <input
                    v-model="form.password"
                    :type="showPassword ? 'text' : 'password'"
                    :autocomplete="view === 'login' ? 'current-password' : 'new-password'"
                    placeholder="8~20 位，含字母和数字"
                  />
                  <button type="button" class="link-btn small" @click="showPassword = !showPassword">{{ showPassword ? '隐藏' : '显示' }}</button>
                </span>
              </label>
            </div>
          </Transition>

          <label v-if="view !== 'login'" class="field">
            <span class="label">再输一次</span>
            <input v-model="form.confirmPassword" :type="showPassword ? 'text' : 'password'" autocomplete="new-password" placeholder="和上面一致" />
          </label>

          <template v-if="view === 'register'">
            <label class="field">
              <span class="label">昵称（选填）</span>
              <input v-model="form.nickname" type="text" maxlength="32" autocomplete="nickname" placeholder="怎么称呼你" />
            </label>
            <label v-if="form.role === 'STUDENT'" class="field">
              <span class="label">年级（选填，第一次做练习前要补上）</span>
              <input v-model="form.grade" type="text" maxlength="16" placeholder="如：八年级" />
            </label>
          </template>

          <p v-if="error" class="error" role="alert">{{ error }}</p>
          <p v-else-if="notice" class="notice">{{ notice }}</p>

          <button class="btn submit" type="submit" :disabled="submitting">{{ submitText }}</button>

          <p v-if="view === 'login'" class="links">
            <button type="button" class="link-btn" @click="goView('reset')">忘记密码</button>
            <button type="button" class="link-btn" @click="goView('register')">注册新账号</button>
          </p>
        </form>

        <p v-if="isDev && view === 'login'" class="demo muted">
          演示账号（开发环境）：
          <template v-for="(a, i) in demoAccounts" :key="a.phone">
            <span v-if="i > 0"> · </span>
            <button type="button" class="link-btn" @click="fillDemo(a)">{{ a.label }}</button>
          </template>
        </p>
      </div>
    </section>
  </main>
</template>

<style scoped>
/* 登录页：居中的一张"对折的纸"，左边品牌、右边表单 */
.login {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100vh;
  padding: 24px var(--gutter);
  background: var(--paper);
}

.login-panel {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  width: 100%;
  max-width: 940px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
  overflow: hidden;
  animation: panel-in 0.42s var(--ease) both;
}

@media (prefers-reduced-motion: reduce) {
  .login-panel {
    animation: none;
  }
}

@keyframes panel-in {
  from {
    opacity: 0;
    transform: translateY(10px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

/* 左：品牌与三条特性 */
.brand-side {
  padding: 24px;
  border-bottom: 1px solid var(--rule);
  background: var(--accent-wash);
}

.brand-mark {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  margin-bottom: 12px;
  border-radius: var(--radius);
  background: var(--accent);
  color: #fff;
  font-family: var(--font-serif);
  font-size: 19px;
}

.brand-side h1 {
  font-size: 24px;
  letter-spacing: 2px;
}

.brand-side .lede {
  margin: 6px 0 0;
  color: var(--ink-2);
  font-size: 14px;
}

.features {
  margin: 16px 0 0;
  padding: 0;
  list-style: none;
}

.features li {
  position: relative;
  margin-top: 8px;
  padding-left: 20px;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.65;
}

/* 勾：两条细线拼的，不用图标字体 */
.features li::before {
  content: "";
  position: absolute;
  left: 3px;
  top: 7px;
  width: 9px;
  height: 5px;
  border-left: 1.5px solid var(--accent);
  border-bottom: 1.5px solid var(--accent);
  transform: rotate(-45deg);
}

/* 手机上不显示特性列表，只留品牌头 */
@media (max-width: 899px) {
  .features {
    display: none;
  }
}

/* 右：表单。外框由 .login-panel 承担，这里不再画卡片 */
.form-side {
  min-width: 0;
  padding: 24px 24px 28px;
}

.sheet {
  padding: 0;
  border: 0;
  border-radius: 0;
  background: transparent;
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
  transition: color var(--dur) var(--ease), border-color var(--dur) var(--ease);
}

.modes button:hover {
  color: var(--ink-2);
}

.modes button.on {
  border-bottom-color: var(--accent);
  color: var(--ink);
  font-weight: 600;
}

.form-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding: 14px 0 10px;
  margin-bottom: 20px;
  border-bottom: 1px solid var(--rule);
}

.form-head h2 {
  font-size: 17px;
}

/* 身份三选一：方角细框，选中用墨绿 */
.roles {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  margin-top: 6px;
}

.roles button {
  height: 38px;
  border: 1px solid var(--rule-strong);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink-2);
  font-size: 15px;
  cursor: pointer;
  transition: color var(--dur) var(--ease), border-color var(--dur) var(--ease), background-color var(--dur) var(--ease);
}

.roles button:not(.on):hover {
  border-color: var(--ink-3);
}

.roles button.on {
  border-color: var(--accent);
  background: var(--accent-wash);
  color: var(--accent);
  font-weight: 500;
}

.links {
  display: flex;
  justify-content: space-between;
  margin: 14px 0 0;
  font-size: 14px;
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

/* 宽屏：左栏固定 380，右栏自适应 */
@media (min-width: 900px) {
  .login-panel {
    grid-template-columns: 380px minmax(0, 1fr);
    min-height: 520px;
  }

  .brand-side {
    display: flex;
    flex-direction: column;
    justify-content: center;
    padding: 44px 36px;
    border-bottom: 0;
    border-right: 1px solid var(--rule);
  }

  .brand-side h1 {
    font-size: 30px;
  }

  .brand-side .lede {
    font-size: 15px;
    line-height: 1.8;
  }

  .form-side {
    display: flex;
    flex-direction: column;
    justify-content: center;
    padding: 44px 44px 32px;
  }

  .demo {
    text-align: left;
  }
}
</style>
