<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import ResponsiveTable from '@/components/ResponsiveTable.vue'
import { http, download } from '@/api/http'
import ClassWrongTable from '@/components/ClassWrongTable.vue'
import { TYPE_LABEL, monthDayTime, mastery } from '@/utils/format'

// UC-T-04 班级学情分析 + UC-T-03 班级错题集合 + UC-T-13 导出（CSV / 打印成 PDF）
const route = useRoute()
const router = useRouter()
const classes = ref([])
const clazzId = ref(null)
const period = ref('WEEK')
const tab = ref('analysis')
const data = ref(null)
const members = ref([])
const loading = ref(false)
const questionFilter = ref(null)
const PERIODS = [
  { value: 'WEEK', label: '本周' },
  { value: 'MONTH', label: '本月' },
  { value: 'ALL', label: '全部' },
]

const clazz = computed(() => classes.value.find((c) => c.id === clazzId.value))

async function load() {
  if (!clazzId.value) return
  loading.value = true
  try {
    data.value = await http.get(`/teacher/classes/${clazzId.value}/analysis`, { period: period.value, top: 10 })
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

watch(clazzId, async (id) => {
  questionFilter.value = null
  members.value = id ? await http.get(`/teacher/classes/${id}/members`) : []
  load()
})
watch(period, load)

function compose() {
  const kpIds = data.value.weakPoints.map((w) => w.kpId).join(',')
  router.push({ path: '/teacher/papers', query: { compose: 1, clazzId: clazzId.value, kpIds } })
}

const exporting = ref(false)
async function exportCsv() {
  exporting.value = true
  try {
    await download(`/teacher/classes/${clazzId.value}/export/analysis`, { period: period.value })
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    exporting.value = false
  }
}

function printPdf() {
  window.print()
}

const periodLabel = computed(() => PERIODS.find((p) => p.value === period.value)?.label)

function showQuestion(q) {
  questionFilter.value = q.questionId
  tab.value = 'wrongs'
}

onMounted(async () => {
  classes.value = await http.get('/teacher/classes')
  const wanted = Number(route.query.clazzId)
  clazzId.value = classes.value.some((c) => c.id === wanted) ? wanted : classes.value[0]?.id ?? null
  if (route.query.tab === 'wrongs') tab.value = 'wrongs'
})
</script>

<template>
  <div>
    <header class="page-head">
      <div class="title-line">
        <h1 class="serif">学情</h1>
        <el-select v-if="classes.length" v-model="clazzId" class="class-pick" aria-label="班级">
          <el-option v-for="c in classes" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
      </div>
      <div v-if="clazz && tab === 'analysis'" class="tools no-print">
        <el-button :loading="exporting" :disabled="!data" @click="exportCsv">导出 Excel</el-button>
        <el-button :disabled="!data" @click="printPdf">打印 / 导出 PDF</el-button>
      </div>
    </header>
    <p v-if="clazz && data" class="print-only print-title serif">{{ clazz.name }} · 班级学情（{{ periodLabel }}）</p>

    <p v-if="!classes.length" class="empty-note">先创建班级、邀请学生，这里会汇总全班的错题和薄弱知识点。</p>
    <template v-else-if="clazz">
      <div v-ink class="seg no-print" role="tablist">
        <button type="button" role="tab" :class="{ on: tab === 'analysis' }" @click="tab = 'analysis'">班级学情</button>
        <button type="button" role="tab" :class="{ on: tab === 'wrongs' }" @click="tab = 'wrongs'">班级错题</button>
      </div>

      <Transition name="swap" mode="out-in">
      <section v-if="tab === 'analysis'" v-loading="loading">
        <div class="period-line">
          <div class="periods no-print" role="radiogroup" aria-label="统计周期">
            <button v-for="p in PERIODS" :key="p.value" type="button" role="radio" :aria-checked="period === p.value"
              :class="{ on: period === p.value }" @click="period = p.value">{{ p.label }}</button>
          </div>
          <span v-if="data" class="muted small">
            {{ data.from ? `${data.from} 至 ${data.to}` : `截至 ${data.to}` }}<template v-if="data.subjectName"> · {{ data.subjectName }}</template>
            · 统计于 {{ monthDayTime(data.generatedAt) }}（5 分钟内不重复计算）
          </span>
        </div>

        <template v-if="data">
          <ul v-if="data.notices.length" class="notices">
            <li v-for="(n, i) in data.notices" :key="i">{{ n }}</li>
          </ul>

          <div class="figures">
            <div><span class="big-num">{{ data.memberCount }}</span><span class="muted small">名学生</span></div>
            <div><span class="big-num">{{ data.activeStudentCount }}</span><span class="muted small">名本期有记录</span></div>
            <div><span class="big-num">{{ data.wrongTotal }}</span><span class="muted small">道新错题</span></div>
            <div>
              <span class="big-num">{{ data.correctRate == null ? '—' : Math.round(data.correctRate) + '%' }}</span>
              <span class="muted small">作答正确率（{{ data.answeredTotal }} 次）</span>
            </div>
          </div>

          <div v-if="data.suggestions.length" class="suggest sheet">
            <h2 class="section-title">提升建议</h2>
            <ol>
              <li v-for="(s, i) in data.suggestions" :key="i">{{ s }}</li>
            </ol>
          </div>

          <div class="two-col">
            <section>
              <h2 class="section-title">
                薄弱知识点
                <el-button v-if="data.weakPoints.length" class="more no-print" link type="primary" @click="compose">用这些知识点组卷</el-button>
              </h2>
              <ResponsiveTable :rows="data.weakPoints" empty-text="这个周期没有需要重点巩固的薄弱知识点。">
                <el-table-column prop="kpName" label="知识点" min-width="110" />
                <el-table-column label="弱项学生" width="84" align="right">
                  <template #default="{ row }"><span class="num">{{ row.weakStudentCount }} / {{ row.wrongStudentCount }}</span></template>
                </el-table-column>
                <el-table-column label="累计错" width="70" align="right">
                  <template #default="{ row }"><span class="num">{{ row.errorCount }}</span></template>
                </el-table-column>
                <el-table-column label="平均掌握度" width="96" align="right">
                  <template #default="{ row }"><span class="num" :class="{ red: row.avgMastery < 0.4 }">{{ mastery(row.avgMastery) }}</span></template>
                </el-table-column>
                <template #card="{ row }">
                  <div class="spread">
                    <span class="card-title">{{ row.kpName }}</span>
                    <span class="num" :class="{ red: row.avgMastery < 0.4 }">{{ mastery(row.avgMastery) }}</span>
                  </div>
                  <div class="card-row">
                    <span class="k">累计错 {{ row.errorCount }}</span>
                    <span class="v">弱项学生 {{ row.weakStudentCount }} / {{ row.wrongStudentCount }}</span>
                  </div>
                </template>
              </ResponsiveTable>
              <p class="muted small note">“弱项学生 3 / 5”：错过这个知识点的 5 人里，有 3 人已累计错满 3 次。</p>
            </section>

            <section>
              <h2 class="section-title">高频错题</h2>
              <ResponsiveTable :rows="data.frequentWrongs" empty-text="这个周期没有错题。" @row-click="showQuestion">
                <el-table-column label="题干" min-width="160">
                  <template #default="{ row }"><span class="cell-stem">{{ row.stem }}</span></template>
                </el-table-column>
                <el-table-column label="题型" width="60">
                  <template #default="{ row }">{{ TYPE_LABEL[row.questionType] || '—' }}</template>
                </el-table-column>
                <el-table-column label="做错" width="64" align="right">
                  <template #default="{ row }"><span class="num">{{ row.studentCount }} 人</span></template>
                </el-table-column>
                <template #card="{ row }">
                  <button class="card-tap" type="button" @click="showQuestion(row)">
                    <span class="card-title">{{ row.stem }}</span>
                    <span class="card-row">
                      <span class="k">{{ TYPE_LABEL[row.questionType] || '—' }}</span>
                      <span class="v">{{ row.studentCount }} 人做错</span>
                    </span>
                  </button>
                </template>
              </ResponsiveTable>
              <p class="muted small note">点一行，在“班级错题”里看是哪些学生做错的。拍照录入、没有对应原题的错题不在此统计。</p>
            </section>
          </div>
        </template>
      </section>

      <ClassWrongTable v-else :clazz-id="clazzId" :subject-id="clazz.subjectId" :members="members"
        :question-id="questionFilter" @clear-question="questionFilter = null" />
      </Transition>
    </template>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 16px;
}

.title-line {
  display: flex;
  align-items: center;
  gap: 16px;
}

.page-head h1 {
  font-size: 24px;
  white-space: nowrap;
}

.class-pick {
  width: 180px;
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

/* 提示：细框纸条，不用彩色告警块 */
.notices {
  margin: 0 0 14px;
  padding: 10px 14px 10px 30px;
  border: 1px dashed var(--rule-strong);
  border-radius: var(--radius);
  color: var(--ink-2);
  font-size: 14px;
}

.figures {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  margin-bottom: 16px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.figures > div {
  display: flex;
  flex-direction: column;
  padding: 12px 16px;
}

.figures > div + div {
  border-left: 1px solid var(--rule);
}

.suggest {
  margin-bottom: 18px;
}

.suggest ol {
  margin: 0;
  padding-left: 22px;
  list-style: decimal;
  line-height: 1.8;
}

.suggest li::marker {
  color: var(--ink-3);
}

.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 20px;
}

.cell-stem {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.note {
  margin: 8px 0 0;
}

.red {
  color: var(--red);
}

@media (max-width: 1000px) {
  .two-col {
    grid-template-columns: 1fr;
  }

  .figures {
    grid-template-columns: repeat(2, 1fr);
  }

  .figures > div:nth-child(3) {
    border-left: 0;
  }

  .figures > div:nth-child(n + 3) {
    border-top: 1px solid var(--rule);
  }
}

.tools {
  display: flex;
  gap: 8px;
}

.print-only {
  display: none;
}

/* 打印 / 另存为 PDF：只留学情内容，去掉侧栏和操作按钮 */
@media print {
  .no-print,
  :global(.console > .side) {
    display: none !important;
  }

  :global(.console) {
    display: block !important;
  }

  .print-only {
    display: block;
  }

  .print-title {
    margin: 0 0 10px;
    font-size: 20px;
  }

  .page-head h1,
  .class-pick {
    display: none;
  }

  .two-col {
    display: block !important;
  }

  @page {
    size: A4;
    margin: 14mm 12mm;
  }
}
</style>
