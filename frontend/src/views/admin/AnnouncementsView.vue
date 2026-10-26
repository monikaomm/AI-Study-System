<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import ResponsiveTable from '@/components/ResponsiveTable.vue'
import { monthDayTime, roleLabel } from '@/utils/format'

// UC-A-05 公告：复用 notification（type=SYSTEM、sub_type=ANNOUNCE[-角色]、biz_id 为批次组号）
const rows = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const SIZE = 20

const dialog = reactive({ open: false, title: '', content: '', role: '' })
const saving = ref(false)

// 空串表示"全部"（el-select 的 null 值不好用），发送时转成不传
const ROLE_OPTIONS = [
  { value: '', label: '全部（学生 + 教师 + 家长）' },
  { value: 'STUDENT', label: '仅学生' },
  { value: 'TEACHER', label: '仅教师' },
  { value: 'PARENT', label: '仅家长' },
]

async function load() {
  loading.value = true
  try {
    const r = await http.get('/admin/announcements', { page: page.value, size: SIZE })
    rows.value = r.records
    total.value = r.total
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

watch(page, load)
onMounted(load)

function openSend() {
  Object.assign(dialog, { open: true, title: '', content: '', role: '' })
}

async function send() {
  if (!dialog.title.trim()) {
    ElMessage.warning('请填写公告标题')
    return
  }
  saving.value = true
  try {
    const r = await http.post('/admin/announcements', {
      title: dialog.title.trim(),
      content: dialog.content.trim(),
      role: dialog.role || undefined,
    })
    ElMessage.success(`已发送给 ${r.receivers} 个账号`)
    dialog.open = false
    page.value = 1
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    saving.value = false
  }
}

async function revoke(row) {
  try {
    await ElMessageBox.confirm(
      `撤回后这 ${row.receivers} 个账号的通知会被删除，不可恢复。`,
      '确认撤回公告？',
      { confirmButtonText: '撤回', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    await http.del(`/admin/announcements/${row.groupId}`)
    ElMessage.success('已撤回')
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  }
}
</script>

<template>
  <div class="page">
    <header class="page-head">
      <h1 class="serif">公告</h1>
      <el-button type="primary" plain @click="openSend">发公告</el-button>
    </header>

    <ResponsiveTable :rows="rows" :loading="loading" class="table" empty-text="还没有发过公告">
      <el-table-column prop="title" label="标题" min-width="180" />
      <el-table-column label="正文" min-width="260">
        <template #default="{ row }">
          <span class="muted small">{{ row.content || '—' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="对象" width="110">
        <template #default="{ row }">
          <span class="tag">{{ row.role ? roleLabel(row.role) : '全部' }}</span>
        </template>
      </el-table-column>
      <el-table-column label="送达" width="90">
        <template #default="{ row }">
          <span class="num">{{ row.receivers }}</span>
        </template>
      </el-table-column>
      <el-table-column label="发送时间" width="140">
        <template #default="{ row }">{{ monthDayTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="100" fixed="right">
        <template #default="{ row }">
          <el-button link type="danger" @click="revoke(row)">撤回</el-button>
        </template>
      </el-table-column>
      <template #card="{ row }">
        <div class="spread">
          <span class="card-title">{{ row.title }}</span>
          <span class="tag">{{ row.role ? roleLabel(row.role) : '全部' }}</span>
        </div>
        <p class="card-body">{{ row.content }}</p>
        <div class="card-row">
          <span class="k">送达 {{ row.receivers }} 人</span>
          <span class="v">{{ monthDayTime(row.createTime) }}</span>
        </div>
        <div class="card-actions">
          <button class="link-btn" type="button" @click="revoke(row)">撤回</button>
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

    <el-dialog v-model="dialog.open" title="发送公告" width="520px">
      <div class="form">
        <label>标题</label>
        <el-input v-model="dialog.title" maxlength="64" show-word-limit placeholder="例如 期末考试安排" />
        <label>正文</label>
        <el-input v-model="dialog.content" type="textarea" :rows="4" maxlength="512" show-word-limit placeholder="选填" />
        <label>对象</label>
        <el-select v-model="dialog.role" class="full">
          <el-option v-for="o in ROLE_OPTIONS" :key="String(o.value)" :label="o.label" :value="o.value" />
        </el-select>
        <p class="muted small">公告会写进每个目标账号的消息中心（系统通知）。</p>
      </div>
      <template #footer>
        <el-button @click="dialog.open = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="send">发送</el-button>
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

.table {
  width: 100%;
}

.pager {
  justify-content: flex-end;
  margin-top: 14px;
}

.form {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.form label {
  margin-top: 6px;
  font-size: 13px;
  color: var(--ink-2);
}

.form p {
  margin: 4px 0 0;
}

.full {
  width: 100%;
}
</style>
