<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { http } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import AppIcon from '@/components/AppIcon.vue'
import BellButton from '@/components/BellButton.vue'
import { useNotificationStore } from '@/stores/notifications'
import { monthDay, pct, today } from '@/utils/format'

const auth = useAuthStore()
const router = useRouter()
// 孩子的概况（方案完成度 / 薄弱点 / 最近周报）由 /parent/overview 一次取回，避免首页只有两个卡片
const overview = ref(null)
const error = ref('')
const day = today()

const notes = useNotificationStore()

async function loadOverview() {
  error.value = ''
  try {
    overview.value = await http.get('/parent/overview')
  } catch (e) {
    // 失败时清掉旧数据，页面回到「加载中 / 可重试」状态，而不是停在空白
    overview.value = null
    error.value = e.message
  }
}

onMounted(() => {
  notes.refreshMessages()
  loadOverview()
})

function logout() {
  auth.clear()
  router.replace('/login')
}

/** 周报入口：直接落在孩子的"周报"标签上 */
function reportLink(c) {
  return `/parent/children/${c.studentId}?tab=reports`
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
    <p v-if="!overview && !error" class="muted">加载中…</p>
    <p v-else-if="error" class="empty-note">
      {{ error }}
      <button class="btn btn--ghost btn--sm" type="button" @click="loadOverview">重试</button>
    </p>
    <div v-else-if="overview && !overview.length" class="empty-note">
      <p>还没有绑定孩子。绑定后可以看孩子的学习方案、弱项和周报。</p>
      <router-link class="btn btn--sm bind-btn" to="/parent/bindings">绑定孩子</router-link>
    </div>
    <ul v-else-if="overview" class="list-sheet children">
      <li v-for="c in overview" :key="c.studentId" class="child">
        <router-link :to="`/parent/children/${c.studentId}`" class="row">
          <span class="stack">
            <span class="name">{{ c.realName || c.nickname }}</span>
            <span class="muted small">{{ c.grade || '未填年级' }}<template v-if="c.relation"> · 我是{{ c.relation }}</template></span>
          </span>
          <AppIcon name="chevron" :size="18" class="muted" />
        </router-link>

        <div class="brief">
          <template v-if="c.plan">
            <div class="spread small">
              <span class="muted">{{ c.plan.statusText }} · 本周方案完成 {{ c.plan.completedTasks }}/{{ c.plan.totalTasks }}</span>
              <span class="num">{{ Math.round(c.plan.completionRate) }}%</span>
            </div>
            <div class="bar"><i :style="{ width: c.plan.completionRate + '%' }" /></div>
          </template>
          <p v-else class="muted small brief-line">还没有进行中的学习方案</p>

          <p v-if="c.weak" class="muted small brief-line">
            薄弱点 {{ c.weak.count }} 个<template v-if="c.weak.topKpName"> · 最弱「{{ c.weak.topKpName }}」掌握度 {{ pct(c.weak.topMastery) }}</template>
          </p>

          <div v-if="c.latestReport" class="spread small brief-line">
            <span class="muted">最近周报 {{ monthDay(c.latestReport.generatedAt) }} · 新增错题 {{ c.latestReport.wrongTotal }}</span>
            <router-link :to="reportLink(c)" class="more small">查看周报</router-link>
          </div>
          <p v-else class="muted small brief-line">还没有学情周报</p>
        </div>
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

.children .child {
  display: block;
  padding: 0;
}

.row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 0 8px;
  color: var(--ink);
}

.row:hover {
  text-decoration: none;
}

.name {
  font-size: 16px;
}

.brief {
  padding: 0 0 12px;
}

.brief .bar {
  height: 4px;
  margin: 6px 0 8px;
  border-radius: 2px;
  background: var(--sunk);
  overflow: hidden;
}

.brief .bar i {
  display: block;
  height: 100%;
  background: var(--accent);
}

.brief-line {
  margin: 4px 0 0;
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
