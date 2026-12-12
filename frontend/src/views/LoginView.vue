<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import InkField from '@/components/InkField.vue'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

// 登录 / 注册 / 找回密码共用一页，用 ?form= 区分（手机上点返回能回到登录）
const view = computed(() => (['register', 'reset'].includes(route.query.form) ? route.query.form : 'login'))
const mode = ref('password') // password | sms

// 身份：既是注册时的角色，也是登录页上"我在登录哪个端"的显式选择；
// 管理员账号由学校分配，不开放注册。
const ROLES = [
  { value: 'STUDENT', label: '学生', demo: '13800000001' },
  { value: 'TEACHER', label: '教师', demo: '13900000002' },
  { value: 'PARENT', label: '家长', demo: '13700000003' },
  { value: 'ADMIN', label: '管理员', demo: '13600000004' },
]

const form = reactive({
  account: '', // 登录用：手机号或邮箱
  phone: '',
  email: '',
  password: '',
  code: '',
  confirmPassword: '',
  role: 'STUDENT',
  nickname: '',
  grade: '',
})

// 注册与找回密码可以选手机号或邮箱；登录时一个输入框两种都认
const channel = ref('phone')
const EMAIL_RE = /^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/
const PHONE_RE = /^1\d{10}$/

const currentRole = computed(() => ROLES.find((r) => r.value === form.role) || ROLES[0])
const canRegister = computed(() => form.role !== 'ADMIN')

const showPassword = ref(false)
const error = ref('')
const notice = ref('')
const submitting = ref(false)
const countdown = ref(0)
const countdownScene = ref('')
const countdownAccount = ref('')
let timer = null

const PASSWORD_RE = /^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/

// 整页墨色波纹只在电脑屏上画，1023px 以下不挂载组件
const showArt = ref(false)
function syncArt() {
  showArt.value = window.matchMedia('(min-width: 1024px)').matches
}
onMounted(() => {
  syncArt()
  window.addEventListener('resize', syncArt)
})
onBeforeUnmount(() => window.removeEventListener('resize', syncArt))

const scene = computed(() => ({ login: 'LOGIN', register: 'REGISTER', reset: 'RESET' })[view.value])
const usesCode = computed(() => view.value !== 'login' || mode.value === 'sms')
const waiting = computed(() => countdown.value > 0 && countdownScene.value === scene.value && countdownAccount.value === currentAccount())
const submitText = computed(() => {
  if (submitting.value) return '提交中…'
  return { login: '登录', register: '注册并登录', reset: '重置密码' }[view.value]
})

// 切换表单时清掉密码与验证码，手机号保留
watch(view, () => {
  error.value = ''
  form.password = ''
  form.confirmPassword = ''
  form.code = ''
})

// 管理员不能注册：选了管理员又停在注册页时退回登录
watch([form, canRegister], () => {
  if (!canRegister.value && view.value === 'register') goView('login')
}, { deep: true })

function pickChannel(value) {
  channel.value = value
  error.value = ''
  notice.value = ''
}

function pickRole(value) {
  form.role = value
  error.value = ''
}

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

async function demoLogin() {
  if (submitting.value) return
  mode.value = 'password'
  // 登录读的是 account 字段（手机号或邮箱都填这里），phone 只有注册时才用
  form.account = currentRole.value.demo
  form.phone = currentRole.value.demo
  form.password = 'Test1234'
  error.value = ''
  notice.value = ''
  await submit()
}

/** 登录时账号可能是手机号也可能是邮箱 */
function validAccountForLogin() {
  const a = form.account.trim()
  if (mode.value === 'sms' && !PHONE_RE.test(a)) {
    error.value = '短信登录请填写手机号，邮箱请使用密码登录'
    return false
  }
  if (!a) {
    error.value = '请输入手机号或邮箱'
    return false
  }
  if (a.includes('@') ? !EMAIL_RE.test(a) : !PHONE_RE.test(a)) {
    error.value = a.includes('@') ? '请输入正确的邮箱' : '请输入正确的手机号'
    return false
  }
  return true
}

