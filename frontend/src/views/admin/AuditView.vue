<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import ResponsiveTable from '@/components/ResponsiveTable.vue'
import { TYPE_LABEL, monthDayTime } from '@/utils/format'
import { useCatalogStore, kpOptions } from '@/stores/catalog'

// UC-A-02 题源审核：审 question_audit 队列。通过 → 题目 audit_status=2；拒绝 → 0（不可用但保留）
const status = ref('PENDING')
const rows = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const SIZE = 20
const importing = ref(false)
const catalog = useCatalogStore()
const subjectId = ref(null)
const knowledgePoints = ref([])
const publicQuestion = reactive({ kpId: null, type: 'FILL', difficulty: 2, stem: '', answer: '', analysis: '', options: '' })
const importingBusy = ref(false)

async function openImport() {
  try {
    await catalog.loadSubjects()
    subjectId.value = catalog.subjects[0]?.id ?? null
    await changeSubject()
    importing.value = true
  } catch (e) { ElMessage.error(e.message) }
}

async function changeSubject() {
  publicQuestion.kpId = null
  knowledgePoints.value = kpOptions(await catalog.loadKps(subjectId.value))
}

async function importPublic() {
  if (!publicQuestion.kpId || !publicQuestion.stem.trim() || !publicQuestion.answer.trim()) return ElMessage.warning('请填写知识点、题干和答案')
  const input = { ...publicQuestion, options: publicQuestion.options.split('\n').map(s => s.trim()).filter(Boolean) }
  importingBusy.value = true
  try {
    await http.post('/admin/public-questions', input)
    ElMessage.success('已核验并加入公共题库')
    importing.value = false
    Object.assign(publicQuestion, { stem: '', answer: '', analysis: '', options: '' })
    await load()
  } catch (e) { ElMessage.error(e.message) }
  finally { importingBusy.value = false }
}

const STATUS_OPTIONS = [
  { value: 'PENDING', label: '待审核' },
  { value: 'APPROVED', label: '已通过' },
  { value: 'REJECTED', label: '已拒绝' },
]

const statusLabel = { PENDING: '待审核', APPROVED: '已通过', REJECTED: '已拒绝' }

