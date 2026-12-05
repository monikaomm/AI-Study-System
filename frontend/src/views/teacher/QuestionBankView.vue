<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import AuthImage from '@/components/AuthImage.vue'
import { useCatalogStore, kpOptions } from '@/stores/catalog'
import { withConfirm } from '@/utils/confirm'
import { TYPE_LABEL, monthDayTime } from '@/utils/format'

// UC-T-09 班级专属题库 / UC-T-10 上传题目：本班自建题可改可删，公共题只读
const catalog = useCatalogStore()
const route = useRoute()
const classes = ref([])
const clazzId = ref(null)
const scope = ref('CLASS')
const filters = reactive({ kpId: null, type: null, keyword: '' })
const rows = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const SIZE = 20
const LETTERS = 'ABCDEF'

const clazz = computed(() => classes.value.find((c) => c.id === clazzId.value))
// 未设学科的班级：录入 / 导入时先选科目
const subjectId = ref(null)
const kps = ref([])
const kpChoices = computed(() => kpOptions(kps.value))

async function loadKps() {
  kps.value = subjectId.value ? await catalog.loadKps(subjectId.value) : []
}

async function load() {
  if (!clazzId.value) return
  loading.value = true
  try {
    const r = await http.get(`/teacher/classes/${clazzId.value}/questions`, {
      scope: scope.value, page: page.value, size: SIZE, kpId: filters.kpId, type: filters.type, keyword: filters.keyword.trim(),
      subjectId: scope.value === 'ALL' ? subjectId.value : undefined,
    })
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

watch(clazzId, async () => {
  subjectId.value = clazz.value?.subjectId || catalog.subjects[0]?.id || null
  filters.kpId = null
  await loadKps()
  reload()
})
watch(subjectId, async (v, old) => {
  if (old === undefined || v === clazz.value?.subjectId) return
  filters.kpId = null
  await loadKps()
  reload()
})
watch(scope, reload)
watch(() => [filters.kpId, filters.type], reload)

// ---------------------------------------------------------------- 录入 / 修改

const editOpen = ref(false)
const editing = ref(null) // 正在改的题；null = 新题
const saving = ref(false)
const formError = ref('')
const form = reactive({ kpId: null, type: 'CHOICE', difficulty: 3, stem: '', options: ['', '', '', ''], answer: '', letters: [], analysis: '' })
const isChoice = computed(() => form.type === 'CHOICE' || form.type === 'MULTI')

function openCreate() {
  editing.value = null
  Object.assign(form, { kpId: filters.kpId, type: 'CHOICE', difficulty: 3, stem: '', options: ['', '', '', ''], answer: '', letters: [], analysis: '' })
  formError.value = ''
  editOpen.value = true
}

function openEdit(q) {
  editing.value = q
  const choice = q.type === 'CHOICE' || q.type === 'MULTI'
  Object.assign(form, {
    kpId: q.kpId,
    type: q.type,
    difficulty: q.difficulty,
    stem: q.stem,
    options: choice ? (q.options || []).map((o) => o.replace(/^[A-Z][.．、]\s*/, '')) : ['', '', '', ''],
    answer: choice ? '' : q.answer,
    letters: choice ? q.answer.split('') : [],
    analysis: q.analysis || '',
  })
  formError.value = ''
  editOpen.value = true
}

function addOption() {
  if (form.options.length < 6) form.options.push('')
}

function removeOption(i) {
  form.options.splice(i, 1)
  form.letters = form.letters.filter((l) => LETTERS.indexOf(l) < form.options.length)
}

watch(() => form.type, (t) => {
  if (t === 'CHOICE' && form.letters.length > 1) form.letters = form.letters.slice(0, 1)
})

function payload() {
  return {
    kpId: form.kpId,
    type: form.type,
    difficulty: form.difficulty,
    stem: form.stem,
    options: isChoice.value ? form.options : [],
    answer: isChoice.value ? [...form.letters].sort().join('') : form.answer,
    analysis: form.analysis,
  }
}

/** 前端先查必填（E1），格式细节以后端为准 */
function check() {
  if (!form.kpId) return '请选择知识点'
  if (!form.stem.trim()) return '请填写题干'
  if (isChoice.value) {
    const filled = form.options.filter((o) => o.trim())
    if (filled.length !== form.options.length) return '有空着的选项，填上或删掉'
    if (filled.length < 2) return '选择题至少 2 个选项'
    if (!form.letters.length) return '请勾选正确答案'
    if (form.type === 'MULTI' && form.letters.length < 2) return '多选题至少两个正确选项'
  } else if (!form.answer.trim()) {
    return form.type === 'SUBJECTIVE' ? '请填写参考答案' : '请填写答案'
  }
  return ''
}

async function save() {
  formError.value = check()
  if (formError.value) return
  saving.value = true
  const url = editing.value ? `/teacher/classes/${clazzId.value}/questions/${editing.value.id}` : `/teacher/classes/${clazzId.value}/questions`
  try {
    const saved = await withConfirm(
      (confirmDuplicate) => (editing.value ? http.put(url, { ...payload(), confirmDuplicate }) : http.post(url, { ...payload(), confirmDuplicate })),
      ['DUPLICATE_STEM'],
      { title: '疑似重复', confirmText: editing.value ? '仍要保存' : '仍要新增' },
    )
    if (saved === undefined) return
    editOpen.value = false
    ElMessage.success(editing.value ? '已保存' : '已加入本班题库')
    if (!editing.value && scope.value !== 'CLASS') scope.value = 'CLASS'
    else load()
  } catch (e) {
    formError.value = e.message
  } finally {
    saving.value = false
  }
}

async function remove(q) {
  try {
    await ElMessageBox.confirm(
      q.inUse ? '这道题已组进试卷：原试卷里还能看到，之后不会再被组卷和练习抽到。' : '删除后不会再被组卷和练习抽到。',
      '删除题目', { confirmButtonText: '删除', cancelButtonText: '取消', type: 'warning' })
  } catch {
    return
  }
  try {
    await http.del(`/teacher/classes/${clazzId.value}/questions/${q.id}`)
    ElMessage.success('已删除')
    load()
  } catch (e) {
    ElMessage.error(e.message)
  }
}

// ---------------------------------------------------------------- 批量导入（CSV）

const importOpen = ref(false)
const importFile = ref(null)
const importing = ref(false)
const importError = ref('')
const importRows = ref([])
const fileInput = ref(null)

function openImport() {
  importFile.value = null
  importError.value = ''
  importRows.value = []
  importOpen.value = true
}

function pickFile(e) {
  importFile.value = e.target.files[0] || null
  importError.value = ''
  importRows.value = []
}

/** 模板：表头 + 3 行示例（知识点取本科目真实的名称），带 BOM 让 Excel 认出 UTF-8 */
function downloadTemplate() {
  const names = kps.value.filter((k) => k.parentId).map((k) => k.name)
  const [a = '知识点名称', b = a] = names
  const lines = [
    '题型,知识点,难度,题干,选项A,选项B,选项C,选项D,答案,解析',
    `单选,${a},2,这里写题干（单选）,选项一,选项二,选项三,选项四,A,这里写解析（可不填）`,
    `多选,${b},3,这里写题干（多选，答案写几个字母）,选项一,选项二,选项三,选项四,AC,`,
    `填空,${a},1,这里写题干，空格处用 ____,,,,,标准答案,`,
    `主观,${b},4,这里写题干（主观题由老师批阅）,,,,,参考答案,`,
  ]
  const blob = new Blob(['﻿' + lines.join('\r\n') + '\r\n'], { type: 'text/csv;charset=utf-8' })
  const a2 = document.createElement('a')
  a2.href = URL.createObjectURL(blob)
  a2.download = '题库导入模板.csv'
  document.body.appendChild(a2) // 部分浏览器要求 <a> 在文档里才会触发下载
  a2.click()
  a2.remove()
  setTimeout(() => URL.revokeObjectURL(a2.href), 1000)
}

async function doImport() {
  importError.value = ''
  importRows.value = []
  if (!importFile.value) return (importError.value = '请先选择 CSV 文件')
  importing.value = true
  const send = (confirm) => {
    const fd = new FormData()
    fd.append('file', importFile.value)
    const q = new URLSearchParams()
    if (!clazz.value?.subjectId && subjectId.value) q.set('subjectId', subjectId.value)
    if (confirm) q.set('confirm', 'true')
    return http.upload(`/teacher/classes/${clazzId.value}/questions/import${q.toString() ? '?' + q : ''}`, fd)
  }
  try {
    const r = await withConfirm(send, ['IMPORT_DUPLICATES'], { title: '疑似重复', confirmText: '仍要导入' })
    if (r === undefined) return
    importOpen.value = false
    ElMessage.success(`已导入 ${r.imported} 道题` + (r.duplicateRows.length ? `（其中 ${r.duplicateRows.length} 道与已有题目题干相同）` : ''))
    scope.value === 'CLASS' ? reload() : (scope.value = 'CLASS')
  } catch (e) {
    importError.value = e.message
    if (e.code === 'IMPORT_INVALID' && Array.isArray(e.data)) importRows.value = e.data
  } finally {
    importing.value = false
    if (fileInput.value) fileInput.value.value = ''
    importFile.value = null
  }
}

onMounted(async () => {
  await catalog.loadSubjects()
  classes.value = await http.get('/teacher/classes')
  const requested = classes.value.find((c) => c.id === Number(route.query.clazzId))
  clazzId.value = requested?.id ?? classes.value[0]?.id ?? null
})
</script>

<template>
  <div>
    <header class="page-head">
      <div class="title-line">
        <h1 class="serif">题库</h1>
        <el-select v-if="classes.length" v-model="clazzId" class="class-pick" aria-label="班级">
          <el-option v-for="c in classes" :key="c.id" :label="c.name" :value="c.id" />
        </el-select>
      </div>
      <div v-if="clazz" class="tools">
        <el-button @click="openImport">批量导入</el-button>
        <el-button type="primary" @click="openCreate">录入题目</el-button>
      </div>
    </header>

    <p v-if="!classes.length" class="empty-note">先创建班级，才能建设班级题库。</p>
    <template v-else-if="clazz">
      <div class="bar-line">
        <div v-ink class="seg" role="tablist">
          <button type="button" role="tab" :class="{ on: scope === 'CLASS' }" @click="scope = 'CLASS'">本班自建</button>
          <button type="button" role="tab" :class="{ on: scope === 'ALL' }" @click="scope = 'ALL'">本班可用的全部题</button>
        </div>
        <div class="filters">
          <el-select v-if="!clazz.subjectId" v-model="subjectId" class="f-subject" aria-label="科目">
            <el-option v-for="s in catalog.subjects" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
          <el-select v-model="filters.kpId" placeholder="全部知识点" clearable class="f-kp" aria-label="知识点">
            <el-option v-for="k in kpChoices" :key="k.id" :label="k.name" :value="k.id">{{ k.label }}</el-option>
          </el-select>
          <el-select v-model="filters.type" placeholder="全部题型" clearable class="f-type" aria-label="题型">
            <el-option v-for="(v, k) in TYPE_LABEL" :key="k" :label="v" :value="k" />
          </el-select>
          <el-input v-model="filters.keyword" placeholder="搜题干" clearable class="f-kw" @keyup.enter="reload" @clear="reload" />
        </div>
      </div>
      <p class="muted small hint">
        本班自建题会优先用于组卷，本班学生自主练习也能抽到；新题进入管理员审核队列，待审核期间可用，被拒绝后不再用于抽题。
      </p>

      <el-table v-loading="loading" :data="rows" row-key="id"
        :empty-text="scope === 'CLASS' ? '本班还没有自建题。点右上角“录入题目”或“批量导入”。' : '没有符合条件的题目。'">
        <el-table-column type="expand">
          <template #default="{ row }">
            <div class="detail">
              <p class="stem">{{ row.stem }}</p>
              <AuthImage v-if="row.imageUrl" :src="row.imageUrl" alt="题图" class="question-image" />
              <ul v-if="row.options?.length" class="opts">
                <li v-for="(o, i) in row.options" :key="i" :class="{ correct: row.answer.includes(LETTERS[i]) }">{{ o }}</li>
              </ul>
              <p><span class="muted">{{ row.type === 'SUBJECTIVE' ? '参考答案' : '答案' }}</span>　<span class="correct">{{ row.answer }}</span></p>
              <p v-if="row.analysis"><span class="muted">解析</span>　{{ row.analysis }}</p>
              <p class="muted small">{{ row.subjectName }} · {{ row.chapter }} · 录入于 {{ monthDayTime(row.createTime) }}</p>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="题干" min-width="220">
          <template #default="{ row }">
            <span class="cell-stem">
              <span v-if="row.mine" class="tag tag--accent">本班</span>
              <span v-if="row.imageUrl" class="tag">有题图</span>
              {{ row.stem }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="题型" width="70">
          <template #default="{ row }">{{ TYPE_LABEL[row.type] }}</template>
        </el-table-column>
        <el-table-column prop="kpName" label="知识点" width="110" show-overflow-tooltip />
        <el-table-column label="难度" width="64" align="center">
          <template #default="{ row }"><span class="num">{{ row.difficulty }}</span></template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <span v-if="!row.mine" class="muted small">公共题</span>
            <span v-else class="small">{{ row.auditStatus === 2 ? '已审核' : '未审核' }}<template v-if="row.inUse"> · 已组卷</template></span>
          </template>
        </el-table-column>
        <el-table-column label="" width="112" align="right" fixed="right">
          <template #default="{ row }">
            <template v-if="row.mine">
              <el-button link type="primary" @click="openEdit(row)">修改</el-button>
              <el-button link type="danger" @click="remove(row)">删除</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-if="total > SIZE" v-model:current-page="page" class="pager" layout="total, prev, pager, next"
        :page-size="SIZE" :total="total" @current-change="load" />
    </template>

    <!-- 录入 / 修改 -->
    <el-dialog v-model="editOpen" :title="editing ? '修改题目' : '录入题目'" width="640px" top="6vh">
      <el-form label-position="top" @submit.prevent="save">
        <p v-if="editing?.inUse" class="muted small notice">这道题已组进试卷：只能改知识点、难度和解析。要改题干或答案，请删除后重新录入。</p>
        <div class="grid3">
          <el-form-item label="知识点" required>
            <el-select v-model="form.kpId" placeholder="选择知识点" filterable>
              <el-option v-for="k in kpChoices" :key="k.id" :label="k.name" :value="k.id">{{ k.label }}</el-option>
            </el-select>
          </el-form-item>
          <el-form-item label="题型" required>
            <el-select v-model="form.type" :disabled="editing?.inUse">
              <el-option v-for="(v, k) in TYPE_LABEL" :key="k" :label="v" :value="k" />
            </el-select>
          </el-form-item>
          <el-form-item label="难度（1 最易，5 最难）" required>
            <el-radio-group v-model="form.difficulty" size="small">
              <el-radio-button v-for="d in 5" :key="d" :value="d">{{ d }}</el-radio-button>
            </el-radio-group>
          </el-form-item>
        </div>
        <el-form-item label="题干" required>
          <el-input v-model="form.stem" type="textarea" :autosize="{ minRows: 3, maxRows: 8 }" maxlength="2000" show-word-limit
            :disabled="editing?.inUse" placeholder="填空题的空格用 ____ 表示" />
        </el-form-item>
        <el-form-item v-if="editing?.imageUrl" label="题图">
          <AuthImage :src="editing.imageUrl" alt="题图" class="question-image" />
        </el-form-item>

        <el-form-item v-if="isChoice" :label="form.type === 'CHOICE' ? '选项（勾选唯一正确答案）' : '选项（勾选全部正确答案）'" required>
          <div class="opt-list">
            <div v-for="(o, i) in form.options" :key="i" class="opt-row">
              <el-radio v-if="form.type === 'CHOICE'" :model-value="form.letters[0]" :value="LETTERS[i]" :disabled="editing?.inUse"
                @update:model-value="form.letters = [LETTERS[i]]">{{ LETTERS[i] }}</el-radio>
              <el-checkbox-group v-else v-model="form.letters" :disabled="editing?.inUse">
                <el-checkbox :value="LETTERS[i]">{{ LETTERS[i] }}</el-checkbox>
              </el-checkbox-group>
              <el-input v-model="form.options[i]" maxlength="100" :disabled="editing?.inUse" :placeholder="`选项 ${LETTERS[i]}`" />
              <el-button link :disabled="form.options.length <= 2 || editing?.inUse" @click="removeOption(i)">删除</el-button>
            </div>
            <el-button v-if="form.options.length < 6 && !editing?.inUse" link type="primary" @click="addOption">加一个选项</el-button>
          </div>
        </el-form-item>
        <el-form-item v-else :label="form.type === 'SUBJECTIVE' ? '参考答案（学生提交后可见，由你批阅给分）' : '标准答案（判分时忽略空格、全角半角和大小写）'" required>
          <el-input v-model="form.answer" :type="form.type === 'SUBJECTIVE' ? 'textarea' : 'text'" :autosize="{ minRows: 2, maxRows: 6 }"
            maxlength="500" :disabled="editing?.inUse" />
        </el-form-item>

        <el-form-item label="解析（可不填）">
          <el-input v-model="form.analysis" type="textarea" :autosize="{ minRows: 2, maxRows: 6 }" maxlength="2000" />
        </el-form-item>
      </el-form>
      <p v-if="formError" class="err small" role="alert">{{ formError }}</p>
      <template #footer>
        <el-button @click="editOpen = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">{{ editing ? '保存' : '加入题库' }}</el-button>
      </template>
    </el-dialog>

    <!-- 批量导入 -->
    <el-dialog v-model="importOpen" title="批量导入题目" width="560px">
      <ol class="steps">
        <li>
          下载<el-button link type="primary" @click="downloadTemplate">导入模板</el-button>，在 Excel 里按示例填写，一行一道题，最多 1000 行。
        </li>
        <li>题型写“单选 / 多选 / 填空 / 主观”；知识点写{{ clazz?.subjectId ? '本班科目' : '所选科目' }}里的名称；难度 1~5；选择题答案写字母，如 A 或 AC。</li>
        <li>保存为 CSV（UTF-8 或 Excel 默认格式都可以），选择文件导入。有任何一行不合格时整批不导入，会列出要改的行。</li>
      </ol>
      <div class="file-line">
        <el-select v-if="!clazz?.subjectId" v-model="subjectId" class="f-subject" aria-label="科目">
          <el-option v-for="s in catalog.subjects" :key="s.id" :label="s.name" :value="s.id" />
        </el-select>
        <input ref="fileInput" type="file" accept=".csv,text/csv" @change="pickFile" />
      </div>
      <p v-if="importError" class="err small" role="alert">{{ importError }}</p>
      <el-table v-if="importRows.length" :data="importRows" max-height="240" size="small" class="row-errors">
        <el-table-column label="行号" width="70" align="right">
          <template #default="{ row }"><span class="num">第 {{ row.row }} 行</span></template>
        </el-table-column>
        <el-table-column prop="message" label="要改的地方" />
      </el-table>
      <template #footer>
        <el-button @click="importOpen = false">取消</el-button>
        <el-button type="primary" :loading="importing" :disabled="!importFile" @click="doImport">导入</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 18px;
}

.title-line {
  display: flex;
  align-items: center;
  gap: 16px;
}

.page-head h1 {
  font-size: 24px;
}

.class-pick {
  width: 180px;
}

.bar-line {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
  border-bottom: 1px solid var(--rule);
}

.bar-line .seg {
  margin-bottom: -1px;
  border-bottom: 0;
}

.filters {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  padding-bottom: 8px;
}

.f-subject {
  width: 100px;
}

.f-kp {
  width: 170px;
}

.f-type {
  width: 110px;
}

.f-kw {
  width: 170px;
}

.hint {
  margin: 10px 0 12px;
}

.cell-stem {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.cell-stem .tag {
  margin-right: 4px;
}

.detail {
  padding: 4px 48px 8px;
}

.detail p {
  margin: 0 0 6px;
}

.detail .stem {
  white-space: pre-wrap;
}

.opts {
  margin: 0 0 8px;
  padding: 0;
  list-style: none;
  color: var(--ink-2);
}

.pager {
  margin-top: 14px;
}

.notice {
  margin: 0 0 12px;
}

.grid3 {
  display: grid;
  grid-template-columns: 1.2fr 0.8fr 1.4fr;
  gap: 12px;
}

.opt-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}

.opt-list > .el-button {
  align-self: flex-start;
  margin-left: 0;
}

.opt-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.opt-row .el-radio,
.opt-row .el-checkbox {
  margin-right: 0;
}

.steps {
  margin: 0 0 14px;
  padding-left: 20px;
  color: var(--ink-2);
  line-height: 1.8;
}

.file-line {
  display: flex;
  align-items: center;
  gap: 12px;
}

.row-errors {
  margin-top: 10px;
}

.err {
  margin: 8px 0 0;
  color: var(--red);
}

@media (max-width: 720px) {
  .grid3 {
    grid-template-columns: 1fr;
  }

  .f-kp,
  .f-kw {
    width: 100%;
  }
}
</style>
