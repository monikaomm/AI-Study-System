<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showToast, showConfirmDialog } from 'vant'
import { http } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import { useNotificationStore } from '@/stores/notifications'
import MobilePage from '@/components/MobilePage.vue'
import AuthImage from '@/components/AuthImage.vue'
import AppIcon from '@/components/AppIcon.vue'
import { monthDay } from '@/utils/format'

// 学生 / 家长的"我的"（UC-C-04 账号管理、UC-P-09 家长账户、UC-C-07 设置与隐私入口）；教师端在 views/teacher/AccountView.vue
const auth = useAuthStore()
const notes = useNotificationStore()
const router = useRouter()
const me = ref(null)
const open = ref('') // 当前展开的表单：nickname | profile | password | phone | delete
const busy = ref(false)
const error = ref('')
const isStudent = computed(() => auth.role === 'STUDENT')
const home = computed(() => (isStudent.value ? '/student' : '/parent'))
const PASSWORD_RE = /^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/

const nickname = ref('')
const profile = reactive({ realName: '', grade: '', school: '', studentNo: '' })
const pwd = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const phone = reactive({ newPhone: '', code: '', password: '' })
const del = reactive({ password: '' })
const countdown = ref(0)
let timer = null

async function load() {
  me.value = await http.get('/account')
  if (isStudent.value) Object.assign(profile, await http.get('/student/profile'))
}

function toggle(name) {
  open.value = open.value === name ? '' : name
  error.value = ''
  if (name === 'nickname') nickname.value = me.value.nickname || ''
}

