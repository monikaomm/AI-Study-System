<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import QaAnswer from '@/components/QaAnswer.vue'
import PlanOversight from '@/components/PlanOversight.vue'
import { TYPE_LABEL, MASTERY_LABEL, monthDay, weekday, mastery } from '@/utils/format'

// 家长只读查看（决策 D1：不能修改学习方案与错题；受孩子设置的可见范围约束）
const route = useRoute()
const router = useRouter()
const sid = route.params.id
const children = ref([])
const current = computed(() => children.value.find((c) => String(c.studentId) === String(sid)))

function switchChild(e) {
  router.replace(`/parent/children/${e.target.value}`)
}
const tab = ref(route.query.tab === 'reports' ? 'reports' : 'plan')
const TABS = [
  { k: 'plan', label: '学习方案' },
  { k: 'weak', label: '弱项' },
  { k: 'reports', label: '周报' },
  { k: 'wrong', label: '错题' },
  { k: 'qa', label: '答疑' },
]
const data = ref({})
const hidden = ref({})
const errors = ref({})
const loading = ref(false)

const API = {
  plan: `/parent/children/${sid}/plan`,
  weak: `/parent/children/${sid}/weakness`,
  reports: `/parent/children/${sid}/reports`,
  wrong: `/parent/children/${sid}/wrong-questions`,
  qa: `/parent/children/${sid}/qa`,
}

// 错题按科目 / 录入时间筛选（UC-P-05）
const wf = ref({ subjectId: '', from: '', to: '' })
const subjects = ref([])

async function filterWrong() {
  try {
    data.value = { ...data.value, wrong: await http.get(API.wrong, { ...wf.value, size: 50 }) }
  } catch (e) {
    errors.value = { ...errors.value, wrong: e.message }
  }
}

// 答疑记录按知识点筛选：选项取自已有记录里出现过的知识点
const qaKp = ref('')
const qaKps = ref([])

async function filterQa() {
  try {
    data.value = { ...data.value, qa: await http.get(API.qa, { kpId: qaKp.value || undefined, size: 50 }) }
  } catch (e) {
    errors.value = { ...errors.value, qa: e.message }
  }
}

async function load(k) {
  if (k in data.value || hidden.value[k] || errors.value[k]) return
  loading.value = true
  try {
    data.value = { ...data.value, [k]: await http.get(API[k], k === 'weak' ? { period: 'ALL' } : k === 'qa' ? { size: 50 } : undefined) }
    if (k === 'qa') {
      const seen = new Map()
      data.value.qa.records.forEach((q) => q.kpId && seen.set(q.kpId, q.kpName))
      qaKps.value = [...seen].map(([id, name]) => ({ id, name }))
    }
  } catch (e) {
    if (e.code === 'SCOPE_HIDDEN') hidden.value = { ...hidden.value, [k]: true }
    else errors.value = { ...errors.value, [k]: e.message }
  } finally {
    loading.value = false
  }
}

function days(plan) {
  const out = []
  for (const t of plan?.tasks || []) {
    let d = out[out.length - 1]
    if (!d || d.date !== t.planDate) out.push((d = { date: t.planDate, tasks: [] }))
    d.tasks.push(t)
  }
  return out
}

watch(tab, (k) => {
  load(k)
  if (k === 'wrong' && !subjects.value.length) http.get('/catalog/subjects').then((r) => (subjects.value = r)).catch(() => {})
})
onMounted(() => {
  load(tab.value)
  http.get('/parent/children').then((r) => (children.value = r)).catch(() => {})
})
</script>

