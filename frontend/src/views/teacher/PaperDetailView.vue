<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import AuthImage from '@/components/AuthImage.vue'
import { withConfirm } from '@/utils/confirm'
import { TYPE_LABEL, monthDayTime, today } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const id = computed(() => route.params.id)

const paper = ref(null)
const loadError = ref('')
const tab = ref('questions')
const addId = ref(null)
const busy = ref(false)

// 布置
const members = ref([])
const layers = reactive({}) // studentId → '' | BASIC | PLUS | CHALLENGE
const autoLayered = ref(false)
const deadline = ref('')
const publishMsg = ref('')
const assigned = ref(new Set())

// 提交 / 批阅 / 讲评
const submissions = ref(null)
const queue = ref([])
const scores = reactive({})
const review = ref(null)

const LAYERS = [
  { k: 'BASIC', label: '基础' },
  { k: 'PLUS', label: '提升' },
  { k: 'CHALLENGE', label: '挑战' },
]
const STATUS_TYPE = { 0: 'info', 1: 'success', 2: 'warning' }
const isDraft = computed(() => paper.value?.status === 0)

async function load() {
  const p = await http.get(`/teacher/papers/${id.value}`)
  const s = window.history.state || {}
  if (!p.notice && s.notice) p.notice = s.notice
  if (p.kpCoverage == null && s.kpCoverage != null) {
    p.notice = [p.notice, `知识点覆盖率 ${Math.round(s.kpCoverage * 100)}%`].filter(Boolean).join('；')
  }
  paper.value = p
  if (!isDraft.value) await loadProgress()
}

async function loadProgress() {
  const [s, q, r] = await Promise.all([
    http.get(`/teacher/papers/${id.value}/submissions`),
    http.get(`/teacher/papers/${id.value}/grading`),
    http.get(`/teacher/papers/${id.value}/review`),
  ])
  submissions.value = s
  queue.value = q
  review.value = r
  assigned.value = new Set(s.items.map((x) => x.studentId))
  q.forEach((x) => (scores[x.answerId] = x.score ?? null))
}

/** 编辑草稿：带版本号；版本冲突时提示并刷新 */
async function edit(call, okText) {
  busy.value = true
  try {
    paper.value = await call(paper.value.version)
    if (okText) ElMessage.success(okText)
  } catch (e) {
    if (e.code === 'VERSION_CONFLICT') {
      ElMessage.warning('试卷刚被修改过，已刷新到最新内容，请再操作一次')
      await load()
    } else {
      ElMessage.error(e.message)
    }
  } finally {
    busy.value = false
  }
}

const replaceQ = (q) => edit((v) => http.post(`/teacher/papers/${id.value}/questions/${q.questionId}/replace`, { version: v }), '已换成同知识点的另一题')
const removeQ = (q) => edit((v) => http.del(`/teacher/papers/${id.value}/questions/${q.questionId}`, { version: v }))
const addQ = () => addId.value && edit((v) => http.post(`/teacher/papers/${id.value}/questions`, { questionId: addId.value, version: v }), '已加入')

async function rename() {
  let title
  try {
    ;({ value: title } = await ElMessageBox.prompt('试卷标题', '修改标题', {
      inputValue: paper.value.title, confirmButtonText: '保存', cancelButtonText: '取消',
      inputValidator: (v) => (v && v.trim().length > 0 && v.length <= 64) || '1~64 个字符',
    }))
  } catch {
    return
  }
  edit((v) => http.put(`/teacher/papers/${id.value}`, { title, version: v }))
}