async function run(fn) {
  error.value = ''
  busy.value = true
  try {
    await fn()
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

const saveNickname = () => run(async () => {
  if (!nickname.value.trim()) throw new Error('请填写昵称')
  me.value = await http.put('/account/nickname', { nickname: nickname.value })
  auth.patchUser({ nickname: me.value.nickname })
  open.value = ''
  showToast('已保存')
})

const saveProfile = () => run(async () => {
  if (!profile.grade.trim()) throw new Error('请填写年级')
  Object.assign(profile, await http.put('/student/profile', { realName: profile.realName, grade: profile.grade, school: profile.school }))
  open.value = ''
  showToast('已保存')
})

async function pickAvatar(e) {
  const file = e.target.files[0]
  e.target.value = ''
  if (!file) return
  if (file.size > 2 * 1024 * 1024) return showToast('头像图片不能超过 2MB')
  const fd = new FormData()
  fd.append('file', file)
  try {
    me.value = await http.upload('/account/avatar', fd)
    showToast('头像已更新')
  } catch (e2) {
    showToast(e2.message)
  }
}

const removeAvatar = () => run(async () => {
  me.value = await http.del('/account/avatar')
})

const savePassword = () => run(async () => {
  if (!PASSWORD_RE.test(pwd.newPassword)) throw new Error('新密码需 8~20 位且包含字母和数字')
  if (pwd.newPassword !== pwd.confirmPassword) throw new Error('两次输入的新密码不一致')
  auth.applyLogin(await http.post('/account/password', { ...pwd }))
  Object.assign(pwd, { oldPassword: '', newPassword: '', confirmPassword: '' })
  open.value = ''
  me.value = await http.get('/account')
  showToast('密码已修改，其他设备需要重新登录')
})

const sendCode = () => run(async () => {
  if (!/^1\d{10}$/.test(phone.newPhone)) throw new Error('请输入正确的手机号')
  const r = await http.post('/account/phone/code', { newPhone: phone.newPhone })
  if (r.devCode) phone.code = r.devCode
  countdown.value = r.resendSeconds || 60
  clearInterval(timer)
  timer = setInterval(() => {
    countdown.value -= 1
    if (countdown.value <= 0) clearInterval(timer)
  }, 1000)
  showToast(r.devCode ? '开发环境不发短信，验证码已自动填入' : '验证码已发送')
})

const savePhone = () => run(async () => {
  if (!/^\d{6}$/.test(phone.code)) throw new Error('验证码为 6 位数字')
  if (!phone.password) throw new Error('请输入登录密码')
  me.value = await http.put('/account/phone', { ...phone })
  Object.assign(phone, { newPhone: '', code: '', password: '' })
  open.value = ''
  showToast('手机号已更换，下次用新号码登录')
})

const deleteAccount = () => run(async () => {
  if (!del.password) throw new Error('请输入登录密码')
  try {
    await http.post('/account/delete', { password: del.password, confirm: false })
  } catch (e) {
    if (e.status !== 409 || e.code !== 'CONFIRM_REQUIRED') throw e
    try {
      await showConfirmDialog({ title: '注销账号', message: e.message, confirmButtonText: '注销' })
    } catch {
      return
    }
    await http.post('/account/delete', { password: del.password, confirm: true })
    auth.clear()
    showToast('账号已注销')
    router.replace('/login')
  }
})

function logout() {
  auth.clear()
  router.replace('/login')
}

onMounted(() => {
  load().catch((e) => (error.value = e.message))
  if (isStudent.value) notes.refreshMessages()
})
onBeforeUnmount(() => clearInterval(timer))
</script>

<template>
  <MobilePage title="我的" :back="home">
    <template v-if="me">
      <section class="card sheet">
        <div class="avatar">
          <AuthImage v-if="me.avatarUrl" :src="me.avatarUrl" alt="头像" class="avatar-img" />
          <span v-else class="avatar-letter serif">{{ (me.nickname || '我').slice(0, 1) }}</span>
        </div>
        <div class="stack who">
          <span class="serif name">{{ me.nickname || '未设置昵称' }}</span>
          <span class="muted small">{{ me.phone }} · {{ isStudent ? '学生' : '家长' }}</span>
          <span class="avatar-actions small">
            <label class="link-btn">更换头像<input type="file" accept="image/jpeg,image/png,image/webp" hidden @change="pickAvatar" /></label>
            <button v-if="me.avatarUrl" type="button" class="link-btn muted-link" @click="removeAvatar">移除</button>
          </span>
        </div>
      </section>

      <h2 class="section-title">资料</h2>
      <ul class="list-sheet">
        <li>
          <button type="button" class="row" @click="toggle('nickname')">
            <span>昵称</span><span class="muted small value">{{ me.nickname || '未设置' }}</span>
          </button>
          <form v-if="open === 'nickname'" class="panel" novalidate @submit.prevent="saveNickname">
            <input v-model="nickname" class="input" maxlength="32" placeholder="1~32 个字" />
            <button class="btn btn--sm" type="submit" :disabled="busy">保存</button>
          </form>
        </li>
        <li v-if="isStudent">
          <button type="button" class="row" @click="toggle('profile')">
            <span>学习档案</span>
            <span class="muted small value">{{ [profile.realName, profile.grade, profile.school].filter(Boolean).join(' · ') || '未填写' }}</span>
          </button>
          <form v-if="open === 'profile'" class="panel grid" novalidate @submit.prevent="saveProfile">
            <label class="form-row"><span class="label">姓名（老师和家长看到的名字）</span><input v-model="profile.realName" class="input" maxlength="32" /></label>
            <label class="form-row"><span class="label">年级（必填）</span><input v-model="profile.grade" class="input" maxlength="16" placeholder="如：八年级" /></label>
            <label class="form-row"><span class="label">学校</span><input v-model="profile.school" class="input" maxlength="64" /></label>
            <p v-if="profile.studentNo" class="muted small">学号 {{ profile.studentNo }}（家长可凭学号绑定你）</p>
            <button class="btn btn--sm" type="submit" :disabled="busy">保存</button>
          </form>
        </li>
      </ul>
      <p v-if="error && (open === 'nickname' || open === 'profile')" class="error small" role="alert">{{ error }}</p>

      <h2 class="section-title">{{ isStudent ? '家长与隐私' : '我的孩子' }}</h2>
      <ul class="list-sheet">
        <template v-if="isStudent">
          <li><router-link to="/student/privacy" class="row"><span>家长能看哪些学情</span><AppIcon name="chevron" :size="18" class="muted" /></router-link></li>
          <li><router-link to="/student/parents" class="row"><span>我的家长</span><AppIcon name="chevron" :size="18" class="muted" /></router-link></li>
          <li><router-link to="/student/classes" class="row"><span>我的班级</span><AppIcon name="chevron" :size="18" class="muted" /></router-link></li>
          <li><router-link to="/student/messages" class="row"><span>老师消息</span><span class="side-r"><span v-if="notes.messages" class="count num">{{ notes.messages }}</span><AppIcon name="chevron" :size="18" class="muted" /></span></router-link></li>
          <li><router-link to="/student/qa" class="row"><span>AI 答疑记录</span><AppIcon name="chevron" :size="18" class="muted" /></router-link></li>
          <li><router-link to="/student/scores" class="row"><span>我的成绩</span><AppIcon name="chevron" :size="18" class="muted" /></router-link></li>
          <li><router-link to="/student/growth" class="row"><span>成长档案</span><AppIcon name="chevron" :size="18" class="muted" /></router-link></li>
        </template>
        <li v-else><router-link to="/parent/bindings" class="row"><span>绑定、解绑与称呼</span><AppIcon name="chevron" :size="18" class="muted" /></router-link></li>
      </ul>

      <h2 class="section-title">安全</h2>
      <ul class="list-sheet">
        <li>
          <button type="button" class="row" @click="toggle('password')">
            <span>修改密码</span>
            <span class="muted small value">{{ me.pwdUpdateAt ? monthDay(me.pwdUpdateAt) + '改过' : '' }}</span>
          </button>
          <form v-if="open === 'password'" class="panel grid" novalidate @submit.prevent="savePassword">
            <input v-model="pwd.oldPassword" class="input" type="password" autocomplete="current-password" placeholder="原密码" />
            <input v-model="pwd.newPassword" class="input" type="password" autocomplete="new-password" placeholder="新密码：8~20 位，含字母和数字" />
            <input v-model="pwd.confirmPassword" class="input" type="password" autocomplete="new-password" placeholder="再输一次新密码" />
            <p class="muted small">改好后，其他手机和电脑上的登录会失效。</p>
            <button class="btn btn--sm" type="submit" :disabled="busy">修改</button>
          </form>
        </li>
        <li>
          <button type="button" class="row" @click="toggle('phone')">
            <span>更换手机号</span><span class="muted small value">{{ me.phone }}</span>
          </button>
          <form v-if="open === 'phone'" class="panel grid" novalidate @submit.prevent="savePhone">
            <span class="code-row">
              <input v-model.trim="phone.newPhone" class="input" type="tel" inputmode="numeric" maxlength="11" placeholder="新手机号" />
              <button type="button" class="btn btn--ghost btn--sm" :disabled="busy || countdown > 0" @click="sendCode">
                {{ countdown > 0 ? countdown + ' 秒' : '获取验证码' }}
              </button>
            </span>
            <input v-model.trim="phone.code" class="input" inputmode="numeric" maxlength="6" placeholder="新手机号收到的验证码" />
            <input v-model="phone.password" class="input" type="password" autocomplete="current-password" placeholder="登录密码" />
            <button class="btn btn--sm" type="submit" :disabled="busy">更换</button>
          </form>
        </li>
      </ul>
      <p v-if="error && (open === 'password' || open === 'phone')" class="error small" role="alert">{{ error }}</p>

      <div class="bottom">
        <button class="btn btn--ghost btn--block" type="button" @click="logout">退出登录</button>
        <button type="button" class="link-btn danger small" @click="toggle('delete')">注销账号</button>
        <form v-if="open === 'delete'" class="panel grid danger-panel" novalidate @submit.prevent="deleteAccount">
          <p class="small">
            注销后账号不能再登录，{{ isStudent ? '会退出所有班级、解除与家长的绑定' : '会解除与所有孩子的绑定' }}；原手机号可以重新注册。
          </p>
          <input v-model="del.password" class="input" type="password" autocomplete="current-password" placeholder="输入登录密码确认" />
          <button class="btn btn--danger btn--sm" type="submit" :disabled="busy">注销</button>
        </form>
        <p v-if="error && open === 'delete'" class="error small" role="alert">{{ error }}</p>
      </div>
    </template>
    <p v-else-if="error" class="empty-note">{{ error }}</p>
  </MobilePage>
</template>

<style scoped>
.card {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 22px;
}

.avatar {
  flex-shrink: 0;
  width: 56px;
  height: 56px;
  overflow: hidden;
  border: 1px solid var(--rule-strong);
  border-radius: var(--radius);
  background: var(--paper-sunk);
}

.avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.avatar-letter {
  display: grid;
  place-items: center;
  height: 100%;
  color: var(--accent);
  font-size: 24px;
}

.who {
  flex: 1;
}

.name {
  font-size: 18px;
}

.avatar-actions {
  display: flex;
  gap: 14px;
  margin-top: 2px;
}

.avatar-actions .link-btn {
  font-size: 13px;
}

.muted-link {
  color: var(--ink-3);
}

.section-title {
  margin-top: 4px;
}

.list-sheet {
  margin-bottom: 20px;
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  min-height: 48px;
  padding: 0;
  border: 0;
  background: none;
  color: var(--ink);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.row:hover {
  text-decoration: none;
}

.side-r {
  display: flex;
  align-items: center;
  gap: 6px;
}

.count {
  min-width: 18px;
  padding: 0 5px;
  border-radius: 2px;
  background: var(--accent);
  color: #fff;
  font-size: 12px;
  line-height: 18px;
  text-align: center;
}

.value {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.panel {
  display: flex;
  gap: 8px;
  padding: 0 0 14px;
}

.panel.grid {
  flex-direction: column;
}

.panel .form-row {
  margin: 0;
}

.panel p {
  margin: 0;
}

.panel .btn {
  align-self: flex-start;
}

.code-row {
  display: flex;
  gap: 8px;
}

.code-row .btn {
  flex-shrink: 0;
}

.error {
  margin: -12px 0 16px;
  color: var(--red);
}

.bottom {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 14px;
  margin-top: 8px;
}

.danger {
  color: var(--red);
}

.danger-panel {
  width: 100%;
  padding: 12px 14px;
  border: 1px dashed var(--red);
  border-radius: var(--radius);
}
</style>
