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
      <router-view v-slot="{ Component, route: r }">
        <Transition name="page" mode="out-in">
          <div :key="r.path" class="route-page"><component :is="Component" /></div>
        </Transition>
      </router-view>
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

.nav,
.me-name {
  transition: color var(--dur) var(--ease), background-color var(--dur) var(--ease);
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
  /*
   * 窄屏：侧栏变成两行顶部栏（品牌 + 退出 / 可横滑的导航）。
   * align-content: start 必须有，否则 grid 两行会把 100vh 平分，头部下方空一大块。
   */
  .console {
    grid-template-columns: minmax(0, 1fr);
    align-content: start;
  }

  .side {
    position: sticky;
    top: 0;
    z-index: 5;
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto;
    align-items: center;
    gap: 6px 10px;
    height: auto;
    padding: 10px 12px 0;
    border-right: 0;
    border-bottom: 1px solid var(--rule);
    background: var(--sheet);
  }

  .brand {
    grid-column: 1;
    grid-row: 1;
    padding: 0;
    font-size: 17px;
    white-space: nowrap;
  }

  .brand .muted,
  .me > .me-name {
    display: none;
  }

  /* 导航单独占一行，横向滚动，不撑宽整页 */
  nav {
    grid-column: 1 / -1;
    grid-row: 2;
    display: flex;
    gap: 4px;
    min-width: 0;
    padding-bottom: 8px;
    overflow-x: auto;
    scrollbar-width: none;
  }

  .nav {
    flex: none;
    margin: 0;
    white-space: nowrap;
  }

  .me {
    grid-column: 2;
    grid-row: 1;
    justify-content: flex-end;
    gap: 8px;
    margin: 0;
    padding: 0;
    border: 0;
    font-size: 13px;
  }

  .main {
    padding: 16px 14px 40px;
  }
}

/* 宽屏：主区域留白略增，一次能看更多列 */
@media (min-width: 1100px) {
  .main {
    padding: 32px 44px 56px;
  }
}
</style>
