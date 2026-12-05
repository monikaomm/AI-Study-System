<script setup>
/**
 * 教师端 · 考试成绩：建考试 → 表格录分 → 自动统计与排名。
 *
 * 数据是老师手工录入的考试分数，和做题记录（错题、练习）互补：
 * 做题看过程，考试看结果。预警只看两条：不及格、比同科目上一场掉 10 分以上。
 */
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import { useCatalogStore } from '@/stores/catalog'

const catalog = useCatalogStore()
const classes = ref([])
const clazzId = ref(null)
const subjectFilter = ref(null)
const exams = ref([])
const current = ref(null)
const sheet = ref(null)
const stats = ref(null)
const scores = reactive({})
const loading = ref(false)
const saving = ref(false)
const dialog = reactive({ open: false, name: '', examDate: '', fullScore: 100, subjectId: null })

const clazz = computed(() => classes.value.find((c) => c.id === clazzId.value))
const enteredCount = computed(() => Object.values(scores).filter((v) => v !== '' && v !== null).length)

async function loadClasses() {
  classes.value = await http.get('/teacher/classes')
  if (classes.value.length && !clazzId.value) clazzId.value = classes.value[0].id
}

async function loadExams() {
  if (!clazzId.value) return
  loading.value = true
  try {
    exams.value = await http.get(`/teacher/classes/${clazzId.value}/exams`, {
      subjectId: subjectFilter.value || undefined,
    })
    if (exams.value.length && !exams.value.some((e) => e.id === current.value?.id)) {
      await openExam(exams.value[0])
    } else if (!exams.value.length) {
      current.value = null
      sheet.value = null
      stats.value = null
    }
  } finally {
    loading.value = false
  }
}

async function openExam(exam) {
  current.value = exam
  await loadSheet()
  await loadStats()
}

async function loadSheet() {
  if (!current.value) return
  const r = await http.get(`/teacher/classes/${clazzId.value}/exams/${current.value.id}/scores`)
  sheet.value = r
  Object.keys(scores).forEach((k) => delete scores[k])
  r.rows.forEach((row) => {
    scores[row.studentId] = row.score === null ? '' : String(row.score)
  })
}

async function loadStats() {
  if (!current.value) return
  stats.value = await http.get(`/teacher/classes/${clazzId.value}/exams/${current.value.id}/stats`)
}

function openCreate() {
  dialog.name = ''
  dialog.examDate = new Date().toISOString().slice(0, 10)
  dialog.fullScore = 100
  dialog.subjectId = clazz.value?.subjectId || catalog.subjects[0]?.id || null
  dialog.open = true
}

