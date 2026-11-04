<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { http, download } from '@/api/http'
import { useCatalogStore, kpOptions } from '@/stores/catalog'
import { TYPE_LABEL, MASTERY_LABEL, monthDay } from '@/utils/format'
import ResponsiveTable from '@/components/ResponsiveTable.vue'

// 班级错题集合（UC-T-03）：班级页与学生个人学情页共用；studentId 固定时不显示"学生"筛选
const props = defineProps({
  clazzId: { type: Number, required: true },
  subjectId: { type: Number, default: null },
  members: { type: Array, default: () => [] },
  studentId: { type: Number, default: null },
  questionId: { type: Number, default: null },
})
const emit = defineEmits(['clear-question'])

const catalog = useCatalogStore()
const filters = reactive({ studentId: null, kpId: null, dates: null })
const rows = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const kps = ref([])
const kpChoices = computed(() => kpOptions(kps.value))
const SIZE = 20

function iso(d) {
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

function query() {
  return {
    studentId: props.studentId ?? filters.studentId,
    questionId: props.questionId,
    kpId: filters.kpId,
    from: filters.dates ? iso(filters.dates[0]) : undefined,
    to: filters.dates ? iso(filters.dates[1]) : undefined,
  }
}

async function load() {
  loading.value = true
  try {
    const r = await http.get(`/teacher/classes/${props.clazzId}/wrong-questions`, { ...query(), page: page.value, size: SIZE })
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

// UC-T-13：按当前筛选导出 CSV（Excel 可直接打开）；超过 1 万条时后端提示缩小范围
const exporting = ref(false)
async function exportCsv() {
  exporting.value = true
  try {
    await download(`/teacher/classes/${props.clazzId}/export/wrong-questions`, query())
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    exporting.value = false
  }
}

watch(() => [props.clazzId, props.questionId, props.studentId], reload)
watch(() => [filters.studentId, filters.kpId, filters.dates], reload)
watch(() => props.subjectId, async (sid) => {
  kps.value = sid ? await catalog.loadKps(sid) : []
}, { immediate: true })
reload()

defineExpose({ reload })
</script>

<template>
  <div>
    <div class="filters">
      <el-select v-if="studentId == null" v-model="filters.studentId" placeholder="全部学生" clearable filterable class="f-student">
        <el-option v-for="m in members" :key="m.studentId" :label="m.realName || m.nickname || `学生 ${m.studentId}`" :value="m.studentId" />
      </el-select>
      <el-select v-if="kpChoices.length" v-model="filters.kpId" placeholder="全部知识点" clearable class="f-kp">
        <el-option v-for="k in kpChoices" :key="k.id" :label="k.name" :value="k.id">{{ k.label }}</el-option>
      </el-select>
      <el-date-picker v-model="filters.dates" type="daterange" range-separator="至" start-placeholder="录入起" end-placeholder="录入止"
        class="f-dates" :clearable="true" />
      <span v-if="questionId" class="q-filter small">
        只看题目 #{{ questionId }}
        <el-button link type="primary" @click="emit('clear-question')">取消</el-button>
      </span>
      <el-button class="f-export" :loading="exporting" :disabled="!total" @click="exportCsv">导出 Excel（{{ total }} 条）</el-button>
    </div>

    <ResponsiveTable :loading="loading" :rows="rows" row-key="id" empty-text="没有符合条件的错题。">
      <el-table-column type="expand">
        <template #default="{ row }">
          <div class="detail">
            <p class="stem">{{ row.stem }}</p>
            <p><span class="muted">学生答案</span>　<span class="red-mark">{{ row.myAnswer || '（未记录）' }}</span></p>
            <p><span class="muted">正确答案</span>　<span class="correct">{{ row.correctAnswer || '（未记录）' }}</span></p>
            <p v-if="row.wrongReason"><span class="muted">错因</span>　{{ row.wrongReason }}</p>
          </div>
        </template>
      </el-table-column>
      <el-table-column v-if="studentId == null" label="学生" width="110">
        <template #default="{ row }">
          <router-link :to="`/teacher/classes/${clazzId}/students/${row.studentId}`">{{ row.studentName || `学生 ${row.studentId}` }}</router-link>
        </template>
      </el-table-column>
      <el-table-column label="题干" min-width="240">
        <template #default="{ row }"><span class="cell-stem">{{ row.stem }}</span></template>
      </el-table-column>
      <el-table-column label="题型" width="64">
        <template #default="{ row }">{{ TYPE_LABEL[row.questionType] || '—' }}</template>
      </el-table-column>
      <el-table-column label="知识点" width="110" show-overflow-tooltip>
        <template #default="{ row }">{{ row.kpName || row.chapter || '未标注' }}</template>
      </el-table-column>
      <el-table-column label="错" width="56" align="right">
        <template #default="{ row }"><span class="num" :class="{ red: row.repeatCount > 1 }">{{ row.repeatCount }}</span></template>
      </el-table-column>
      <el-table-column label="掌握" width="72">
        <template #default="{ row }">{{ MASTERY_LABEL[row.masteryStatus] }}</template>
      </el-table-column>
      <el-table-column label="录入" width="96">
        <template #default="{ row }">{{ monthDay(row.firstAt) }}</template>
      </el-table-column>
      <template #card="{ row }">
        <div class="spread">
          <router-link :to="`/teacher/classes/${clazzId}/students/${row.studentId}`">{{ row.studentName || `学生 ${row.studentId}` }}</router-link>
          <span>{{ MASTERY_LABEL[row.masteryStatus] }}</span>
        </div>
        <p class="card-body">{{ row.stem }}</p>
        <p class="muted small">{{ TYPE_LABEL[row.questionType] }} · {{ row.kpName || row.chapter || '未标注' }} · 错 {{ row.repeatCount }} 次 · {{ monthDay(row.firstAt) }}</p>
        <details><summary>答案与错因</summary>
          <p>学生答案：{{ row.myAnswer || '未记录' }}</p>
          <p>正确答案：{{ row.correctAnswer || '未记录' }}</p>
          <p v-if="row.wrongReason">错因：{{ row.wrongReason }}</p>
        </details>
      </template>
    </ResponsiveTable>
    <el-pagination v-if="total > SIZE" v-model:current-page="page" class="pager" layout="total, prev, pager, next"
      :page-size="SIZE" :total="total" @current-change="load" />
  </div>
</template>

<style scoped>
.filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.f-student,
.f-kp {
  width: 150px;
}

.f-dates {
  max-width: 250px;
  flex: 0 0 250px;
}

.q-filter {
  color: var(--ink-2);
}

.cell-stem {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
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

.red {
  color: var(--red);
}

.pager {
  margin-top: 14px;
}

.f-export {
  margin-left: auto;
}
</style>