/** 注册 / 找回密码按所选渠道校验 */
function validTarget() {
  if (channel.value === 'email') {
    if (!EMAIL_RE.test(form.email.trim())) {
      error.value = '请输入正确的邮箱'
      return false
    }
    return true
  }
  if (!PHONE_RE.test(form.phone)) {
    error.value = '请输入正确的手机号'
    return false
  }
  return true
}

/** 当前要发验证码 / 重置密码的目标账号 */
function currentAccount() {
  if (view.value === 'login') return form.account.trim()
  return channel.value === 'email' ? form.email.trim().toLowerCase() : form.phone
}

const sending = ref(false)
async function sendCode() {
  if (sending.value || waiting.value) return
  error.value = ''
  if (view.value === 'login' ? !validAccountForLogin() : !validTarget()) return
  const target = currentAccount()
  const purpose = scene.value
  sending.value = true
  try {
    const r = target.includes('@')
      ? await auth.sendEmailCode(target, purpose)
      : await auth.sendCode(target, purpose)
    if (purpose !== scene.value || target !== currentAccount()) return
    clearInterval(timer)
    countdownAccount.value = target
    countdownScene.value = scene.value
    countdown.value = r.resendSeconds || 60
    timer = setInterval(() => {
      countdown.value -= 1
      if (countdown.value <= 0) clearInterval(timer)
    }, 1000)
    if (r.devCode) {
      form.code = r.devCode
      notice.value = '验证码已自动填入'
    } else {
      notice.value = '验证码已发送'
    }
  } catch (e) {
    error.value = e.message
  } finally {
    sending.value = false
  }
}