async function createExam() {
  if (!dialog.name.trim()) {
    ElMessage.warning('请填写考试名称')
    return
  }
  try {
    const created = await http.post(`/teacher/classes/${clazzId.value}/exams`, {
      name: dialog.name.trim(),
      examDate: dialog.examDate,
      fullScore: dialog.fullScore,
      subjectId: dialog.subjectId,
    })
    dialog.open = false
    ElMessage.success('已新建考试')
    exams.value = [created, ...exams.value]
    await openExam(created)
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function saveScores() {
  if (!current.value) return
  const full = current.value.fullScore
  const rows = []
  for (const [studentId, raw] of Object.entries(scores)) {
    if (raw === '' || raw === null) continue
    const value = Number(raw)
    if (Number.isNaN(value) || value < 0 || value > full) {
      ElMessage.error(`分数需在 0~${full} 之间`)
      return
    }
    rows.push({ studentId: Number(studentId), score: value })
  }
  saving.value = true
  try {
    sheet.value = await http.put(`/teacher/classes/${clazzId.value}/exams/${current.value.id}/scores`, {
      scores: rows,
    })
    await loadExams()
    await loadStats()
    ElMessage.success(`已保存 ${rows.length} 条成绩`)
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    saving.value = false
  }
}

async function removeExam(exam) {
  try {
    await ElMessageBox.confirm(`删除「${exam.name}」？已录入的分数会一起隐藏。`, '确认删除', { type: 'warning' })
  } catch {
    return
  }
  await http.del(`/teacher/classes/${clazzId.value}/exams/${exam.id}`)
  ElMessage.success('已删除')
  current.value = null
  await loadExams()
}

function bandWidth(count) {
  const total = stats.value?.entered || 0
  return total ? `${Math.round((count / total) * 100)}%` : '0%'
}

watch(clazzId, async () => {
  current.value = null
  await loadExams()
})

watch(subjectFilter, loadExams)

onMounted(async () => {
  await catalog.loadSubjects()
  await loadClasses()
  await loadExams()
})
</script>

<template>
  <div class="page exams">
    <header class="page-head">
      <div>
        <h1 class="serif">考试成绩</h1>
        <p class="muted small">录入考试分数，自动算平均分、分段分布与排名，并标出不及格和下滑的学生</p>
      </div>
      <div class="head-actions">
        <el-select v-if="classes.length" v-model="clazzId" class="clazz-pick" placeholder="选择班级">
          <el-option v-for="c in classes" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
        <el-select v-model="subjectFilter" class="subject-pick" placeholder="全部科目" clearable>
          <el-option v-for="s in catalog.subjects" :key="s.id" :label="s.name" :value="s.id" />
        </el-select>
        <el-button type="primary" :disabled="!clazzId" @click="openCreate">新建考试</el-button>
      </div>
    </header>

    <p v-if="!classes.length" class="muted">还没有班级，先去「班级」建一个。</p>

    <template v-else>
      <section class="exam-list">
        <el-empty v-if="!exams.length" description="还没有考试，点右上角「新建考试」" :image-size="72" />
        <button v-for="e in exams" :key="e.id" class="exam-card" :class="{ on: current?.id === e.id }"
          type="button" @click="openExam(e)">
          <span class="exam-name">{{ e.name }}</span>
          <span class="exam-meta">
            {{ e.subjectName }} · {{ e.examDate }} · 满分 {{ e.fullScore }}
          </span>
          <span class="exam-progress">
            已录 {{ e.entered }}/{{ e.studentCount }}
            <b v-if="e.avg !== null">平均 {{ e.avg }}</b>
          </span>
          <span class="exam-del" @click.stop="removeExam(e)">删除</span>
        </button>
      </section>

      <template v-if="current && sheet">
        <section class="stats" v-if="stats">
          <div class="stat-grid">
            <div class="stat"><span class="k">已录</span><b>{{ stats.entered }}/{{ stats.total }}</b></div>
            <div class="stat"><span class="k">平均分</span><b>{{ stats.avg ?? '—' }}</b></div>
            <div class="stat"><span class="k">中位数</span><b>{{ stats.median ?? '—' }}</b></div>
            <div class="stat"><span class="k">最高 / 最低</span><b>{{ stats.max ?? '—' }} / {{ stats.min ?? '—' }}</b></div>
            <div class="stat"><span class="k">及格率</span><b>{{ stats.passRate ?? '—' }}%</b></div>
            <div class="stat"><span class="k">优秀率</span><b>{{ stats.excellentRate ?? '—' }}%</b></div>
            <div class="stat warn" v-if="stats.warningCount"><span class="k">需关注</span><b>{{ stats.warningCount }} 人</b></div>
          </div>

          <div class="bands">
            <div v-for="b in stats.bands" :key="b.label" class="band">
              <span class="band-label">{{ b.label }}</span>
              <span class="band-bar"><i :style="{ width: bandWidth(b.count) }" /></span>
              <span class="band-count">{{ b.count }}</span>
            </div>
          </div>
        </section>

        <section class="entry">
          <div class="entry-head">
            <h2 class="section-title">录入成绩（满分 {{ current.fullScore }}）</h2>
            <span class="muted small">已填 {{ enteredCount }} 人 · 空着表示缺考</span>
            <el-button type="primary" :loading="saving" @click="saveScores">保存成绩</el-button>
          </div>
          <div class="entry-grid">
            <label v-for="row in sheet.rows" :key="row.studentId" class="entry-row">
              <span class="who">
                <b>{{ row.name }}</b>
                <span v-if="row.studentNo" class="muted small">{{ row.studentNo }}</span>
              </span>
              <el-input-number v-model="scores[row.studentId]" :min="0" :max="current.fullScore" :step="1"
                :precision="1" controls-position="right" size="small" placeholder="—" />
            </label>
          </div>
        </section>

        <section v-if="stats && stats.ranking.length" class="ranking">
          <h2 class="section-title">排名与预警</h2>
          <table class="rank-table">
            <thead>
              <tr><th>名次</th><th>学生</th><th>分数</th><th>百分制</th><th>备注</th></tr>
            </thead>
            <tbody>
              <tr v-for="r in stats.ranking" :key="r.studentId" :class="{ risky: r.warning }">
                <td class="num">{{ r.rank }}</td>
                <td>{{ r.name }}</td>
                <td class="num">{{ r.score }}</td>
                <td class="num">{{ r.percent }}</td>
                <td><span v-if="r.warning" class="warn-tag">{{ r.warning }}</span></td>
              </tr>
            </tbody>
          </table>
        </section>
      </template>
    </template>

    <el-dialog v-model="dialog.open" title="新建考试" width="380px">
      <el-form label-width="72px">
        <el-form-item label="名称">
          <el-input v-model="dialog.name" maxlength="64" placeholder="如：期中考试" />
        </el-form-item>
        <el-form-item label="科目">
          <el-select v-model="dialog.subjectId" style="width: 100%">
            <el-option v-for="s in catalog.subjects" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="日期">
          <el-date-picker v-model="dialog.examDate" type="date" value-format="YYYY-MM-DD" style="width: 100%" />
        </el-form-item>
        <el-form-item label="满分">
          <el-input-number v-model="dialog.fullScore" :min="1" :max="300" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog.open = false">取消</el-button>
        <el-button type="primary" @click="createExam">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.exams {
  max-width: 980px;
}

.head-actions {
  display: flex;
  gap: 10px;
  align-items: center;
  flex-wrap: wrap;
}

.clazz-pick {
  width: 150px;
}

.subject-pick {
  width: 120px;
}

.exam-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(210px, 1fr));
  gap: 10px;
  margin: 14px 0 18px;
}

