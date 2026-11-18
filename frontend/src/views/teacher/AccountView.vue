<script setup>
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import AuthImage from '@/components/AuthImage.vue'
import { monthDay, monthDayTime } from '@/utils/format'

// 教师端账号管理（UC-C-04）：与学生 / 家长同一套接口，桌面表单
const auth = useAuthStore()
const router = useRouter()
const me = ref(null)
const nickname = ref('')
const pwd = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const phone = reactive({ newPhone: '', code: '', password: '' })
const delPassword = ref('')
const errors = reactive({ nickname: '', pwd: '', phone: '', del: '' })
const countdown = ref(0)
let timer = null
const PASSWORD_RE = /^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/

async function load() {
  me.value = await http.get('/account')
  nickname.value = me.value.nickname || ''
}

async function saveNickname() {
  errors.nickname = ''
  if (!nickname.value.trim()) return (errors.nickname = '请填写昵称')
  try {
    me.value = await http.put('/account/nickname', { nickname: nickname.value })
    auth.patchUser({ nickname: me.value.nickname })
    ElMessage.success('已保存')
  } catch (e) {
    errors.nickname = e.message
  }
}

async function pickAvatar(e) {
  const file = e.target.files[0]
  e.target.value = ''
  if (!file) return
  const fd = new FormData()
  fd.append('file', file)
  try {
    me.value = await http.upload('/account/avatar', fd)
  } catch (e2) {
    ElMessage.error(e2.message)
  }
}

