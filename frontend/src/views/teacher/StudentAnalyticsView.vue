<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import ResponsiveTable from '@/components/ResponsiveTable.vue'
import { http } from '@/api/http'
import ClassWrongTable from '@/components/ClassWrongTable.vue'
import WeeklyComments from '@/components/WeeklyComments.vue'
import { mastery, monthDay } from '@/utils/format'

// UC-T-05 学生个人学情：与学生自己看到的同一套弱项分析（限本班学科）+ 个人错题（专项错题按知识点筛）
const route = useRoute()
const clazzId = computed(() => Number(route.params.clazzId))
const studentId = computed(() => Number(route.params.studentId))
const period = ref('ALL')
const data = ref(null)
const clazz = ref(null)
const error = ref('')
const plan = ref(null)
const reply = ref('')
const replying = ref(false)
const planPath = () => `/teacher/classes/${clazzId.value}/students/${studentId.value}/plan`

async function replyAdjustment() {
  if (!reply.value.trim()) return ElMessage.warning('请填写建议')
  replying.value = true
  try {
    plan.value = await http.post(`${planPath()}/${plan.value.id}/adjust-reply`, {
      content: reply.value, requestedAt: plan.value.adjustRequestedAt,
    })
    reply.value = ''
    ElMessage.success('已回复，学生将收到通知')
  } catch (e) { ElMessage.error(e.message) }
  finally { replying.value = false }
}
const PERIODS = [
  { value: 'WEEK', label: '本周' },
  { value: 'MONTH', label: '本月' },
  { value: 'ALL', label: '全部' },
]

let loadVersion = 0
async function load() {
  const version = ++loadVersion
  data.value = null
  plan.value = null
  reply.value = ''
  error.value = ''
  try {
    const [analysis, adjustment, classroom] = await Promise.all([
      http.get(`/teacher/classes/${clazzId.value}/students/${studentId.value}/analysis`, { period: period.value }),
      http.get(planPath(), { planId: route.query.planId || undefined }),
      http.get(`/teacher/classes/${clazzId.value}`),
    ])
    if (version !== loadVersion) return
    data.value = analysis
    plan.value = adjustment
    clazz.value = classroom
    await nextTick()
    if (route.hash === '#plan-adjustment') document.getElementById('plan-adjustment')?.scrollIntoView({ block: 'start' })
  } catch (e) {
    if (version === loadVersion) error.value = e.message
  }
}

watch([period, clazzId, studentId, () => route.query.planId], load, { immediate: true })

</script>

