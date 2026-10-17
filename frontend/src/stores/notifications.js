import { defineStore } from 'pinia'
import { http } from '@/api/http'

/** 消息未读数：首页铃铛、教师侧栏共用；读过消息后调 refresh() 让角标跟着变 */
export const useNotificationStore = defineStore('notifications', {
  state: () => ({ unread: 0 }),
  actions: {
    async refresh() {
      try {
        this.unread = (await http.get('/notifications/unread-count')).count
      } catch {
        // 角标取不到不影响页面
      }
    },
  },
})
