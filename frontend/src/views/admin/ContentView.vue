<script setup>
import { onMounted, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import ResponsiveTable from '@/components/ResponsiveTable.vue'
import { monthDayTime } from '@/utils/format'

// UC-A-06 内容审核：答疑记录与站内消息的 audit_status（1 正常 / 0 命中敏感词待处理）
const kind = ref('QA')
const auditStatus = ref(0)
const rows = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const SIZE = 20

const KIND_OPTIONS = [
  { value: 'QA', label: '答疑记录' },
  { value: 'MESSAGE', label: '站内消息' },
]

const STATUS_OPTIONS = [
  { value: 0, label: '已拦截待处理' },
  { value: 1, label: '正常' },
]

async function load() {
  loading.value = true
  try {
    const r = await http.get('/admin/content', {
      kind: kind.value,
      auditStatus: auditStatus.value,
      page: page.value,
      size: SIZE,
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

watch(kind, reload)
watch(auditStatus, reload)
watch(page, load)
onMounted(load)

// keep=1 恢复为正常；keep=0 标记为拦截
async function mark(row, next) {
  const verb = next === 1 ? '恢复' : '拦截'
  try {
    await ElMessageBox.confirm(
      next === 1
        ? '恢复后这条内容会重新出现在对应的学生 / 家长视图里。'
        : '标记为拦截后，这条内容对学生与家长不可见（记录保留）。',
      `确认${verb}？`,
      { confirmButtonText: verb, cancelButtonText: '取消', type: next === 1 ? 'info' : 'warning' },
    )
  } catch {
    return
  }
  const path = row.kind === 'MESSAGE' ? 'message' : 'qa'
  try {
    await http.post(`/admin/content/${path}/${row.id}/audit`, { auditStatus: next })
    ElMessage.success(`已${verb}`)
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  }
}
</script>

<template>
  <div class="page">
    <header class="page-head">
      <h1 class="serif">内容审核</h1>
      <span class="muted small">共 {{ total }} 条</span>
    </header>

    <div class="filters">
      <el-select v-model="kind" class="w130">
        <el-option v-for="o in KIND_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
      </el-select>
      <el-select v-model="auditStatus" class="w150">
        <el-option v-for="o in STATUS_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
      </el-select>
      <button class="link-btn small" type="button" @click="load">刷新</button>
    </div>

    <ResponsiveTable :rows="rows" :loading="loading" class="table" :empty-text="auditStatus === 0 ? '没有待处理的内容' : '没有内容'">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column label="类型" width="100">
        <template #default="{ row }">
          <span class="tag">{{ row.kind === 'MESSAGE' ? '站内消息' : '答疑' }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="ownerName" label="发送人" width="110" />
      <el-table-column label="内容" min-width="300">
        <template #default="{ row }">
          <span class="text">{{ row.text }}</span>
        </template>
      </el-table-column>
      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <span v-if="row.auditStatus === 0" class="tag tag--red">已拦截</span>
          <span v-else class="tag">正常</span>
        </template>
      </el-table-column>
      <el-table-column label="时间" width="140">
        <template #default="{ row }">{{ monthDayTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="110" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.auditStatus === 0" link type="primary" @click="mark(row, 1)">恢复</el-button>
          <el-button v-else link type="danger" @click="mark(row, 0)">拦截</el-button>
        </template>
      </el-table-column>
      <template #card="{ row }">
        <div class="spread">
          <span class="tag">{{ row.kind === 'QA' ? 'AI 答疑' : '消息' }}</span>
          <span v-if="row.auditStatus === 0" class="tag tag--red">已拦截</span>
          <span v-else class="tag">正常</span>
        </div>
        <p class="card-body">{{ row.text }}</p>
        <div class="card-row">
          <span class="k">{{ row.ownerName || '—' }}</span>
          <span class="v">{{ monthDayTime(row.createTime) }}</span>
        </div>
        <div class="card-actions">
          <button v-if="row.auditStatus === 0" class="link-btn" type="button" @click="mark(row, 1)">恢复</button>
          <button v-else class="link-btn" type="button" @click="mark(row, 0)">拦截</button>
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

.w130 {
  width: 130px;
}

.w150 {
  width: 150px;
}

.table {
  width: 100%;
}

.text {
  display: -webkit-box;
  overflow: hidden;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  word-break: break-all;
}

.pager {
  justify-content: flex-end;
  margin-top: 14px;
}
</style>