<template>
  <div>
    <header class="page-head">
      <div>
        <router-link :to="{ path: '/teacher/analytics', query: { clazzId } }" class="small">← {{ clazz?.name || '班级学情' }}</router-link>
        <h1 class="serif">{{ data?.studentName || '学生' }}</h1>
        <p v-if="data" class="muted small">
          <template v-if="data.studentNo">学号 {{ data.studentNo }} · </template>{{ monthDay(data.joinedAt) }}加入 · 本班学科错题 {{ data.wrongQuestionCount }} 道
        </p>
      </div>
    </header>

    <p v-if="error" class="empty-note">{{ error }}</p>
    <template v-else-if="data">
      <div class="period-line">
        <div class="periods" role="radiogroup" aria-label="统计周期">
          <button v-for="p in PERIODS" :key="p.value" type="button" role="radio" :aria-checked="period === p.value"
            :class="{ on: period === p.value }" @click="period = p.value">{{ p.label }}</button>
        </div>
        <span class="muted small">与学生自己在“弱项分析”里看到的一致</span>
      </div>

      <p v-if="data.analysis.message" class="note-line">{{ data.analysis.message }}</p>
      <div v-if="data.analysis.suggestion" class="suggest sheet"><span class="muted small">学生端给出的建议</span><br />{{ data.analysis.suggestion }}</div>

      <section id="plan-adjustment" v-if="plan?.adjustRequest" class="sheet block">
        <h2 class="section-title">学习方案调整申请</h2>
        <p>{{ plan.adjustRequest }}</p>
        <p v-if="plan.adjustReply">已回复：{{ plan.adjustReply }}</p>
        <p v-else-if="plan.status !== 1" class="muted">该方案已结束，申请仅供回看。学生可在新方案中重新申请调整。</p>
        <form v-else @submit.prevent="replyAdjustment">
          <el-input v-model="reply" type="textarea" :rows="3" maxlength="512" placeholder="给学生调整建议，具体方案仍由学生确认" />
          <el-button native-type="submit" type="primary" :loading="replying">回复学生</el-button>
        </form>
      </section>
      <h2 class="section-title">薄弱知识点</h2>
      <ResponsiveTable :rows="data.analysis.weakPoints" empty-text="这个周期没有达到弱项标准的知识点。">
        <el-table-column prop="kpName" label="知识点" min-width="120" />
        <el-table-column prop="chapter" label="章节" width="120" />
        <el-table-column label="累计错" width="76" align="right">
          <template #default="{ row }"><span class="num">{{ row.errorCount }}</span></template>
        </el-table-column>
        <el-table-column label="正确率" width="76" align="right">
          <template #default="{ row }"><span class="num">{{ row.accuracy == null ? '—' : Math.round(row.accuracy * 100) + '%' }}</span></template>
        </el-table-column>
        <el-table-column label="掌握度" width="140">
          <template #default="{ row }">
            <span class="mastery">
              <span class="num" :class="{ red: row.mastery < 0.4 }">{{ mastery(row.mastery) }}</span>
              <span class="bar"><i :style="{ width: row.mastery * 100 + '%' }" /></span>
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="suggestion" label="建议" min-width="220" />
        <template #card="{ row }">
          <div class="spread">
            <span class="card-title">{{ row.kpName }}</span>
            <span class="num" :class="{ red: row.mastery < 0.4 }">{{ mastery(row.mastery) }}</span>
          </div>
          <div class="card-row">
            <span class="k">{{ row.chapter }}</span>
            <span class="v">累计错 {{ row.errorCount }} · 正确率 {{ row.accuracy == null ? '—' : Math.round(row.accuracy * 100) + '%' }}</span>
          </div>
          <p class="card-body">{{ row.suggestion }}</p>
        </template>
      </ResponsiveTable>

      <WeeklyComments :key="`${clazzId}-${studentId}`" :clazz-id="clazzId" :student-id="studentId" />
      <h2 class="section-title wrong-title">个人错题</h2>
      <ClassWrongTable :clazz-id="clazzId" :subject-id="clazz?.subjectId ?? null" :student-id="studentId" />
    </template>
  </div>
</template>

<style scoped>
.page-head {
  margin-bottom: 16px;
}

.page-head h1 {
  margin-top: 6px;
  font-size: 24px;
}

.page-head p {
  margin: 4px 0 0;
}

.period-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 14px;
  margin-bottom: 14px;
}

.periods {
  display: flex;
}

.periods button {
  height: 30px;
  padding: 0 14px;
  border: 1px solid var(--rule-strong);
  background: var(--sheet);
  color: var(--ink-2);
  font-size: 14px;
  cursor: pointer;
  transition: color var(--dur) var(--ease), border-color var(--dur) var(--ease), background-color var(--dur) var(--ease);
}

.periods button + button {
  border-left: 0;
}

.periods button:first-child {
  border-radius: var(--radius) 0 0 var(--radius);
}

.periods button:last-child {
  border-radius: 0 var(--radius) var(--radius) 0;
}

.periods button.on {
  border-color: var(--accent);
  background: var(--accent-wash);
  color: var(--accent);
}

.note-line {
  margin: 0 0 10px;
  color: var(--ink-2);
  font-size: 14px;
}

.suggest {
  margin-bottom: 18px;
}

.mastery {
  display: flex;
  align-items: center;
  gap: 8px;
}

.mastery .bar {
  flex: 1;
}

.red {
  color: var(--red);
}

.wrong-title {
  margin-top: 26px;
}
</style>