async function copy() {
  try {
    const p = await http.post(`/teacher/papers/${id.value}/copy`)
    ElMessage.success('已复制为新草稿')
    router.push(`/teacher/papers/${p.id}`)
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function withdraw() {
  try {
    const r = await withConfirm((confirm) => http.post(`/teacher/papers/${id.value}/withdraw`, undefined, { confirm }),
      ['CONFIRM_REQUIRED'], { title: '撤回作业', confirmText: '撤回', danger: true })
    if (r === undefined) return
    ElMessage.success('已撤回，已提交的作答保留')
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  }
}

// ---------------- 布置

async function openAssign() {
  tab.value = 'assign'
  if (!members.value.length) {
    try {
      members.value = await http.get(`/teacher/classes/${paper.value.clazzId}/members`)
      members.value.forEach((m) => (layers[m.studentId] ??= 'BASIC'))
    } catch (e) {
      ElMessage.error(e.message)
    }
  }
  if (!deadline.value) {
    const d = new Date(today().iso + 'T00:00:00')
    d.setDate(d.getDate() + 2)
    deadline.value = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}T20:00:00`
  }
}

async function suggest() {
  try {
    const s = await http.get(`/teacher/papers/${id.value}/layer-suggestion`)
    for (const [layer, list] of Object.entries(s.layers)) list.forEach((x) => (layers[x.studentId] = layer))
    autoLayered.value = true
    ElMessage.info(s.rule)
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function setAll(layer) {
  members.value.forEach((m) => (layers[m.studentId] = layer))
  autoLayered.value = false
}

async function publish() {
  publishMsg.value = ''
  const body = Object.fromEntries(LAYERS.map((l) => [l.k, members.value.filter((m) => layers[m.studentId] === l.k).map((m) => m.studentId)]))
  try {
    const r = await withConfirm((confirm) => http.post(`/teacher/papers/${id.value}/publish`, {
      deadline: deadline.value, layers: body, autoLayered: autoLayered.value, confirmEmptyLayers: confirm,
    }), ['EMPTY_LAYER_CONFIRM'], { title: '有的层没有学生', confirmText: '跳过空层，发布' })
    if (r === undefined) return
    publishMsg.value = r.message
    ElMessage.success('已发布，学生和家长会收到通知')
    await load()
  } catch (e) {
    publishMsg.value = e.message
  }
}

// ---------------- 批阅

async function grade(item) {
  try {
    const r = await http.post(`/teacher/answers/${item.answerId}/grade`, { score: scores[item.answerId] })
    Object.assign(item, r)
    ElMessage.success('已保存')
    await loadProgress()
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function pct(v) {
  return v == null ? '—' : Math.round(v) + '%'
}

watch(tab, (t) => {
  if (t === 'assign') openAssign()
})

onMounted(async () => {
  try {
    await load()
  } catch (e) {
    loadError.value = e.message
  }
})
</script>

<template>
  <div v-if="paper">
    <router-link to="/teacher/papers" class="small back">← 试卷与作业</router-link>
    <header class="head">
      <div>
        <h1 class="serif">
          {{ paper.title }}
          <el-button v-if="isDraft" link type="primary" @click="rename">改标题</el-button>
        </h1>
        <p class="muted small">
          {{ paper.className }} · {{ paper.questionCount }} 题 · 总分 {{ paper.totalScore }}
          <template v-if="paper.deadline"> · {{ monthDayTime(paper.deadline) }} 截止</template>
          <template v-if="paper.status !== 0"> · 已交 {{ paper.submitCount }} / {{ paper.studentTotal }}</template>
        </p>
      </div>
      <div class="ops">
        <el-tag :type="STATUS_TYPE[paper.status]" disable-transitions>{{ paper.statusText }}</el-tag>
        <el-button v-if="paper.status !== 1" type="primary" @click="openAssign">{{ paper.status === 0 ? '布置给学生' : '重新发布' }}</el-button>
        <el-button v-if="paper.status === 1" @click="openAssign">追加学生</el-button>
        <el-button v-if="paper.status === 1" @click="withdraw">撤回</el-button>
        <el-button @click="copy">复制为新草稿</el-button>
      </div>
    </header>
    <p v-if="paper.notice" class="notice small">{{ paper.notice }}</p>
    <p v-if="!isDraft" class="muted small">已发布过的试卷内容不能再改；要改题请“复制为新草稿”。</p>

    <el-tabs v-model="tab">
      <el-tab-pane label="题目" name="questions">
        <ol class="qs">
          <li v-for="q in paper.questions" :key="q.questionId" class="q">
            <div class="q-head">
              <span class="serif no">{{ q.seq }}.</span>
              <span class="tag">{{ TYPE_LABEL[q.type] }}</span>
              <span class="tag">难度 {{ q.difficulty }}</span>
              <span class="tag">{{ q.kpName || '未标知识点' }}</span>
              <span v-if="q.source === 'CLASS'" class="tag tag--accent">班级题</span>
              <span class="muted small pts">{{ q.score }} 分 · 题号 {{ q.questionId }}</span>
            </div>
            <p class="stem">{{ q.stem }}</p>
            <AuthImage v-if="q.imageUrl" :src="q.imageUrl" :alt="`第 ${q.seq} 题题图`" class="question-image" />
            <ul v-if="q.options?.length" class="opts">
              <li v-for="(o, i) in q.options" :key="i">{{ o }}</li>
            </ul>
            <p class="small"><span class="muted">答案</span> <span class="correct">{{ q.answer }}</span></p>
            <p v-if="q.analysis" class="small muted">{{ q.analysis }}</p>
            <div v-if="isDraft" class="q-ops">
              <el-button size="small" :disabled="busy" @click="replaceQ(q)">换一题</el-button>
              <el-button size="small" :disabled="busy || paper.questions.length <= 1" @click="removeQ(q)">删除</el-button>
            </div>
          </li>
        </ol>
        <div v-if="isDraft" class="add">
          <span class="muted small">按题号加题</span>
          <el-input-number v-model="addId" :min="1" :controls="false" placeholder="题号" />
          <el-button :disabled="busy || !addId" @click="addQ">加入</el-button>
        </div>
      </el-tab-pane>

      <el-tab-pane label="布置" name="assign">
        <div class="assign">
          <div class="assign-bar">
            <span class="muted small">截止时间（精确到分钟）</span>
            <el-date-picker v-model="deadline" type="datetime" format="YYYY-MM-DD HH:mm" value-format="YYYY-MM-DDTHH:mm:00" :clearable="false" />
            <el-button @click="suggest">按学情建议分层</el-button>
            <span class="muted small">全部设为</span>
            <el-button v-for="l in LAYERS" :key="l.k" link type="primary" @click="setAll(l.k)">{{ l.label }}</el-button>
          </div>
          <el-table :data="members" empty-text="班级还没有学生，不能布置作业。">
            <el-table-column label="学生" min-width="140">
              <template #default="{ row }">
                {{ row.realName || row.nickname }}
                <span v-if="assigned.has(row.studentId)" class="tag">已布置</span>
              </template>
            </el-table-column>
            <el-table-column label="分层" min-width="300">
              <template #default="{ row }">
                <el-radio-group v-model="layers[row.studentId]" size="small" @change="autoLayered = false">
                  <el-radio-button v-for="l in LAYERS" :key="l.k" :value="l.k">{{ l.label }}</el-radio-button>
                  <el-radio-button value="">不布置</el-radio-button>
                </el-radio-group>
              </template>
            </el-table-column>
          </el-table>
          <div class="publish">
            <el-button type="primary" @click="publish">发布</el-button>
            <span class="small" :class="publishMsg ? 'muted' : ''">{{ publishMsg || '发布后学生和家长会收到通知；同一学生不会重复布置。' }}</span>
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="submissions" :label="`提交情况（${submissions.submitted}/${submissions.assigned}）`" name="subs">
        <el-table :data="submissions.items">
          <el-table-column prop="name" label="学生" min-width="120" />
          <el-table-column label="分层" width="80">
            <template #default="{ row }">{{ LAYERS.find((l) => l.k === row.layer)?.label || '—' }}</template>
          </el-table-column>
          <el-table-column prop="submitStatusText" label="状态" width="130" />
          <el-table-column label="提交时间" width="140">
            <template #default="{ row }">{{ row.submitAt ? monthDayTime(row.submitAt) : '—' }}</template>
          </el-table-column>
          <el-table-column label="得分" width="80" align="right">
            <template #default="{ row }"><span class="num">{{ row.score ?? '—' }}</span></template>
          </el-table-column>
          <el-table-column label="待批阅" width="80" align="right">
            <template #default="{ row }"><span class="num" :class="{ red: row.pendingCount }">{{ row.pendingCount || '' }}</span></template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane v-if="submissions" :label="`批阅（${queue.filter((x) => x.gradeStatus === 1).length}）`" name="grading" lazy>
        <p v-if="!queue.length" class="empty-note">没有需要批阅的主观题。客观题提交时已经自动判分。</p>
        <article v-for="g in queue" :key="g.answerId" class="grade-card">
          <div class="spread">
            <span><b>{{ g.studentName }}</b> <span class="muted small">第 {{ g.seq }} 题 · 满分 {{ g.fullScore }}</span></span>
            <span class="small" :class="g.gradeStatus === 1 ? 'red' : 'muted'">{{ g.gradeStatus === 1 ? '待批阅' : `已批阅 ${g.score} 分` }}</span>
          </div>
          <p class="stem">{{ g.stem }}</p>
          <AuthImage v-if="g.imageUrl" :src="g.imageUrl" :alt="`第 ${g.seq} 题题图`" class="question-image" />
          <div class="cols">
            <div><p class="muted small">学生作答</p><p class="answer">{{ g.studentAnswer || '（未作答）' }}</p></div>
            <div><p class="muted small">参考答案</p><p class="answer correct">{{ g.referenceAnswer }}</p></div>
          </div>
          <div class="grade-ops">
            <el-input-number v-model="scores[g.answerId]" :min="0" :max="g.fullScore" size="small" />
            <span class="muted small">/ {{ g.fullScore }}</span>
            <el-button size="small" type="primary" :disabled="scores[g.answerId] == null" @click="grade(g)">{{ g.gradeStatus === 1 ? '给分' : '改分' }}</el-button>
          </div>
        </article>
      </el-tab-pane>

      <el-tab-pane v-if="review" label="讲评" name="review" lazy>
        <p class="muted small">按正确率从低到高，先讲错得多的题。已交 {{ review.submitted }} 人。</p>
        <el-table :data="review.items">
          <el-table-column label="题" width="60">
            <template #default="{ row }">{{ row.seq }}</template>
          </el-table-column>
          <el-table-column label="题干" min-width="240">
            <template #default="{ row }">
              <span class="ellipsis">{{ row.stem }}</span>
              <AuthImage v-if="row.imageUrl" :src="row.imageUrl" :alt="`第 ${row.seq} 题题图`" class="question-image" />
            </template>
          </el-table-column>
          <el-table-column label="正确率" width="90" align="right">
            <template #default="{ row }"><span class="num" :class="{ red: row.correctRate != null && row.correctRate < 60 }">{{ pct(row.correctRate) }}</span></template>
          </el-table-column>
          <el-table-column label="高频错误答案" min-width="150">
            <template #default="{ row }">
              <span v-if="row.commonWrongAnswers.length" class="small">
                <span v-for="(a, i) in row.commonWrongAnswers" :key="i"><span class="red-mark">{{ a.answer }}</span>×{{ a.count }}　</span>
              </span>
              <span v-else-if="row.type === 'SUBJECTIVE'" class="muted small">
                {{ row.gradedCount ? `平均 ${row.avgScore} 分` : '未批阅' }}<template v-if="row.pendingCount"> · 待批阅 {{ row.pendingCount }}</template>
              </span>
              <span v-else class="muted small">—</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </div>
  <div v-else-if="loadError" class="load-error">
    <p>{{ loadError }}</p>
    <el-button @click="router.push('/teacher/papers')">返回试卷列表</el-button>
  </div>
</template>

<style scoped>
.back {
  display: inline-block;
  margin-bottom: 10px;
}

.head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.head h1 {
  font-size: 22px;
}

.head p {
  margin: 4px 0 0;
}

.ops {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  max-width: 100%;
}

.ops :deep(.el-button + .el-button) {
  margin-left: 0;
}

.notice {
  padding-left: 8px;
  border-left: 2px solid var(--rule-strong);
  color: var(--ink-2);
}

.qs {
  margin: 0;
  padding: 0;
  list-style: none;
}

.q {
  padding: 14px 16px;
  margin-bottom: 10px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.q-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.no {
  font-size: 17px;
  font-weight: 600;
}

.pts {
  margin-left: auto;
}

.stem {
  margin: 8px 0;
  white-space: pre-wrap;
}

.opts {
  margin: 0 0 6px;
  padding: 0;
  list-style: none;
  color: var(--ink-2);
}

.q p {
  margin: 4px 0;
}

.q-ops {
  margin-top: 8px;
}

.add {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 6px;
}

.assign-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.publish {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 14px;
}

.grade-card {
  padding: 14px 16px;
  margin-bottom: 10px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.cols {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}

.cols p {
  margin: 0 0 4px;
}

.answer {
  white-space: pre-wrap;
}

.grade-ops {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
}

.red {
  color: var(--red);
}

.ellipsis {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
</style>
