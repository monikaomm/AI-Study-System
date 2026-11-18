<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from 'vant'
import { http } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import AppIcon from '@/components/AppIcon.vue'
import BellButton from '@/components/BellButton.vue'
import { TYPE_LABEL, MASTERY_LABEL, monthDay, monthDayTime, dueSoon, mastery, today } from '@/utils/format'

const auth = useAuthStore()
const router = useRouter()
const day = today()

const loading = ref(true)
const plan = ref(null)
const growth = ref(null)
const stats = ref(null)
const weak = ref(null)
const assignments = ref([])
const recent = ref([])
const classes = ref(null)
const bindings = ref(null)

const todayTasks = computed(() => (plan.value?.tasks || []).filter((t) => t.planDate === (plan.value?.today || day.iso)))
const pendingHomework = computed(() => assignments.value.filter((a) => a.status === 'TODO'))
const inClass = computed(() => (classes.value || []).some((c) => c.status === 'MEMBER'))
const pendingJoin = computed(() => (classes.value || []).some((c) => c.status === 'PENDING'))
const pendingBind = computed(() => (bindings.value || []).filter((b) => b.status === 'PENDING'))
const boundParents = computed(() => (bindings.value || []).filter((b) => b.status === 'BOUND').length)
const progress = computed(() => (plan.value ? Math.round(Number(plan.value.completionRate)) : 0))

const actions = [
  { label: '拍照录题', icon: 'camera', to: '/student/photo' },
  { label: '错题本', icon: 'notebook', to: '/student/wrong-book' },
  { label: '弱项分析', icon: 'chart', to: '/student/analysis' },
  { label: '我的作业', icon: 'clipboard', to: '/student/assignments' },
]

onMounted(async () => {
  http.get('/student/growth').then((g) => (growth.value = g)).catch(() => {})
  // 几个接口并行取；某一块失败不影响其他块
  const [p, s, w, a, r, c, b] = await Promise.allSettled([
    http.get('/student/plans/current'),
    http.get('/student/wrong-questions/stats'),
    http.get('/student/analysis/weakness', { period: 'ALL', top: 3 }),
    http.get('/student/assignments'),
    http.get('/student/wrong-questions', { size: 3 }),
    http.get('/student/classes'),
    http.get('/student/bindings'),
  ])
  plan.value = p.status === 'fulfilled' ? p.value : null
  stats.value = s.status === 'fulfilled' ? s.value : null
  weak.value = w.status === 'fulfilled' ? w.value : null
  assignments.value = a.status === 'fulfilled' ? a.value : []
  recent.value = r.status === 'fulfilled' ? r.value.records : []
  classes.value = c.status === 'fulfilled' ? c.value : null
  bindings.value = b.status === 'fulfilled' ? b.value : null
  const failed = [p, s, w, a, r].find((x) => x.status === 'rejected' && x.reason?.status !== 401)
  if (failed) showToast(failed.reason.message)
  loading.value = false
})

/** 练习任务直接按任务的知识点与题量出题；复习任务去方案页打卡 */
async function startTask(t) {
  if (t.taskType === 'REVIEW') return router.push('/student/plan')
  try {
    const paper = await http.post(`/student/plan-tasks/${t.id}/practice`)
    router.push(`/student/practice/${paper.paperId}`)
  } catch (e) {
    showToast(e.message)
  }
}

function logout() {
  auth.clear()
  router.replace('/login')
}
</script>