<template>
  <MobilePage :title="current ? `${current.realName || current.nickname}的学习` : '孩子的学习情况'" back="/parent">
    <template v-if="children.length > 1" #right>
      <select class="switch-child" :value="sid" aria-label="切换孩子" @change="switchChild">
        <option v-for="c in children" :key="c.studentId" :value="c.studentId">{{ c.realName || c.nickname }}</option>
      </select>
    </template>
    <div v-ink class="seg">
      <button v-for="t in TABS" :key="t.k" type="button" :class="{ on: tab === t.k }" @click="tab = t.k">{{ t.label }}</button>
    </div>

    <!-- 切换标签时内容淡入；key 跟着 tab 变，旧内容先淡出 -->
    <Transition name="swap" mode="out-in">
    <div :key="tab">
    <p v-if="hidden[tab]" class="empty-note">孩子没有开放这部分给家长查看。</p>
    <p v-else-if="errors[tab]" class="empty-note">{{ errors[tab] }}</p>
    <p v-else-if="!(tab in data)" class="muted">加载中…</p>

    <!-- 学习方案 -->
    <template v-else-if="tab === 'plan'">
      <p v-if="!data.plan" class="empty-note">孩子暂无学习计划</p>
      <template v-else>
        <section class="sheet">
          <p class="muted small">{{ data.plan.period }} · 每天约 {{ data.plan.dailyMinutes }} 分钟</p>
          <p class="goal">{{ data.plan.goal }}</p>
          <div class="spread small"><span class="muted">已完成 {{ data.plan.completedTasks }} / {{ data.plan.totalTasks }} 个任务</span><span class="num">{{ Math.round(data.plan.completionRate) }}%</span></div>
          <div class="bar"><i :style="{ width: data.plan.completionRate + '%' }" /></div>
        </section>
        <section v-for="d in days(data.plan)" :key="d.date" class="day">
          <h3 class="day-title">{{ monthDay(d.date) }} {{ weekday(d.date) }}<template v-if="d.date === data.plan.today"> · 今天</template></h3>
          <ul class="list-sheet">
            <li v-for="t in d.tasks" :key="t.id" class="spread task">
              <span class="stack">
                <span :class="{ done: t.status === 2 }">{{ t.kpName }}</span>
                <span class="muted small">{{ t.taskType === 'REVIEW' ? '复习知识点卡片' : `练习 ${t.questionCnt} 题` }}<template v-if="t.doneCnt"> · 已做 {{ t.doneCnt }}</template></span>
              </span>
              <span class="small" :class="t.status === 2 ? 'correct' : 'muted'">{{ ['未开始', '进行中', '已完成'][t.status] }}</span>
            </li>
          </ul>
        </section>
      </template>
      <!-- UC-P-06：提醒、向老师提建议（不能改计划） -->
      <PlanOversight :student-id="sid" :child-name="current ? current.realName || current.nickname : '孩子'" />
    </template>

    <!-- 弱项 -->
    <template v-else-if="tab === 'weak'">
      <p v-if="!data.weak.weakPoints.length" class="empty-note">{{ data.weak.hasData ? '目前没有明显的薄弱点。' : '还没有做题记录。' }}</p>
      <ul v-else class="list-sheet">
        <li v-for="k in data.weak.weakPoints" :key="k.kpId" class="kp">
          <div class="spread">
            <span class="stack">
              <span>{{ k.kpName }}</span>
              <span class="muted small">{{ k.subjectName }} · 累计错 {{ k.errorCount }} 次</span>
            </span>
            <span class="serif m" :class="{ low: k.mastery < 0.4 }">{{ mastery(k.mastery) }}</span>
          </div>
          <p class="small tip">{{ k.suggestion }}</p>
        </li>
      </ul>
    </template>

    <!-- 周报 -->
    <template v-else-if="tab === 'reports'">
      <p v-if="!data.reports.length" class="empty-note">还没有学情报告。每周一 08:00 自动生成上周的周报。</p>
      <article v-for="r in data.reports" :key="r.id" class="sheet report">
        <div class="spread">
          <p class="muted small">{{ monthDay(r.generatedAt) }} 生成 · {{ { WEEK: '周报', MONTH: '月报', ALL: '全部' }[r.period] }}</p>
          <router-link :to="`/parent/children/${sid}/reports/${r.id}/print`" class="small print-link">打印 / 另存 PDF</router-link>
        </div>
        <div class="nums">
          <div><span class="big-num">{{ r.wrongTotal }}</span><span class="muted small">新增错题</span></div>
          <div><span class="big-num">{{ r.correctRate == null ? '—' : Math.round(r.correctRate) }}</span><span class="muted small">正确率 %</span></div>
          <div><span class="big-num">{{ r.planRate == null ? '—' : Math.round(r.planRate) }}</span><span class="muted small">方案完成 %</span></div>
        </div>
        <p v-if="r.weakSnapshot.length" class="small">薄弱点：{{ r.weakSnapshot.map((w) => w.kpName).join('、') }}</p>
        <p class="small">{{ r.suggestion }}</p>
        <p v-if="r.teacherComment" class="small comment">老师：{{ r.teacherComment }}</p>
      </article>
    </template>

    <!-- 错题 -->
    <template v-else-if="tab === 'wrong'">
      <form class="wf" novalidate @submit.prevent="filterWrong">
        <select v-model="wf.subjectId" class="select" aria-label="科目" @change="filterWrong">
          <option value="">全部科目</option>
          <option v-for="s in subjects" :key="s.id" :value="s.id">{{ s.name }}</option>
        </select>
        <router-link :to="`/parent/children/${sid}/print`" class="small print-link">打印错题</router-link>
        <span class="range small muted">
          从 <input v-model="wf.from" type="date" class="input" aria-label="录入从" @change="filterWrong" />
          到 <input v-model="wf.to" type="date" class="input" aria-label="录入到" @change="filterWrong" />
        </span>
      </form>
      <p v-if="!data.wrong.records.length" class="empty-note">{{ wf.subjectId || wf.from || wf.to ? '没有符合条件的错题。' : '错题本是空的。' }}</p>
      <ul v-else class="list-sheet">
        <li v-for="w in data.wrong.records" :key="w.id" class="kp">
          <span class="stem">{{ w.stem }}</span>
          <span class="muted small">{{ w.subjectName }} · {{ TYPE_LABEL[w.questionType] || '—' }} · {{ MASTERY_LABEL[w.masteryStatus] }} · {{ monthDay(w.firstAt) }}</span>
        </li>
      </ul>
      <p class="muted small">共 {{ data.wrong.total }} 道</p>
    </template>

    <!-- 答疑记录：只读，没有回复入口（决策 D2） -->
    <template v-else-if="tab === 'qa'">
      <select v-if="qaKps.length" v-model="qaKp" class="select qa-filter" aria-label="按知识点筛选" @change="filterQa">
        <option value="">全部知识点</option>
        <option v-for="k in qaKps" :key="k.id" :value="k.id">{{ k.name }}</option>
      </select>
      <p v-if="!data.qa.records.length" class="empty-note">{{ qaKp ? '这个知识点没有答疑记录。' : '孩子还没有向 AI 提过问题。' }}</p>
      <ul v-else class="list-sheet">
        <li v-for="q in data.qa.records" :key="q.id"><QaAnswer :qa="q" /></li>
      </ul>
      <p class="muted small">家长只能查看，不能回复或继续提问。</p>
    </template>
    </div>
    </Transition>
  </MobilePage>
