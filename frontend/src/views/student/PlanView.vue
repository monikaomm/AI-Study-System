<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { showConfirmDialog, showToast } from 'vant'
import { http } from '@/api/http'
import ReviewCard from '@/components/ReviewCard.vue'
import AppIcon from '@/components/AppIcon.vue'
import { monthDay, weekday } from '@/utils/format'

const route = useRoute()
const router = useRouter()

const plan = ref(null) // 当前或按 ID 打开的历史方案
const loading = ref(true)
const loadError = ref('')
const reviewTask = ref(null)
let loadVersion = 0
const mode = ref('view') // view | generate
const minutes = ref(30)
const preview = ref(null)
const removed = ref(new Set())
const genError = ref('')
const saving = ref(false)

const checkin = reactive({ show: false, task: null, doneCnt: 0, costMin: 20, remark: '' })
const adjustment = ref('')
const requesting = ref(false)

async function requestAdjustment() {
  if (!adjustment.value.trim()) return showToast('请填写需要调整的内容')
  requesting.value = true
  try {
    plan.value = await http.post(`/student/plans/${plan.value.id}/adjust-request`, { content: adjustment.value })
    adjustment.value = ''
    showToast('已提交，老师可在学生学情中查看并回复')
  } catch (e) { showToast(e.message) }
  finally { requesting.value = false }
}

/** 按日期分组；today 来自后端（北京时间） */
function groupByDay(p) {
  const days = []
  for (const t of p?.tasks || []) {
    let d = days[days.length - 1]
    if (!d || d.date !== t.planDate) days.push((d = { date: t.planDate, tasks: [] }))
    d.tasks.push(t)
  }
  return days
}

const days = computed(() => groupByDay(plan.value))
const progress = computed(() => (plan.value ? Math.round(Number(plan.value.completionRate)) : 0))

async function loadCurrent(id = route.params.id) {
  const version = ++loadVersion
  loading.value = true
  loadError.value = ''
  plan.value = null
  preview.value = null
  reviewTask.value = null
  adjustment.value = ''
  try {
    const result = await http.get(id ? `/student/plans/${id}` : '/student/plans/current')
    if (version !== loadVersion) return
    plan.value = result
    mode.value = !result || route.query.new ? 'generate' : 'view'
  } catch (e) {
    if (version === loadVersion) loadError.value = e.message
  } finally {
    if (version === loadVersion) loading.value = false
  }
}

function stepMinutes(d) {
  minutes.value = Math.min(120, Math.max(10, minutes.value + d))
}

async function makePreview() {
  genError.value = ''
  removed.value = new Set()
  try {
    preview.value = await http.post('/student/plans/preview', { dailyMinutes: minutes.value })
  } catch (e) {
    preview.value = null
    genError.value = e.code === 'NO_WEAKNESS' ? 'NO_WEAKNESS' : e.message
  }
}

function toggleRemove(i) {
  const s = new Set(removed.value)
  if (s.has(i)) s.delete(i)
  else s.add(i)
  removed.value = s
}

async function save(replaceExisting = false) {
  saving.value = true
  const edited = removed.value.size > 0
  const tasks = edited
    ? preview.value.tasks.filter((t, i) => !removed.value.has(i)).map((t) => ({
      planDate: t.planDate, kpId: t.kpId, taskType: t.taskType, questionCnt: t.questionCnt,
    }))
    : undefined
  try {
    plan.value = await http.post('/student/plans', { dailyMinutes: minutes.value, tasks, replaceExisting })
    mode.value = 'view'
    preview.value = null
    router.replace(`/student/plan/${plan.value.id}`)
    showToast('方案已保存，每天 18:00 会提醒你')
  } catch (e) {
    if (e.code === 'PLAN_EXISTS') {
      try {
        await showConfirmDialog({ title: '替换方案', message: '已有进行中的方案。替换后，旧方案标记为已放弃。', confirmButtonText: '替换' })
        return save(true)
      } catch {
        return
      }
    }
    showToast(e.message)
  } finally {
    saving.value = false
  }
}

function canAct(t) {
  return plan.value?.status === 1 && t.planDate <= plan.value.today && t.status !== 2
}

async function startPractice(t) {
  try {
    const paper = await http.post(`/student/plan-tasks/${t.id}/practice`)
    router.push(`/student/practice/${paper.paperId}`)
  } catch (e) {
    showToast(e.message)
  }
}

function openCheckin(t) {
  Object.assign(checkin, { show: true, task: t, doneCnt: t.taskType === 'REVIEW' ? 0 : t.questionCnt, costMin: 20, remark: '' })
}

async function submitCheckin() {
  try {
    const r = await http.post(`/student/plan-tasks/${checkin.task.id}/checkin`, {
      doneCnt: checkin.doneCnt, costMin: checkin.costMin, remark: checkin.remark || null,
    })
    checkin.show = false
    showToast(r.planStatus === 2 ? '本周方案全部完成' : r.taskStatus === 2 ? '这项任务完成了' : '已记录')
    await loadCurrent(plan.value.id)
  } catch (e) {
    showToast(e.message)
  }
}