<template>
  <div class="home">
    <header class="head">
      <div>
        <p class="date muted">{{ day.label }}<router-link v-if="growth" to="/student/growth" class="streak">
          {{ growth.currentStreak ? `已连续学习 ${growth.currentStreak} 天` : '今天开始连续学习' }}</router-link></p>
        <h1 class="serif">{{ auth.user?.nickname || '同学' }}</h1>
      </div>
      <span class="head-actions">
        <BellButton to="/student/notifications" />
        <router-link to="/student/account" class="icon-btn" aria-label="我的"><AppIcon name="user" :size="20" /></router-link>
        <button class="icon-btn" type="button" aria-label="退出登录" @click="logout">
          <AppIcon name="logout" :size="20" />
        </button>
      </span>
    </header>
    <div class="cols">

    <!-- 今天的任务（学习方案） -->
    <section class="block">
      <h2 class="section-title">
        今天的任务
        <router-link v-if="plan" class="more" to="/student/plan">本周方案</router-link>
      </h2>
      <div v-if="loading" class="sheet placeholder muted">加载中…</div>
      <div v-else-if="!plan" class="sheet empty">
        <p>还没有本周的学习方案。</p>
        <p class="muted">方案按你的薄弱知识点生成，每天几道题。</p>
        <router-link to="/student/analysis">看看弱项，生成方案</router-link>
      </div>
      <div v-else class="sheet">
        <div class="progress-line">
          <span class="muted">本周已完成 <b class="num">{{ plan.completedTasks }}</b> / <span class="num">{{ plan.totalTasks }}</span> 个任务</span>
          <span class="num muted">{{ progress }}%</span>
        </div>
        <div class="bar"><i :style="{ width: progress + '%' }" /></div>
        <ul v-if="todayTasks.length" class="tasks">
          <li v-for="t in todayTasks" :key="t.id" :class="{ done: t.status === 2 }">
            <span class="box" :aria-label="t.status === 2 ? '已完成' : '未完成'">
              <AppIcon v-if="t.status === 2" name="check" :size="16" />
            </span>
            <span class="task-main">
              <span class="task-name">{{ t.kpName }}</span>
              <span class="task-meta muted">
                {{ t.taskType === 'REVIEW' ? '复习知识点' : `练习 ${t.questionCnt} 题` }}
                <template v-if="t.taskType === 'PRACTICE' && t.doneCnt"> · 已做 {{ t.doneCnt }}</template>
              </span>
            </span>
            <button v-if="t.status !== 2" class="link-btn" type="button" @click="startTask(t)">开始</button>
            <span v-else class="muted small">已完成</span>
          </li>
        </ul>
        <p v-else class="muted rest">今天没有安排任务。</p>
      </div>
    </section>

    <!-- 常用入口：细线分隔的四格，不做成卡片 -->
    <nav class="grid" aria-label="常用功能">
      <router-link v-for="a in actions" :key="a.to" :to="a.to" class="cell">
        <AppIcon :name="a.icon" :size="24" />
        <span>{{ a.label }}</span>
      </router-link>
    </nav>

    <!-- 有家长发来绑定申请：放在显眼处，24 小时内不确认就失效 -->
    <router-link v-if="pendingBind.length" to="/student/parents" class="join-row">
      <AppIcon name="users" :size="20" />
      <span class="row-main">
        <span>{{ pendingBind[0].parentNickname || '家长' }}{{ pendingBind.length > 1 ? ` 等 ${pendingBind.length} 人` : '' }}申请绑定你的账号</span>
        <span class="muted small">24 小时内确认或拒绝，过期后需要家长重新发起</span>
      </span>
      <AppIcon name="chevron" :size="18" class="muted" />
    </router-link>

    <!-- 还没进班：提示用邀请码加入（老师布置的作业要进班后才收得到） -->
    <router-link v-if="classes && !inClass" to="/student/classes" class="join-row">
      <AppIcon name="users" :size="20" />
      <span class="row-main">
        <span>{{ pendingJoin ? '加入班级的申请等老师确认中' : '加入班级' }}</span>
        <span class="muted small">{{ pendingJoin ? '确认后就能收到老师布置的作业' : '输入老师给的邀请码，就能收到班级作业' }}</span>
      </span>
      <AppIcon name="chevron" :size="18" class="muted" />
    </router-link>

    <!-- 待完成的作业 -->
    <section v-if="pendingHomework.length" class="block">
      <h2 class="section-title">待完成的作业</h2>
      <ul class="sheet list">
        <li v-for="h in pendingHomework" :key="h.paperId">
          <router-link :to="`/student/assignments/${h.paperId}`" class="row-link">
            <span class="row-main">
              <span>{{ h.title }}</span>
              <span class="muted small">{{ h.className }} · {{ h.questionCount }} 题</span>
            </span>
            <span class="small" :class="dueSoon(h.deadline) ? 'due' : 'muted'">{{ monthDayTime(h.deadline) }} 截止</span>
          </router-link>
        </li>
      </ul>
    </section>

    <!-- 薄弱知识点 -->
    <section class="block">
      <h2 class="section-title">
        薄弱知识点
        <router-link class="more" to="/student/analysis">完整分析</router-link>
      </h2>
      <div v-if="loading" class="sheet placeholder muted">加载中…</div>
      <div v-else-if="!weak?.weakPoints?.length" class="sheet empty">
        <p>{{ weak?.hasData ? '目前没有明显的薄弱点。' : '还没有做题记录。' }}</p>
        <p class="muted">同一个知识点累计错 3 次，会出现在这里。</p>
      </div>
      <ul v-else class="sheet list">
        <li v-for="k in weak.weakPoints" :key="k.kpId" class="weak">
          <span class="row-main">
            <span>{{ k.kpName }}</span>
            <span class="muted small">{{ k.subjectName }} · {{ k.chapter }} · 累计错 {{ k.errorCount }} 次</span>
          </span>
          <span class="mastery">
            <span class="num" :class="{ low: k.mastery < 0.4 }">{{ mastery(k.mastery) }}</span>
            <span class="mini-bar"><i :style="{ width: k.mastery * 100 + '%' }" /></span>
          </span>
        </li>
      </ul>
    </section>

    <!-- 最近的错题 -->
    <section class="block">
      <h2 class="section-title">
        最近的错题
        <router-link v-if="stats" class="more" to="/student/wrong-book">错题本 · 共 {{ stats.total }} 道</router-link>
      </h2>
      <div v-if="loading" class="sheet placeholder muted">加载中…</div>
      <div v-else-if="!recent.length" class="sheet empty">
        <p>错题本还是空的。</p>
        <p class="muted">做题答错会自动收进来，也可以拍照录入。</p>
        <router-link to="/student/photo">拍照录一道题</router-link>
      </div>
      <ul v-else class="sheet list">
        <li v-for="w in recent" :key="w.id">
          <router-link :to="`/student/wrong-book/${w.id}`" class="row-link">
            <span class="row-main">
              <span class="stem">{{ w.stem }}</span>
              <span class="muted small">
                {{ w.subjectName }} · {{ TYPE_LABEL[w.questionType] || '未分类' }} · {{ MASTERY_LABEL[w.masteryStatus] }}
                <template v-if="w.repeatCount > 1"> · <span class="red-count">错 {{ w.repeatCount }} 次</span></template>
              </span>
            </span>
            <span class="muted small">{{ monthDay(w.firstAt) }}</span>
          </router-link>
        </li>
      </ul>
    </section>
    </div>

    <router-link v-if="bindings" class="foot-link small" to="/student/parents">
      家长绑定{{ boundParents ? ` · 已绑定 ${boundParents} 位家长` : '' }}
    </router-link>
  </div>