.exam-card {
  position: relative;
  display: grid;
  gap: 4px;
  padding: 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
  text-align: left;
  cursor: pointer;
  font: inherit;
  color: var(--ink);
  transition: border-color 0.15s, background-color 0.15s;
}

.exam-card:hover {
  border-color: var(--ink-3);
}

.exam-card.on {
  border-color: var(--ink);
  background: var(--paper-sunk);
}

.exam-name {
  font-size: 14px;
  font-weight: 600;
}

.exam-meta {
  font-size: 12px;
  color: var(--ink-3);
}

.exam-progress {
  font-size: 12px;
  color: var(--ink-2);
}

.exam-progress b {
  margin-left: 6px;
  color: var(--accent);
}

.exam-del {
  position: absolute;
  top: 8px;
  right: 8px;
  font-size: 12px;
  color: var(--ink-3);
  opacity: 0;
  transition: opacity 0.15s;
}

.exam-card:hover .exam-del {
  opacity: 1;
}

.exam-del:hover {
  color: var(--red);
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(120px, 1fr));
  gap: 8px;
  margin-bottom: 12px;
}

.stat {
  display: grid;
  gap: 2px;
  padding: 10px 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.stat .k {
  font-size: 12px;
  color: var(--ink-3);
}

.stat b {
  font-size: 18px;
  font-weight: 600;
}

.stat.warn b {
  color: var(--red);
}

.bands {
  display: grid;
  gap: 6px;
  margin-bottom: 18px;
}

.band {
  display: grid;
  grid-template-columns: 96px 1fr 32px;
  align-items: center;
  gap: 10px;
  font-size: 12px;
  color: var(--ink-2);
}

.band-bar {
  height: 8px;
  border-radius: 2px;
  background: var(--paper-sunk);
  overflow: hidden;
}

.band-bar i {
  display: block;
  height: 100%;
  background: var(--accent);
  transition: width 0.3s var(--ease);
}

.entry-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 10px;
}

.entry-head .el-button {
  margin-left: auto;
}

.entry-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 8px;
}

.entry-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.entry-row .who {
  display: grid;
  flex: 1;
  min-width: 0;
}

.entry-row b {
  font-size: 13px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.entry-row :deep(.el-input-number) {
  width: 100px;
}

.rank-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 13px;
}

.rank-table th,
.rank-table td {
  padding: 7px 10px;
  border-bottom: 1px solid var(--rule);
  text-align: left;
}

.rank-table th {
  font-size: 12px;
  font-weight: 500;
  color: var(--ink-3);
}

.rank-table .num {
  font-variant-numeric: tabular-nums;
}

.rank-table tr.risky td {
  background: var(--red-wash);
}

.warn-tag {
  font-size: 12px;
  color: var(--red);
}
</style>