async function abandon() {
  try {
    await showConfirmDialog({ title: '放弃方案', message: '放弃后可以重新生成新的方案。', confirmButtonText: '放弃' })
  } catch {
    return
  }
  try {
    await http.post(`/student/plans/${plan.value.id}/abandon`)
    await loadCurrent(plan.value.id)
  } catch (e) { showToast(e.message) }
}

function dayLabel(date, today) {
  return `${monthDay(date)} ${weekday(date)}${date === today ? ' · 今天' : ''}`
}

watch(() => route.fullPath, () => loadCurrent(), { immediate: true })
</script>

<template>
  <div class="page">
    <header class="top spread">
      <h1 class="serif">学习方案</h1>
      <router-link to="/student/plan/history" class="link-btn small">历史方案</router-link>
    </header>

    <p v-if="loading" class="muted">加载中…</p>

    <div v-else-if="loadError" class="empty-note" role="alert">
      <p>{{ loadError }}</p><button class="btn" @click="loadCurrent()">重试</button>
    </div>

    <!-- 当前或历史方案 -->
    <template v-else-if="mode === 'view' && plan">
      <section class="sheet head">
        <p class="muted small">{{ plan.period }} · 每天约 {{ plan.dailyMinutes }} 分钟 · {{ plan.creatorType === 'AI' ? '系统生成' : '自己调整过' }}</p>
        <p class="small">{{ plan.statusText }} · {{ plan.startDate }} — {{ plan.endDate }}</p>
        <p class="goal">{{ plan.goal }}</p>
        <div class="spread small">
          <router-link to="/student/plan">当前方案</router-link>
          <router-link to="/student/plan?new=1">生成新方案</router-link>
        </div>
        <div class="spread small"><span class="muted">已完成 {{ plan.completedTasks }} / {{ plan.totalTasks }} 个任务</span><span class="num">{{ progress }}%</span></div>
        <div class="bar"><i :style="{ width: progress + '%' }" /></div>
        <p v-if="plan.deferredMessage" class="muted small deferred">
          {{ plan.deferredMessage }}：{{ plan.deferredKps.map((k) => k.kpName).join('、') }}
        </p>
      </section>

      <section v-for="d in days" :key="d.date" class="day">
        <h3 class="day-title" :class="{ today: d.date === plan.today }">{{ dayLabel(d.date, plan.today) }}</h3>
        <ul class="list-sheet">
          <li v-for="t in d.tasks" :key="t.id" class="task" :class="{ done: t.status === 2 }">
            <span class="box"><AppIcon v-if="t.status === 2" name="check" :size="15" /></span>
            <span class="stack grow">
              <span class="name">{{ t.kpName }}</span>
              <span class="muted small">
                {{ t.subjectName }} · {{ t.taskType === 'REVIEW' ? '复习知识点卡片' : `练习 ${t.questionCnt} 题` }}
                <template v-if="t.doneCnt"> · 已做 {{ t.doneCnt }}</template>
                <template v-if="t.checkedInToday"> · 今天已打卡</template>
              </span>
            </span>
            <button v-if="t.taskType === 'REVIEW'" class="link-btn small" type="button" @click="reviewTask = t">看卡片</button>
            <span v-if="canAct(t)" class="ops small">
              <button v-if="t.taskType === 'PRACTICE'" class="link-btn" type="button" @click="startPractice(t)">做题</button>
              <button v-if="t.taskType !== 'REVIEW'" class="link-btn" type="button" @click="openCheckin(t)">打卡</button>
            </span>
            <span v-else-if="t.planDate > plan.today" class="muted small">未开始</span>
          </li>
        </ul>
      </section>

      <section v-if="plan.status === 1 || plan.adjustRequest" class="sheet block">
        <h2 class="section-title">方案调整建议</h2>
        <p v-if="plan.adjustRequest" class="small">我的申请：{{ plan.adjustRequest }}</p>
        <p v-if="plan.adjustReply" class="small">老师回复：{{ plan.adjustReply }}</p>
        <p v-else-if="plan.adjustRequest" class="muted small">{{ plan.status === 1 ? '等待老师回复。你也可以自行重新生成方案。' : '方案已结束，调整申请不再处理。' }}</p>
        <form v-if="plan.status === 1" @submit.prevent="requestAdjustment">
          <textarea v-model="adjustment" class="textarea" rows="3" maxlength="512" placeholder="说明任务太多、难度不合适等情况" aria-label="方案调整申请" />
          <button class="btn" type="submit" :disabled="requesting">{{ requesting ? '提交中…' : '提交调整申请' }}</button>
        </form>
      </section>
      <button v-if="plan.status === 1" class="btn btn--ghost btn--block abandon" type="button" @click="abandon">放弃这个方案</button>
    </template>

    <!-- 生成方案 -->
    <template v-else>
      <router-link v-if="plan" to="/student/plan" class="small">← 返回当前方案</router-link>
      <section class="sheet">
        <p>按你的薄弱知识点排 7 天的任务：同一知识点不会连续 3 天出现，题库里没题的知识点改成复习卡片。</p>
        <div class="form-row">
          <span class="label">每天能学多久（10~120 分钟）</span>
          <div class="stepper">
            <button type="button" @click="stepMinutes(-10)">−</button>
            <span class="num val">{{ minutes }} 分钟</span>
            <button type="button" @click="stepMinutes(10)">+</button>
          </div>
        </div>
        <button class="btn btn--block" type="button" @click="makePreview">{{ preview ? '重新排一次' : '生成预览' }}</button>
      </section>

      <div v-if="genError === 'NO_WEAKNESS'" class="empty-note gap">
        <p>先做几道题，才能知道你的薄弱点。</p>
        <router-link to="/student/practice">去练习</router-link>
      </div>
      <p v-else-if="genError" class="empty-note gap">{{ genError }}</p>

      <template v-if="preview">
        <p class="goal gap">{{ preview.goal }}</p>
        <p v-if="preview.deferredMessage" class="muted small">{{ preview.deferredMessage }}</p>
        <p class="muted small">不想要的任务点右边的 × 去掉，再保存。</p>
        <section v-for="d in groupByDay(preview)" :key="d.date" class="day">
          <h3 class="day-title">{{ dayLabel(d.date, preview.today) }}</h3>
          <ul class="list-sheet">
            <li v-for="t in d.tasks" :key="preview.tasks.indexOf(t)" class="task" :class="{ cut: removed.has(preview.tasks.indexOf(t)) }">
              <span class="stack grow">
                <span class="name">{{ t.kpName }}</span>
                <span class="muted small">{{ t.taskType === 'REVIEW' ? '复习知识点卡片' : `练习 ${t.questionCnt} 题` }}</span>
              </span>
              <button class="x" type="button" :aria-label="removed.has(preview.tasks.indexOf(t)) ? '恢复' : '去掉'" @click="toggleRemove(preview.tasks.indexOf(t))">
                <AppIcon :name="removed.has(preview.tasks.indexOf(t)) ? 'plus' : 'cross'" :size="16" />
              </button>
            </li>
          </ul>
        </section>
        <button class="btn btn--block" type="button" :disabled="saving || removed.size === preview.tasks.length" @click="save()">
          保存方案（{{ preview.tasks.length - removed.size }} 个任务）
        </button>
      </template>
    </template>

    <van-popup :show="!!reviewTask" position="bottom" round closeable :style="{ maxHeight: '85vh' }" @update:show="v => { if (!v) reviewTask = null }">
      <ReviewCard v-if="reviewTask" :key="reviewTask.id" :task="reviewTask" :can-checkin="canAct(reviewTask)"
        @checkin="openCheckin(reviewTask); reviewTask = null" />
    </van-popup>

    <van-dialog v-model:show="checkin.show" title="打卡" show-cancel-button confirm-button-text="记录" @confirm="submitCheckin">
      <div v-if="checkin.task" class="ck">
        <p class="small muted">{{ checkin.task.kpName }}</p>
        <label v-if="checkin.task.taskType === 'PRACTICE'" class="form-row">
          <span class="label">今天做了几题（0~50）</span>
          <input v-model.number="checkin.doneCnt" class="input" type="number" min="0" max="50" />
        </label>
        <label class="form-row">
          <span class="label">用了多少分钟</span>
          <input v-model.number="checkin.costMin" class="input" type="number" min="0" max="300" />
        </label>
        <label class="form-row">
          <span class="label">备注（可不填）</span>
          <input v-model="checkin.remark" class="input" maxlength="255" />
        </label>
      </div>
    </van-dialog>
  </div>
