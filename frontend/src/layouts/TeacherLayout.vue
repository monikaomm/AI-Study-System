<script setup>
import { onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useNotificationStore } from '@/stores/notifications'
import { useAuthStore } from '@/stores/auth'
import AppIcon from '@/components/AppIcon.vue'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const nav = [
  { key: 'classes', to: '/teacher/classes', label: '班级', icon: 'users' },
  { key: 'analytics', to: '/teacher/analytics', label: '学情', icon: 'chart' },
  { key: 'papers', to: '/teacher/papers', label: '试卷与作业', icon: 'file' },
  { key: 'questions', to: '/teacher/questions', label: '题库', icon: 'books' },
  { key: 'messages', to: '/teacher/messages', label: '沟通', icon: 'chat' },
  { key: 'notifications', to: '/teacher/notifications', label: '消息', icon: 'bell' },
]

const notes = useNotificationStore()
onMounted(() => {
  notes.refresh()
  notes.refreshMessages()
})

function logout() {
  auth.clear()
  router.replace('/login')
}
</script>

<template>
  <div class="console">
    <aside class="side">
      <div class="brand serif">错题本<span class="muted">教师</span></div>
      <nav>
        <router-link v-for="n in nav" :key="n.key" :to="n.to" class="nav" :class="{ on: route.meta.nav === n.key }">
          <AppIcon :name="n.icon" :size="18" />
          {{ n.label }}
          <span v-if="n.key === 'notifications' && notes.unread" class="count num">{{ notes.unread > 99 ? '99+' : notes.unread }}</span>
          <span v-if="n.key === 'messages' && notes.messages" class="count num">{{ notes.messages > 99 ? '99+' : notes.messages }}</span>
        </router-link>
      </nav>
      <div class="me">
        <router-link to="/teacher/account" class="me-name" :class="{ on: route.meta.nav === 'account' }">{{ auth.user?.nickname || '账号' }}</router-link>
        <button class="link-btn small" type="button" @click="logout">退出</button>
      </div>
    </aside>
    <main class="main">
      <router-view />
    </main>
  </div>
</template>

<style scoped>
.console {
  display: grid;
  grid-template-columns: 200px 1fr;
  min-height: 100vh;
}

.side {
  position: sticky;
  top: 0;
  display: flex;
  flex-direction: column;
  height: 100vh;
  padding: 22px 14px;
  border-right: 1px solid var(--rule);
  background: var(--sheet);
}

.brand {
  display: flex;
  align-items: baseline;
  gap: 8px;
  padding: 0 8px 22px;
  font-size: 21px;
  font-weight: 600;
}

.brand .muted {
  font-family: var(--font-sans);
  font-size: 13px;
  font-weight: 400;
}

.nav {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 38px;
  padding: 0 10px;
  margin-bottom: 2px;
  border-radius: var(--radius);
  color: var(--ink-2);
}

.nav:hover {
  background: var(--paper);
  text-decoration: none;
}

.count {
  margin-left: auto;
  min-width: 18px;
  padding: 0 5px;
  border-radius: 2px;
  background: var(--accent);
  color: #fff;
  font-size: 12px;
  font-weight: 400;
  line-height: 18px;
  text-align: center;
}

.nav.on {
  background: var(--accent-wash);
  color: var(--accent);
  font-weight: 600;
}

.me-name {
  color: var(--ink);
}

.me-name.on {
  color: var(--accent);
  font-weight: 600;
}

.me {
  display: flex;
  justify-content: space-between;
  margin-top: auto;
  padding: 12px 8px 0;
  border-top: 1px solid var(--rule);
  font-size: 14px;
}

.main {
  min-width: 0;
  padding: 26px 36px 48px;
}

@media (max-width: 720px) {
  .console {
    grid-template-columns: minmax(0, 1fr);
  }

  .side {
    position: static;
    flex-direction: row;
    align-items: center;
    height: auto;
    padding: 10px 12px;
    border-right: 0;
    border-bottom: 1px solid var(--rule);
  }

  .brand {
    padding: 0 12px 0 0;
    font-size: 18px;
    white-space: nowrap;
  }

  .brand .muted,
  .me > .me-name {
    display: none;
  }

  /* 窄屏：导航在一行里横向滚动，不撑宽整页 */
  nav {
    display: flex;
    flex: 1;
    gap: 4px;
    min-width: 0;
    overflow-x: auto;
    scrollbar-width: none;
  }

  .nav {
    margin: 0;
    white-space: nowrap;
  }

  .me {
    margin: 0 0 0 auto;
    padding: 0;
    border: 0;
  }

  .main {
    padding: 18px 16px 40px;
  }
}

/* 宽屏：主区域留白略增，一次能看更多列 */
@media (min-width: 1100px) {
  .main {
    padding: 32px 44px 56px;
  }
}
</style>