/** 按后端同样的规则先校验一遍，省一次往返；最终以后端为准 */
function validate() {
  if (view.value === 'login' ? !validAccountForLogin() : !validTarget()) return false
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

/**
 * 身份选择与实际账号角色对不上时，清掉登录态并提示切换，
 * 不能让"选了教师却用学生账号"直接进学生端。
 */
function roleMatches() {
  const actual = auth.user?.role
  if (!actual || actual === form.role) return true
  const label = ROLES.find((r) => r.value === actual)?.label || actual
  auth.clear()
  error.value = `这是${label}账号，请把上面的身份切换为「${label}」再登录`
  return false
}

function goHome() {
  // 只接受站内路径：以 / 开头，但不能是 //host 或 /\host 这种会被浏览器当成外站的写法
  const r = route.query.redirect
  const safe = typeof r === 'string' && r.startsWith('/') && !r.startsWith('//') && !r.startsWith('/\\')
  router.replace(safe ? r : auth.homePath)
}

async function submit() {
  if (submitting.value) return
  error.value = ''
  if (!validate()) return
  submitting.value = true
  try {
    if (view.value === 'register') {
      await auth.register({
        ...(channel.value === 'email'
          ? { email: form.email.trim().toLowerCase() }
          : { phone: form.phone }),
        code: form.code,
        password: form.password,
        confirmPassword: form.confirmPassword,
        role: form.role,
        nickname: form.nickname.trim() || undefined,
        grade: form.role === 'STUDENT' ? form.grade.trim() || undefined : undefined,
      })
      goHome()
    } else if (view.value === 'reset') {
      await auth.resetPassword({
        account: currentAccount(),
        code: form.code,
        newPassword: form.password,
        confirmPassword: form.confirmPassword,
      })
      mode.value = 'password'
      notice.value = '密码已重置，请用新密码登录'
      goView('login', true)
    } else {
      if (mode.value === 'password') await auth.login(form.account.trim(), form.password)
      else await auth.loginBySms(currentAccount(), form.code)
      // 上面选的身份必须和账号真实角色一致，否则会"选教师却进了学生端"
      if (!roleMatches()) return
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
  <div class="login">
    <!-- 整页铺开的墨色数据波纹：只在电脑端渲染 -->
    <InkField v-if="showArt" class="login-art" />

    <header class="brand">
      <div class="brand-mark">错题本</div>
      <p class="brand-sub">错题整理与个性化学习方案</p>
      <span class="brand-rule"></span>
    </header>

    <section class="login-panel">
      <form class="login-card" novalidate @submit.prevent="submit">
        <header class="login-head">
          <h1>{{ view === 'register' ? '注册新账号' : view === 'reset' ? '重置密码' : '登录' }}</h1>
        </header>

        <!-- 身份：先选端，再登录或注册 -->
        <div class="roles" role="radiogroup" aria-label="身份">
          <button
            v-for="r in ROLES"
            :key="r.value"
            type="button"
            role="radio"
            :aria-checked="form.role === r.value"
            :class="{ on: form.role === r.value }"
            @click="pickRole(r.value)"
          >
            {{ r.label }}
          </button>
        </div>

        <div v-if="view === 'login'" v-ink class="modes" role="tablist">
          <button type="button" role="tab" :aria-selected="mode === 'password'" :class="{ on: mode === 'password' }" @click="switchMode('password')">密码登录</button>
          <button type="button" role="tab" :aria-selected="mode === 'sms'" :class="{ on: mode === 'sms' }" @click="switchMode('sms')">短信登录</button>
        </div>
        <div v-else class="form-head">
          <h2 class="serif">{{ view === 'register' ? currentRole.label + '注册' : '找回密码' }}</h2>
          <button type="button" class="link-btn small" @click="goView('login')">返回登录</button>
        </div>

        <!-- 登录：一个输入框，手机号和邮箱都认 -->
        <label v-if="view === 'login'" class="field">
          <span class="label">{{ mode === 'sms' ? '手机号' : '手机号 / 邮箱' }}</span>
          <input v-model.trim="form.account" type="text" autocomplete="username" :placeholder="mode === 'sms' ? '11 位手机号' : '手机号或邮箱'" />
        </label>

        <!-- 注册 / 找回密码：先选用哪种方式接收验证码 -->
        <template v-else>
          <div class="channels">
            <button type="button" :class="{ on: channel === 'phone' }" @click="pickChannel('phone')">手机号</button>
            <button type="button" :class="{ on: channel === 'email' }" @click="pickChannel('email')">邮箱</button>
          </div>
          <label v-if="channel === 'phone'" class="field">
            <span class="label">手机号</span>
            <input v-model.trim="form.phone" type="tel" inputmode="numeric" maxlength="11" autocomplete="tel" placeholder="11 位手机号" />
          </label>
          <label v-else class="field">
            <span class="label">邮箱</span>
            <input v-model.trim="form.email" type="email" maxlength="128" autocomplete="email" placeholder="you@example.com" />
          </label>
        </template>

        <Transition name="swap" mode="out-in">
          <div :key="view === 'login' ? mode : 'multi'" class="field-swap">
            <label v-if="usesCode" class="field">
              <span class="label">验证码</span>
              <span class="row">
                <input v-model.trim="form.code" type="text" inputmode="numeric" maxlength="6" autocomplete="one-time-code" placeholder="6 位数字" />
                <button type="button" class="link-btn small" :disabled="waiting || sending" @click="sendCode">
                  {{ sending ? '发送中…' : waiting ? countdown + ' 秒后重发' : '获取验证码' }}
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
            <span class="label">年级（选填）</span>
            <input v-model="form.grade" type="text" maxlength="16" placeholder="如：八年级" />
          </label>
        </template>

        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <p v-else-if="notice" class="notice">{{ notice }}</p>

        <button class="login-submit" type="submit" :disabled="submitting">{{ submitText }}</button>

        <p v-if="view === 'login'" class="links">
          <button type="button" class="link-btn" @click="goView('reset')">忘记密码</button>
          <button v-if="canRegister" type="button" class="link-btn" @click="goView('register')">注册新账号</button>
          <span v-else class="muted small">管理员账号由学校分配</span>
        </p>

        <div v-if="view === 'login'" class="quick">
          <button type="button" class="quick-btn" :disabled="submitting" @click="demoLogin">
            进入{{ currentRole.label }}端演示
          </button>
        </div>
      </form>
    </section>
  </div>
</template>
<style scoped>
.login {
  position: relative;
  overflow: hidden;

  display: flex;
  align-items: center;
  justify-content: flex-end;

  min-height: 100vh;
  padding: 0 clamp(40px, 7vw, 110px);

  background: var(--sheet);

  /* 跟参考页同一套尺寸变量，取值按本项目的纸墨基调收紧 */
  --r: 10px;
  --r-lg: 18px;
  --ink-45: var(--ink-3);
  --ink-25: #A8A399;
  --rule-soft: #EDE8DE;
  --risk: var(--red);
  --risk-wash: var(--red-wash);
}

/* ---------------- 图案：铺满整页 ---------------- */

.login-art {
  position: absolute;
  inset: 0;
  z-index: 0;
}

/* ---------------- 左上角：品牌 ---------------- */

.brand {
  position: absolute;
  top: clamp(34px, 7vh, 72px);
  left: clamp(40px, 7vw, 110px);
  z-index: 2;

  animation: brand-in .7s cubic-bezier(.22, .61, .36, 1) both;
}

.brand-mark {
  font-family: var(--font-serif);
  font-size: 24px;
  font-weight: 600;
  letter-spacing: .3em;
  text-indent: .3em;
}

.brand-sub {
  margin: 8px 0 0;
  color: var(--ink-45);
  font-size: 12px;
  letter-spacing: .14em;
}

/* 一条会「画」出来的短横线 */
.brand-rule {
  display: block;
  width: 64px;
  height: 1px;
  margin-top: 22px;

  background: var(--ink);
  transform-origin: left;

  animation: rule-in .9s cubic-bezier(.22, .61, .36, 1) .3s both;
}

@keyframes brand-in {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
}

@keyframes rule-in {
  from {
    transform: scaleX(0);
  }
}

/* ---------------- 右侧：表单 ---------------- */

.login-panel {
  position: relative;
  z-index: 2;

  width: min(420px, 100%);

  animation: card-in .6s cubic-bezier(.22, .61, .36, 1) .12s both;
}

.login-card {
  padding: 34px 32px 26px;

  /* 半透明的纸页：背后的波纹被虚化一点，既压得住字，又不把整页图案切成两半 */
  background: rgba(253, 253, 252, .74);
  border: 1px solid rgba(215, 218, 210, .95);
  border-radius: var(--r-lg);

  -webkit-backdrop-filter: blur(8px);
  backdrop-filter: blur(8px);
}

@keyframes card-in {
  from {
    opacity: 0;
    transform: translateY(10px);
  }
}

.login-head h1 {
  margin: 0;
  font-size: 25px;
  font-weight: 500;
  letter-spacing: -.01em;
}

.login-head p {
  margin: 6px 0 24px;
  color: var(--ink-45);
  font-size: 12.5px;
  line-height: 1.6;
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 16px;
}

.field label,
.field .label {
  font-size: 12px;
  color: var(--ink-45);
}

.field input {
  width: 100%;
  height: 38px;
  padding: 0 12px;

  border: 1px solid var(--rule);
  border-radius: var(--r);
  background: var(--sheet);

  color: var(--ink);
  font: inherit;
  font-size: 13.5px;

  outline: none;
  transition: border-color .14s;
}

.field input:focus {
  border-color: var(--ink);
}

.field .row {
  display: flex;
  align-items: center;
  gap: 10px;
}

/* 密码 / 验证码两种登录方式 */
.modes {
  display: flex;
  gap: 22px;
  margin-bottom: 22px;
  border-bottom: 1px solid var(--rule);
}

.modes button {
  padding: 12px 0 9px;
  margin-bottom: -1px;

  border: 0;
  border-bottom: 2px solid transparent;
  background: none;

  color: var(--ink-3);
  font-size: 14px;
  cursor: pointer;

  transition: color .14s, border-color .14s;
}

.modes button:hover {
  color: var(--ink-2);
}

.modes button.on {
  border-bottom-color: var(--ink);
  color: var(--ink);
  font-weight: 600;
}

/* 注册时选身份 */
.channels {
  display: flex;
  gap: 16px;
  margin-bottom: 12px;
}

.channels button {
  padding: 2px 0 4px;
  border: 0;
  border-bottom: 1px solid transparent;
  background: none;
  color: var(--ink-3);
  font: inherit;
  font-size: 12.5px;
  cursor: pointer;
  transition: color .14s, border-color .14s;
}

.channels button.on {
  border-bottom-color: var(--ink);
  color: var(--ink);
  font-weight: 500;
}

.roles {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 6px;
  margin-bottom: 18px;
}

.roles button {
  height: 32px;

  border: 1px solid var(--rule);
  border-radius: var(--r);
  background: var(--sheet);

  color: var(--ink-2);
  font: inherit;
  font-size: 12.5px;
  cursor: pointer;

  transition: color .14s, border-color .14s;
}

.roles button.on {
  border-color: var(--ink);
  background: var(--ink);
  color: var(--sheet);
  font-weight: 500;
}

.links {
  display: flex;
  justify-content: space-between;
  margin: 14px 0 0;
  font-size: 12.5px;
}

.small {
  flex-shrink: 0;
  font-size: 12.5px;
}

.link-btn:disabled {
  color: var(--ink-3);
  cursor: default;
  text-decoration: none;
}

/* 错误提示：红笔批注的框 */
.error {
  margin: 0 0 14px;
  padding: 9px 12px;

  border: 1px solid #E2CFCA;
  border-radius: var(--r);
  background: var(--risk-wash);

  color: var(--risk);
  font-size: 12.5px;
  line-height: 1.5;
}

.notice {
  margin: 0 0 14px;
  color: var(--ink-2);
  font-size: 12.5px;
}

.login-submit {
  width: 100%;
  height: 38px;

  border: 1px solid var(--ink);
  border-radius: var(--r);
  background: var(--ink);

  color: var(--sheet);
  font: inherit;
  font-size: 13.5px;
  cursor: pointer;

  transition: background-color .14s, border-color .14s;
}

.login-submit:hover {
  background: #2E342F;
  border-color: #2E342F;
  color: var(--sheet);
}

.login-submit:disabled {
  opacity: .6;
  cursor: progress;
}

.quick {
  display: grid;
  grid-template-columns: 1fr;
  gap: 8px;
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid var(--rule-soft);
}

.quick-btn {
  height: 32px;
  border: 1px solid var(--rule);
  border-radius: var(--r);
  background: var(--sheet);
  color: var(--ink-2);
  font: inherit;
  font-size: 12.5px;
  cursor: pointer;
  transition: border-color .14s, color .14s;
}

.quick-btn:hover {
  border-color: var(--ink);
  color: var(--ink);
}

.quick-btn:disabled {
  opacity: .6;
  cursor: progress;
}



@media (prefers-reduced-motion: reduce) {
  .brand,
  .brand-rule,
  .login-panel {
    animation: none;
  }
}

@media (max-width: 1023px) {
  /* 小屏：一张白纸，上品牌下表单，没有图案、没有卡片框 */
  .login {
    display: block;
    min-height: 100vh;
    padding: 22px 20px 40px;
    background: var(--sheet);
  }

  /* 双保险：即使脚本没跟上，图案也不显示 */
  .login-art {
    display: none;
  }

  .brand {
    position: static;
  }

  .brand-mark {
    font-size: 19px;
  }

  .brand-rule {
    margin-top: 16px;
  }

  .login-panel {
    width: 100%;
    max-width: 400px;
    margin: 26px 0 0;
  }

  .login-card {
    padding: 0;
    border: 0;
    border-radius: 0;
    background: transparent;
    -webkit-backdrop-filter: none;
    backdrop-filter: none;
  }

  .login-head h1 {
    font-size: 22px;
  }

  .login-head p {
    margin-bottom: 22px;
  }
}
.login-card { background:rgba(255,255,255,.96); box-shadow:0 18px 56px #173c3010; backdrop-filter:none; -webkit-backdrop-filter:none }
.login-submit { background:var(--accent); border-radius:var(--r) }
.login-submit:hover { background:var(--accent-strong) }
.brand-rule { height:3px; background:var(--accent) }
@media (min-width:1024px) { .brand-mark { font-size:32px; letter-spacing:.15em } }
</style>
