<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { http } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import AppIcon from '@/components/AppIcon.vue'
import BellButton from '@/components/BellButton.vue'
import { useNotificationStore } from '@/stores/notifications'
import { today } from '@/utils/format'

const auth = useAuthStore()
const router = useRouter()
const children = ref(null)
const error = ref('')
const day = today()

const notes = useNotificationStore()

onMounted(async () => {
  notes.refreshMessages()
  try {
    children.value = await http.get('/parent/children')
  } catch (e) {
    error.value = e.message
  }
})

function logout() {
  auth.clear()
  router.replace('/login')
}
</script>

<template>
  <div class="page">
    <header class="head spread">
      <div>
        <p class="muted small date">{{ day.label }}</p>
        <h1 class="serif">{{ auth.user?.nickname || '家长' }}</h1>
      </div>
      <span class="head-actions">
        <BellButton to="/parent/notifications" />
        <router-link to="/parent/account" class="icon-btn" aria-label="我的"><AppIcon name="user" :size="20" /></router-link>
        <button class="icon-btn" type="button" aria-label="退出登录" @click="logout"><AppIcon name="logout" :size="20" /></button>
      </span>
    </header>

    <router-link to="/parent/messages" class="msg-row">
      <AppIcon name="chat" :size="20" />
      <span class="stack grow">
        <span>老师消息</span>
        <span class="muted small">学习反馈、联系孩子的老师</span>
      </span>
      <span v-if="notes.messages" class="count num">{{ notes.messages }}</span>
      <AppIcon name="chevron" :size="18" class="muted" />
    </router-link>

    <h2 class="section-title">
      我的孩子
      <router-link class="more" to="/parent/bindings">绑定孩子</router-link>
    </h2>
    <p v-if="error" class="empty-note">{{ error }}</p>
    <div v-else-if="children && !children.length" class="empty-note">
      <p>还没有绑定孩子。绑定后可以看孩子的学习方案、弱项和周报。</p>
      <router-link class="btn btn--sm bind-btn" to="/parent/bindings">绑定孩子</router-link>
    </div>
    <ul v-else-if="children" class="list-sheet">
      <li v-for="c in children" :key="c.studentId">
        <router-link :to="`/parent/children/${c.studentId}`" class="row">
          <span class="stack">
            <span class="name">{{ c.realName || c.nickname }}</span>
            <span class="muted small">{{ c.grade || '未填年级' }}<template v-if="c.relation"> · 我是{{ c.relation }}</template></span>
          </span>
          <AppIcon name="chevron" :size="18" class="muted" />
        </router-link>
      </li>
    </ul>
    <p class="muted small note">家长端只能查看，不能修改孩子的学习方案和错题；孩子可以在设置里决定哪些内容对家长开放。</p>
  </div>
</template>

<style scoped>
.msg-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 24px;
  padding: 12px 16px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink);
}

.msg-row:hover {
  text-decoration: none;
}

.msg-row > svg:first-child {
  color: var(--accent);
}

.grow {
  flex: 1;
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

.head {
  padding: 20px 0 22px;
}

.date {
  margin: 0 0 2px;
}

.head h1 {
  font-size: 24px;
}

.head-actions {
  display: flex;
  gap: 2px;
}

.icon-btn {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border: 0;
  border-radius: var(--radius);
  background: none;
  color: var(--ink-3);
  cursor: pointer;
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 0;
  color: var(--ink);
}

.row:hover {
  text-decoration: none;
}

.name {
  font-size: 16px;
}

.bind-btn {
  margin-top: 8px;
}

.bind-btn:hover {
  text-decoration: none;
}

.note {
  margin-top: 16px;
}
</style>
