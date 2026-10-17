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

export const HOME_BY_ROLE = { STUDENT: '/student', TEACHER: '/teacher', PARENT: '/parent' }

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
    async login(phone, password) {
      this.applyLogin(await http.post('/auth/login', { phone, password }))
    },
    async loginBySms(phone, code) {
      this.applyLogin(await http.post('/auth/login-sms', { phone, code }))
    },
    sendLoginCode(phone) {
      return http.post('/auth/sms-code', { phone, scene: 'LOGIN' })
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
