<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from 'vant'
import { http } from '@/api/http'
import { useNotificationStore } from '@/stores/notifications'
import { useAuthStore } from '@/stores/auth'
import MobilePage from '@/components/MobilePage.vue'
import { monthDayTime } from '@/utils/format'

// 学生 / 家长共用的消息页（UC-C-05）；教师端在 views/teacher/NotificationsView.vue
const auth = useAuthStore()
const router = useRouter()
const notes = useNotificationStore()
const items = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const loaded = ref(false)
const error = ref('')
const SIZE = 20

const TYPE_LABEL = { SYSTEM: '系统', HOMEWORK: '作业', WEEKLY: '周报', BIND: '绑定', FEEDBACK: '老师反馈', REMIND: '提醒' }
const home = computed(() => (auth.role === 'PARENT' ? '/parent' : '/student'))
const unread = computed(() => items.value.some((n) => !n.read))

/** 点开后去哪：没有对应页面的只标已读（家长端的周报通知要先反查是哪个孩子） */
async function linkFor(n) {
  if (auth.role === 'STUDENT') {
    if (n.type === 'SYSTEM' && n.subType === 'PLAN_ADJUST' && n.bizId) return `/student/plan/${n.bizId}`
    if (n.type === 'REMIND' && n.subType === 'PLAN' && n.bizId) return `/student/plan/${n.bizId}`
    if (n.type === 'HOMEWORK' && n.bizId) return `/student/assignments/${n.bizId}`
    if (n.type === 'REMIND' && n.subType === 'WRONG') return '/student/wrong-book'
    if (n.type === 'REMIND') return '/student/plan'
    if (n.type === 'SYSTEM' && n.subType?.startsWith('JOIN_')) return '/student/classes'
    if (n.type === 'WEEKLY') return '/student/analysis'
    if (n.type === 'BIND') return '/student/parents'
    if (n.type === 'FEEDBACK' && n.bizId) return `/student/messages/${n.bizId}`
  }
  if (auth.role === 'PARENT' && n.type === 'BIND') return '/parent/bindings'
  if (auth.role === 'PARENT' && n.type === 'FEEDBACK' && n.bizId) return `/parent/messages/${n.bizId}`
  // 家长给自己设的提醒（UC-P-06）：bizId 是孩子
  if (auth.role === 'PARENT' && n.type === 'REMIND' && n.subType === 'PARENT' && n.bizId) return `/parent/children/${n.bizId}`
  // 周报通知只带 reportId，先反查报告属于哪个孩子，再落在该孩子的"周报"标签上
  if (auth.role === 'PARENT' && n.type === 'WEEKLY' && n.bizId) {
    try {
      const owner = await http.get(`/parent/reports/${n.bizId}/owner`)
      return `/parent/children/${owner.studentId}?tab=reports`
    } catch {
      return '/parent'
    }
  }
  if (auth.role === 'PARENT' && ['HOMEWORK', 'REMIND'].includes(n.type)) return '/parent'
  return null
}

async function load(reset = true) {
  if (reset) page.value = 1
  loading.value = true
  try {
    const r = await http.get('/notifications', { page: page.value, size: SIZE })
    items.value = reset ? r.records : [...items.value, ...r.records]
    total.value = r.total
  } catch (e) {
    if (!reset) page.value-- // 加载更多失败时回退页码，下次点击还是这一页
    error.value = e.message
  } finally {
    loading.value = false
    loaded.value = true
  }
}

async function open(n) {
  if (!n.read) {
    try {
      Object.assign(n, await http.post(`/notifications/${n.id}/read`))
      notes.refresh()
    } catch (e) {
      showToast(e.message)
    }
  }
  const to = await linkFor(n)
  if (to) router.push(to)
}

async function readAll() {
  try {
    const r = await http.post('/notifications/read-all')
    notes.refresh()
    items.value.forEach((n) => (n.read = true))
    showToast(r.updated ? `已将 ${r.updated} 条标为已读` : '没有未读消息')
  } catch (e) {
    showToast(e.message)
  }
}

onMounted(load)
</script>

<template>
  <MobilePage title="消息" :back="home">
    <template #right>
      <button v-if="unread" type="button" class="link-btn" @click="readAll">全部已读</button>
    </template>
    <p v-if="error" class="empty-note">{{ error }}</p>
    <p v-else-if="loaded && !items.length" class="empty-note">还没有消息。作业、学习提醒、周报、班级和家长绑定的通知会出现在这里。</p>
    <ul v-else class="list-sheet">
      <li v-for="n in items" :key="n.id">
        <button type="button" class="row" :class="{ unread: !n.read }" @click="open(n)">
          <span class="mark" :aria-label="n.read ? '已读' : '未读'" />
          <span class="stack">
            <span class="title">{{ n.title }}</span>
            <span v-if="n.content" class="content small">{{ n.content }}</span>
            <span class="muted small">{{ TYPE_LABEL[n.type] || '通知' }} · {{ monthDayTime(n.at) }}</span>
          </span>
        </button>
      </li>
    </ul>
    <button v-if="items.length < total" class="btn btn--ghost btn--block more" type="button" :disabled="loading"
      @click="page++; load(false)">
      {{ loading ? '加载中…' : '更早的消息' }}
    </button>
  </MobilePage>
</template>

<style scoped>
.row {
  display: flex;
  gap: 10px;
  width: 100%;
  padding: 12px 0;
  border: 0;
  background: none;
  color: var(--ink);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

/* 未读：标题左侧一个墨绿小方块，读过后只留空位，保持对齐 */
.mark {
  flex-shrink: 0;
  width: 6px;
  height: 6px;
  margin-top: 9px;
  border-radius: 1px;
}

.unread .mark {
  background: var(--accent);
}

.title {
  color: var(--ink-2);
}

.unread .title {
  color: var(--ink);
  font-weight: 600;
}

.content {
  color: var(--ink-2);
}

.row:hover .title {
  color: var(--accent);
}

.more {
  margin-top: 12px;
}
</style>