async function removeAvatar() {
  try {
    me.value = await http.del('/account/avatar')
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function savePassword() {
  errors.pwd = ''
  if (!PASSWORD_RE.test(pwd.newPassword)) return (errors.pwd = '新密码需 8~20 位且包含字母和数字')
  if (pwd.newPassword !== pwd.confirmPassword) return (errors.pwd = '两次输入的新密码不一致')
  try {
    auth.applyLogin(await http.post('/account/password', { ...pwd }))
    Object.assign(pwd, { oldPassword: '', newPassword: '', confirmPassword: '' })
    me.value = await http.get('/account')
    ElMessage.success('密码已修改，其他设备需要重新登录')
  } catch (e) {
    errors.pwd = e.message
  }
}

async function sendCode() {
  errors.phone = ''
  if (!/^1\d{10}$/.test(phone.newPhone)) return (errors.phone = '请输入正确的手机号')
  try {
    const r = await http.post('/account/phone/code', { newPhone: phone.newPhone })
    if (r.devCode) phone.code = r.devCode
    countdown.value = r.resendSeconds || 60
    clearInterval(timer)
    timer = setInterval(() => {
      countdown.value -= 1
      if (countdown.value <= 0) clearInterval(timer)
    }, 1000)
  } catch (e) {
    errors.phone = e.message
  }
}

async function savePhone() {
  errors.phone = ''
  try {
    me.value = await http.put('/account/phone', { ...phone })
    Object.assign(phone, { newPhone: '', code: '', password: '' })
    ElMessage.success('手机号已更换，下次用新号码登录')
  } catch (e) {
    errors.phone = e.message
  }
}

async function deleteAccount() {
  errors.del = ''
  if (!delPassword.value) return (errors.del = '请输入登录密码')
  try {
    await http.post('/account/delete', { password: delPassword.value, confirm: false })
  } catch (e) {
    if (e.status !== 409 || e.code !== 'CONFIRM_REQUIRED') return (errors.del = e.message)
    try {
      await ElMessageBox.confirm(e.message, '注销账号', { confirmButtonText: '注销', cancelButtonText: '取消', type: 'warning' })
    } catch {
      return
    }
    try {
      await http.post('/account/delete', { password: delPassword.value, confirm: true })
      auth.clear()
      router.replace('/login')
    } catch (e2) {
      errors.del = e2.message
    }
  }
}

onMounted(() => load().catch((e) => ElMessage.error(e.message)))
onBeforeUnmount(() => clearInterval(timer))
</script>

<template>
  <div v-if="me" class="account">
    <header class="page-head">
      <h1 class="serif">账号</h1>
    </header>

    <section class="panel who">
      <div class="avatar">
        <AuthImage v-if="me.avatarUrl" :src="me.avatarUrl" alt="头像" class="avatar-img" />
        <span v-else class="avatar-letter serif">{{ (me.nickname || '师').slice(0, 1) }}</span>
      </div>
      <div>
        <p class="serif name">{{ me.nickname || '未设置昵称' }}</p>
        <p class="muted small">{{ me.phone }} · 教师 · {{ monthDay(me.createTime) }}注册<template v-if="me.lastLoginAt"> · 最近登录 {{ monthDayTime(me.lastLoginAt) }}</template></p>
        <p class="small">
          <label class="link-btn">更换头像<input type="file" accept="image/jpeg,image/png,image/webp" hidden @change="pickAvatar" /></label>
          <button v-if="me.avatarUrl" type="button" class="link-btn rm" @click="removeAvatar">移除</button>
          <span class="muted">　JPG / PNG / WEBP，不超过 2MB</span>
        </p>
      </div>
    </section>

    <div class="cols">
      <section class="panel">
        <h2 class="section-title">昵称</h2>
        <el-form label-position="top" @submit.prevent="saveNickname">
          <el-form-item label="学生和家长看到的称呼"><el-input v-model="nickname" maxlength="32" show-word-limit /></el-form-item>
          <p v-if="errors.nickname" class="err small">{{ errors.nickname }}</p>
          <el-button type="primary" @click="saveNickname">保存</el-button>
        </el-form>
      </section>

      <section class="panel">
        <h2 class="section-title">修改密码</h2>
        <el-form label-position="top" @submit.prevent="savePassword">
          <el-form-item label="原密码"><el-input v-model="pwd.oldPassword" type="password" show-password autocomplete="current-password" /></el-form-item>
          <el-form-item label="新密码（8~20 位，含字母和数字）"><el-input v-model="pwd.newPassword" type="password" show-password autocomplete="new-password" /></el-form-item>
          <el-form-item label="再输一次"><el-input v-model="pwd.confirmPassword" type="password" show-password autocomplete="new-password" /></el-form-item>
          <p v-if="errors.pwd" class="err small">{{ errors.pwd }}</p>
          <el-button type="primary" @click="savePassword">修改</el-button>
          <span class="muted small note">其他设备上的登录会失效</span>
        </el-form>
      </section>

      <section class="panel">
        <h2 class="section-title">更换手机号</h2>
        <el-form label-position="top" @submit.prevent="savePhone">
          <el-form-item label="新手机号">
            <div class="code-row">
              <el-input v-model.trim="phone.newPhone" maxlength="11" />
              <el-button :disabled="countdown > 0" @click="sendCode">{{ countdown > 0 ? countdown + ' 秒' : '获取验证码' }}</el-button>
            </div>
          </el-form-item>
          <el-form-item label="验证码"><el-input v-model.trim="phone.code" maxlength="6" /></el-form-item>
          <el-form-item label="登录密码"><el-input v-model="phone.password" type="password" show-password autocomplete="current-password" /></el-form-item>
          <p v-if="errors.phone" class="err small">{{ errors.phone }}</p>
          <el-button type="primary" @click="savePhone">更换</el-button>
        </el-form>
      </section>

      <section class="panel danger">
        <h2 class="section-title">注销账号</h2>
        <p class="small">注销后账号不能再登录，原手机号可以重新注册。名下还有班级时，需要先解散班级。</p>
        <el-form label-position="top" @submit.prevent="deleteAccount">
          <el-form-item label="登录密码"><el-input v-model="delPassword" type="password" show-password autocomplete="current-password" /></el-form-item>
          <p v-if="errors.del" class="err small">{{ errors.del }}</p>
          <el-button type="danger" plain @click="deleteAccount">注销</el-button>
        </el-form>
      </section>
    </div>
  </div>
</template>

<style scoped>
.page-head {
  margin-bottom: 18px;
}

.page-head h1 {
  font-size: 24px;
}

.panel {
  padding: 16px 20px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.who {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-bottom: 18px;
}

.who p {
  margin: 0 0 4px;
}

.name {
  font-size: 19px;
}

.rm {
  margin-left: 12px;
  color: var(--ink-3);
}

.avatar {
  flex-shrink: 0;
  width: 64px;
  height: 64px;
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
  font-size: 28px;
}

.cols {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 16px;
}

.code-row {
  display: flex;
  gap: 8px;
  width: 100%;
}

.note {
  margin-left: 12px;
}

.err {
  margin: -6px 0 10px;
  color: var(--red);
}

.danger {
  border-style: dashed;
  border-color: var(--red);
}
</style>
