import { defineStore } from 'pinia'
import { http, setToken, getToken } from '@/api/http'

const USER_KEY = 'sp.user'

function loadUser() {
  try {
    return JSON.parse(localStorage.getItem(USER_KEY) || 'null')
  } catch {
    return null
  }
}

export const HOME_BY_ROLE = { STUDENT: '/student', TEACHER: '/teacher', PARENT: '/parent', ADMIN: '/admin' }

export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: getToken(),
    user: loadUser(), // {id, phone(脱敏), role, nickname}
  }),
  getters: {
    loggedIn: (s) => !!s.token && !!s.user,
    role: (s) => s.user?.role,
    homePath: (s) => HOME_BY_ROLE[s.user?.role] || '/login',
  },
  actions: {
    applyLogin(data) {
      this.token = data.token
      this.user = data.user
      setToken(data.token)
      try {
        localStorage.setItem(USER_KEY, JSON.stringify(data.user))
      } catch {
        // 忽略
      }
    },
    /** account 可填手机号或邮箱 */
    async login(account, password) {
      this.applyLogin(await http.post('/auth/login', { account, password }))
    },
    async loginBySms(phone, code) {
      this.applyLogin(await http.post('/auth/login-sms', { phone, code }))
    },
    /** scene：LOGIN 验证码登录 / REGISTER 注册 / RESET 忘记密码 */
    sendCode(phone, scene) {
      return http.post('/auth/sms-code', { phone, scene })
    },
    /** 邮箱验证码，scene 同上 */
    sendEmailCode(email, scene) {
      return http.post('/auth/email-code', { email, scene })
    },
    /** 注册成功直接返回登录态 */
    async register(form) {
      this.applyLogin(await http.post('/auth/register', form))
    },
    resetPassword(form) {
      return http.post('/auth/reset-password', form)
    },
    /** 改了昵称等资料后同步本地的登录用户信息 */
    patchUser(fields) {
      if (!this.user) return
      this.user = { ...this.user, ...fields }
      try {
        localStorage.setItem(USER_KEY, JSON.stringify(this.user))
      } catch {
        // 忽略
      }
    },
    clear() {
      this.token = null
      this.user = null
      setToken(null)
      try {
        localStorage.removeItem(USER_KEY)
      } catch {
        // 忽略
      }
    },
  },
})
