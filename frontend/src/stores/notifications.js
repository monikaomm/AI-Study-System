import { defineStore } from 'pinia'
import { http } from '@/api/http'

/** 未读数：消息中心（首页铃铛、教师侧栏"消息"）与家校消息（教师侧栏"家校"、家长首页）；读过后调 refresh 让角标跟着变 */
export const useNotificationStore = defineStore('notifications', {
  state: () => ({ unread: 0, messages: 0 }),
  actions: {
    async refresh() {
      try {
        this.unread = (await http.get('/notifications/unread-count')).count
      } catch {
        // 角标取不到不影响页面
      }
    },
    /** 私聊消息未读数（教师 / 家长 / 学生） */
    async refreshMessages() {
      try {
        this.messages = (await http.get('/conversations/unread-count')).count
      } catch {
        this.messages = 0
      }
    },
  },
})