</template>

<style scoped>
.goal {
  margin: 6px 0;
  font-family: var(--font-serif);
}

.sheet .bar {
  margin-top: 6px;
}

.day {
  margin-top: 14px;
}

.day-title {
  margin: 0 0 6px;
  color: var(--ink-2);
  font-size: 14px;
}

.task,
.kp {
  padding: 11px 0;
}

.kp {
  display: flex;
  flex-direction: column;
}

.done {
  color: var(--ink-3);
  text-decoration: line-through;
}

.m {
  font-size: 20px;
}

.m.low {
  color: var(--red);
}

.tip {
  margin: 4px 0 0;
  color: var(--ink-2);
}

.report p {
  margin: 4px 0;
}

.nums {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  margin: 8px 0;
  text-align: center;
}

.nums > div {
  display: flex;
  flex-direction: column;
}

.nums > div + div {
  border-left: 1px solid var(--rule);
}

.comment {
  padding-left: 8px;
  border-left: 2px solid var(--accent);
}

.stem {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.switch-child {
  height: 30px;
  max-width: 110px;
  padding: 0 6px;
  border: 1px solid var(--rule-strong);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink);
  font: inherit;
  font-size: 13px;
}

.qa-filter {
  height: 36px;
  margin-bottom: 10px;
  font-size: 14px;
}

.wf {
  display: grid;
  grid-template-columns: 1fr auto;
  gap: 8px 12px;
  margin-bottom: 10px;
}

.wf .range {
  display: flex;
  grid-column: 1 / -1;
  align-items: center;
  gap: 6px;
}

.wf .range .input {
  flex: 1;
  min-width: 0;
}

.wf .select,
.wf .input {
  height: 34px;
  font-size: 13px;
}

.print-link {
  align-self: center;
}
</style>