</template>

<style scoped>
.top {
  padding: 20px 0 14px;
}

.top h1 {
  font-size: 24px;
}

.head p {
  margin: 0 0 6px;
}

.goal {
  font-family: var(--font-serif);
  font-size: 16px;
  line-height: 1.6;
}

.head .bar {
  margin: 6px 0 0;
}

.deferred {
  margin-top: 8px !important;
}

.day {
  margin-top: 16px;
}

.day-title {
  margin: 0 0 6px;
  color: var(--ink-2);
  font-size: 14px;
  font-weight: 600;
}

.day-title.today {
  color: var(--accent);
}

.task {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 0;
}

.grow {
  flex: 1;
}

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

.done .name {
  color: var(--ink-3);
  text-decoration: line-through;
  text-decoration-color: var(--rule-strong);
}

.ops {
  display: flex;
  gap: 14px;
}

.cut .name {
  color: var(--ink-3);
  text-decoration: line-through;
}

.x {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border: 0;
  border-radius: var(--radius);
  background: none;
  color: var(--ink-3);
  cursor: pointer;
}

.x:hover {
  background: var(--paper-sunk);
}

.stepper {
  display: flex;
  align-items: center;
  gap: 10px;
}

.stepper button {
  width: 40px;
  height: 36px;
  border: 1px solid var(--rule-strong);
  border-radius: var(--radius);
  background: var(--sheet);
  font-size: 18px;
  cursor: pointer;
}

.val {
  min-width: 70px;
  text-align: center;
}

.gap {
  margin-top: 16px;
}

.abandon {
  margin-top: 24px;
}

.ck {
  padding: 8px 20px 0;
}
</style>