async function load() {
  loading.value = true
  try {
    const r = await http.get('/admin/question-audits', { status: status.value || undefined, page: page.value, size: SIZE })
    rows.value = r.records
    total.value = r.total
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

function reload() {
  page.value = 1
  load()
}

watch(status, reload)
watch(page, load)
onMounted(load)

// 拒绝必须写意见；通过时意见可选
const rejectOpen = ref(false)
const rejecting = ref(null)
const opinion = ref('')
const saving = ref(false)

function askReject(row) {
  rejecting.value = row
  opinion.value = ''
  rejectOpen.value = true
}

async function confirmReject() {
  const text = opinion.value.trim()
  if (!text) {
    ElMessage.warning('请填写拒绝原因')
    return
  }
  saving.value = true
  try {
    await http.post(`/admin/question-audits/${rejecting.value.id}/review`, { approve: false, opinion: text })
    ElMessage.success('已拒绝')
    rejectOpen.value = false
    load()
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    saving.value = false
  }
}

async function approve(row) {
  try {
    await ElMessageBox.confirm('通过后这道题会标记为审核通过，仍可用于组卷。', '确认通过？', {
      confirmButtonText: '通过',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    await http.post(`/admin/question-audits/${row.id}/review`, { approve: true })
    ElMessage.success('已通过')
    load()
  } catch (e) {
    ElMessage.error(e.code === 'ALREADY_REVIEWED' ? '这道题已经被审核过了' : e.message)
  }
}
</script>

<template>
  <div class="page">
    <header class="page-head">
      <h1 class="serif">题源审核</h1>
      <span class="muted small">共 {{ total }} 条</span>
    </header>

    <div class="filters">
      <el-select v-model="status" class="w140">
        <el-option v-for="o in STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
      </el-select>
      <button class="link-btn small" type="button" @click="load">刷新</button>
      <el-button @click="openImport">录入公共题源</el-button>
    </div>

    <el-dialog v-model="importing" title="录入公共题源" width="min(620px, 94vw)">
      <p class="small muted">请核验题目来源和答案，录入后即可供师生使用。</p>
      <el-form label-position="top">
        <el-form-item label="科目"><el-select v-model="subjectId" @change="changeSubject"><el-option v-for="s in catalog.subjects" :key="s.id" :value="s.id" :label="s.name" /></el-select></el-form-item>
        <el-form-item label="知识点"><el-select v-model="publicQuestion.kpId" filterable><el-option v-for="k in knowledgePoints" :key="k.id" :value="k.id" :label="k.label" /></el-select></el-form-item>
        <el-form-item label="题型"><el-select v-model="publicQuestion.type"><el-option v-for="(label, type) in TYPE_LABEL" :key="type" :value="type" :label="label" /></el-select></el-form-item>
        <el-form-item label="难度（1~5）"><el-input-number v-model="publicQuestion.difficulty" :min="1" :max="5" /></el-form-item>
        <el-form-item label="题干"><el-input v-model="publicQuestion.stem" type="textarea" :rows="3" maxlength="2000" /></el-form-item>
        <el-form-item v-if="['CHOICE', 'MULTI'].includes(publicQuestion.type)" label="选项（每行一个，按顺序对应 A、B、C…）"><el-input v-model="publicQuestion.options" type="textarea" :rows="4" /></el-form-item>
        <el-form-item label="答案（选择题填写字母）"><el-input v-model="publicQuestion.answer" maxlength="500" /></el-form-item>
        <el-form-item label="解析"><el-input v-model="publicQuestion.analysis" type="textarea" :rows="3" maxlength="2000" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="importing = false">取消</el-button><el-button type="primary" :loading="importingBusy" @click="importPublic">核验并录入</el-button></template>
    </el-dialog>
    <ResponsiveTable :rows="rows" :loading="loading" class="table" empty-text="没有需要处理的题目">
      <el-table-column prop="questionId" label="题号" width="80" />
      <el-table-column label="题干" min-width="280">
        <template #default="{ row }">
          <span class="stem">{{ row.stem || '（题目已删除）' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="题型" width="80">
        <template #default="{ row }">{{ TYPE_LABEL[row.type] || row.type || '—' }}</template>
      </el-table-column>
      <el-table-column prop="submitterName" label="提交人" width="100" />
      <el-table-column label="提交时间" width="140">
        <template #default="{ row }">{{ monthDayTime(row.submitAt) }}</template>
      </el-table-column>
      <el-table-column label="状态" width="100">
        <template #default="{ row }">
          <span class="tag" :class="{ 'tag--accent': row.status === 'PENDING', 'tag--red': row.status === 'REJECTED' }">
            {{ statusLabel[row.status] || row.status }}
          </span>
        </template>
      </el-table-column>
      <el-table-column label="意见" min-width="150">
        <template #default="{ row }">{{ row.opinion || '—' }}</template>
      </el-table-column>
      <el-table-column label="操作" width="150" fixed="right">
        <template #default="{ row }">
          <template v-if="row.status === 'PENDING'">
            <el-button link type="primary" @click="approve(row)">通过</el-button>
            <el-button link type="danger" @click="askReject(row)">拒绝</el-button>
          </template>
          <span v-else class="muted small">已处理</span>
        </template>
      </el-table-column>
      <template #card="{ row }">
        <div class="spread">
          <span class="card-title">题号 {{ row.questionId }}</span>
          <span class="tag">{{ statusLabel[row.status] || row.status }}</span>
        </div>
        <p class="card-body">{{ row.stem }}</p>
        <div class="card-row">
          <span class="k">{{ row.submitterName }} · {{ monthDayTime(row.submitAt) }}</span>
          <span class="v">{{ TYPE_LABEL[row.type] || row.type }}</span>
        </div>
        <div class="card-row" v-if="row.opinion">
          <span class="k">意见</span><span class="v">{{ row.opinion }}</span>
        </div>
        <div class="card-actions">
          <template v-if="row.status === 'PENDING'">
            <button class="link-btn" type="button" @click="approve(row)">通过</button>
            <button class="link-btn" type="button" @click="askReject(row)">拒绝</button>
          </template>
          <span v-else class="muted small">已处理</span>
        </div>
      </template>
    </ResponsiveTable>

    <el-pagination
      v-if="total > SIZE"
      v-model:current-page="page"
      :page-size="SIZE"
      :total="total"
      layout="prev, pager, next"
      class="pager"
    />

    <el-dialog v-model="rejectOpen" title="拒绝这道题" width="460px">
      <p class="muted small dialog-hint">
        题号 {{ rejecting?.questionId }}：{{ rejecting?.stem }}
      </p>
      <el-input v-model="opinion" type="textarea" :rows="3" maxlength="255" show-word-limit placeholder="请写明原因，例如：题干有歧义 / 答案错误" />
      <template #footer>
        <el-button @click="rejectOpen = false">取消</el-button>
        <el-button type="danger" :loading="saving" @click="confirmReject">确认拒绝</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 16px;
}

.page-head h1 {
  margin: 0;
  font-size: 26px;
}

.filters {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.w140 {
  width: 140px;
}

.table {
  width: 100%;
}

.stem {
  display: -webkit-box;
  overflow: hidden;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.pager {
  justify-content: flex-end;
  margin-top: 14px;
}

.dialog-hint {
  margin: 0 0 10px;
  line-height: 1.6;
  word-break: break-all;
}
</style>