</template>

<style scoped>
.foot-link {
  display: block;
  margin-top: 8px;
  text-align: center;
}

.home {
  padding: 20px var(--gutter) 28px;
}

.head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  margin-bottom: 22px;
}

.date {
  margin: 0 0 2px;
  font-size: 13px;
}

.streak {
  margin-left: 8px;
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

.icon-btn:hover {
  background: var(--paper-sunk);
  color: var(--ink);
}

.block {
  margin-bottom: 26px;
}

.sheet {
  margin: 0;
  padding: 14px 16px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.placeholder {
  font-size: 14px;
}

.empty p {
  margin: 0 0 4px;
}

.empty .muted {
  font-size: 14px;
}

.empty a {
  display: inline-block;
  margin-top: 6px;
  font-size: 14px;
}

.progress-line {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
}

.progress-line b {
  color: var(--ink);
  font-weight: 600;
}

.bar,
.mini-bar {
  position: relative;
  overflow: hidden;
  background: var(--paper-sunk);
}

.bar {
  height: 3px;
  margin: 6px 0 4px;
}

.bar i,
.mini-bar i {
  position: absolute;
  inset: 0 auto 0 0;
  background: var(--accent);
}

.tasks,
.list {
  list-style: none;
  padding: 0;
}

.tasks {
  margin: 8px 0 0;
}

.tasks li {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
  border-top: 1px solid var(--rule);
}

.tasks li:first-child {
  border-top: 0;
}

/* 方格勾选框：像作业本上手画的格子 */
.box {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 18px;
  height: 18px;
  border: 1.5px solid var(--rule-strong);
  border-radius: 2px;
  color: var(--accent);
}

.done .box {
  border-color: var(--accent);
}

.done .task-name {
  color: var(--ink-3);
  text-decoration: line-through;
  text-decoration-color: var(--rule-strong);
}

.task-main,
.row-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.task-meta,
.small {
  font-size: 13px;
}

.rest {
  margin: 10px 0 0;
  font-size: 14px;
}

/* 四个入口：表格式细线分隔 */
.grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  margin: 0 0 26px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 14px 4px 12px;
  color: var(--ink);
  font-size: 13px;
}

.cell + .cell {
  border-left: 1px solid var(--rule);
}

.cell svg {
  color: var(--accent);
}

.cell:hover {
  background: var(--paper);
  text-decoration: none;
}

.list {
  padding: 0 16px;
}

.join-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: -12px 0 26px;
  padding: 12px 16px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink);
}

.join-row > svg:first-child {
  color: var(--accent);
}

.join-row:hover {
  text-decoration: none;
  background: var(--paper);
}

.list li {
  border-top: 1px solid var(--rule);
}

.list li:first-child {
  border-top: 0;
}

.row-link,
.weak {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
  color: var(--ink);
}

.row-link:hover {
  text-decoration: none;
}

.row-link:hover .stem,
.row-link:hover .row-main > span:first-child {
  color: var(--accent);
}

.stem {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.mastery {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
  width: 56px;
}

.mastery .num {
  font-family: var(--font-serif);
  font-size: 17px;
}

/* 红笔：只标出掌握度很低的数字、反复错的次数、快到期的截止时间 */
.mastery .low,
.red-count,
.due {
  color: var(--red);
}

.mini-bar {
  width: 56px;
  height: 2px;
}

  /* 宽屏：区块按列堆叠成两栏，避免按行对齐时右栏短内容下方露大段空白 */
  @media (min-width: 1100px) {
    .cols {
      columns: 2;
      column-gap: 32px;
    }

    .block {
      break-inside: avoid;
      margin-bottom: 24px;
    }
  }
</style>
