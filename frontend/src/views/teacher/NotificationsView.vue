<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { http } from '@/api/http'
import { useNotificationStore } from '@/stores/notifications'
import { monthDayTime } from '@/utils/format'

const router = useRouter()
const notes = useNotificationStore()
const items = ref([])
const total = ref(0)
const page = ref(1)
const unreadOnly = ref(false)
const loading = ref(false)
const SIZE = 20
const TYPE_LABEL = { SYSTEM: '班级', HOMEWORK: '作业', WEEKLY: '周报', BIND: '绑定', FEEDBACK: '反馈', REMIND: '提醒' }

const hasUnread = computed(() => items.value.some((n) => !n.read))

async function load() {
  loading.value = true
  try {
    const r = await http.get('/notifications', { page: page.value, size: SIZE, unreadOnly: unreadOnly.value || undefined })
    items.value = r.records
    total.value = r.total
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

async function linkFor(n) {
  if (n.type === 'SYSTEM' && n.subType === 'PLAN_ADJUST' && n.bizId) {
    const t = await http.get(`/teacher/plan-adjustments/${n.bizId}/target`)
    return { path: `/teacher/classes/${t.clazzId}/students/${t.studentId}`, query: { planId: t.planId }, hash: '#plan-adjustment' }
  }
  if (n.type === 'SYSTEM' && n.subType === 'JOIN_REQUEST' && n.bizId) return { path: '/teacher/classes', query: { clazzId: n.bizId, tab: 'requests' } }
  if (n.type === 'HOMEWORK' && n.bizId) return `/teacher/papers/${n.bizId}`
  if (n.type === 'FEEDBACK' && n.bizId) return { path: '/teacher/messages', query: { c: n.bizId } }
  return null
}

async function open(n) {
  if (!n.read) {
    try {
      Object.assign(n, await http.post(`/notifications/${n.id}/read`))
      notes.refresh()
    } catch (e) {
      ElMessage.error(e.message)
    }
  }
  try {
    const to = await linkFor(n)
    if (to) router.push(to)
  } catch (e) { ElMessage.error(e.message) }
}

async function readAll() {
  try {
    const r = await http.post('/notifications/read-all')
    notes.refresh()
    ElMessage.success(r.updated ? `已将 ${r.updated} 条标为已读` : '没有未读消息')
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function toggleUnread() {
  unreadOnly.value = !unreadOnly.value
  page.value = 1
  load()
}

onMounted(load)
</script>

<template>
  <div>
    <header class="page-head">
      <h1 class="serif">消息</h1>
      <div class="tools">
        <el-button link :type="unreadOnly ? 'primary' : undefined" @click="toggleUnread">{{ unreadOnly ? '看全部' : '只看未读' }}</el-button>
        <el-button :disabled="!hasUnread" @click="readAll">全部标为已读</el-button>
      </div>
    </header>

    <div v-if="!loading && !items.length" class="empty-note">
      {{ unreadOnly ? '没有未读消息。' : '还没有消息。学生申请加入班级等事情会在这里通知你。' }}
    </div>
    <ul v-else class="list" v-loading="loading">
      <li v-for="n in items" :key="n.id">
        <button type="button" class="row" :class="{ unread: !n.read }" @click="open(n)">
          <span class="mark" />
          <span class="tag">{{ TYPE_LABEL[n.type] || '通知' }}</span>
          <span class="main">
            <span class="title">{{ n.title }}</span>
            <span v-if="n.content" class="muted small">{{ n.content }}</span>
          </span>
          <span class="muted small time">{{ monthDayTime(n.at) }}</span>
        </button>
      </li>
    </ul>
    <el-pagination v-if="total > SIZE" v-model:current-page="page" class="pager" layout="prev, pager, next" :page-size="SIZE"
      :total="total" @current-change="load" />
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
}

.page-head h1 {
  font-size: 24px;
}

.tools {
  display: flex;
  align-items: center;
  gap: 12px;
}

.list {
  margin: 0;
  padding: 0 18px;
  list-style: none;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.list li + li {
  border-top: 1px solid var(--rule);
}

.row {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  width: 100%;
  padding: 14px 0;
  border: 0;
  background: none;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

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

.main {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.title {
  color: var(--ink-2);
}

.unread .title {
  color: var(--ink);
  font-weight: 600;
}

.row:hover .title {
  color: var(--accent);
}

.time {
  flex-shrink: 0;
}

.pager {
  margin-top: 16px;
}
</style>
