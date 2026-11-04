<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import ResponsiveTable from '@/components/ResponsiveTable.vue'
import { roleLabel, monthDayTime } from '@/utils/format'

// UC-A-01 用户管理：查看 + 启用/禁用。不做删除（注销由用户自己在 UC-C-04 发起）。
const filters = reactive({ role: null, keyword: '', status: null })
const rows = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const SIZE = 20

const ROLE_OPTIONS = [
  { value: 'STUDENT', label: '学生' },
  { value: 'TEACHER', label: '教师' },
  { value: 'PARENT', label: '家长' },
  { value: 'ADMIN', label: '管理员' },
]

async function load() {
  loading.value = true
  try {
    const r = await http.get('/admin/users', {
      role: filters.role || undefined,
      keyword: filters.keyword.trim() || undefined,
      status: filters.status === null ? undefined : filters.status,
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

watch(() => [filters.role, filters.status], reload)
watch(page, load)
onMounted(load)

async function toggle(row) {
  const next = row.status === 1 ? 0 : 1
  const verb = next === 1 ? '启用' : '禁用'
  try {
    await ElMessageBox.confirm(
      next === 1
        ? `启用后 ${row.nickname || row.phone} 可以重新登录。`
        : `禁用后 ${row.nickname || row.phone} 会立刻被踢下线，且无法登录。`,
      `确认${verb}？`,
      { confirmButtonText: verb, cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    const updated = await http.put(`/admin/users/${row.id}/status`, { status: next })
    row.status = updated.status
    ElMessage.success(`已${verb}`)
  } catch (e) {
    ElMessage.error(e.code === 'SELF_OPERATION' ? '不能修改自己的账号状态' : e.message)
  }
}

const roleTag = (role) => (role === 'ADMIN' ? 'tag--accent' : '')
async function resetPassword(row) {
  let password
  try {
    const answer = await ElMessageBox.prompt('重置后该账号的所有登录立即失效，请通过约定渠道告知本人新密码。', '重置密码', {
      inputType: 'password', inputPattern: /^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/,
      inputErrorMessage: '密码需8~20位且包含字母和数字', confirmButtonText: '重置', cancelButtonText: '取消',
    })
    password = answer.value
  } catch { return }
  try {
    await http.post(`/admin/users/${row.id}/reset-password`, { password })
    ElMessage.success('已重置，原登录已失效')
  } catch (e) { ElMessage.error(e.message) }
}
</script>

<template>
  <div class="page">
    <header class="page-head">
      <h1 class="serif">用户</h1>
      <span class="muted small">共 {{ total }} 个账号</span>
    </header>

    <div class="filters">
      <el-select v-model="filters.role" placeholder="全部角色" clearable class="w140">
        <el-option v-for="o in ROLE_OPTIONS" :key="o.value" :label="o.label" :value="o.value" />
      </el-select>
      <el-select v-model="filters.status" placeholder="全部状态" clearable class="w120">
        <el-option label="正常" :value="1" />
        <el-option label="已禁用" :value="0" />
      </el-select>
      <el-input v-model="filters.keyword" placeholder="手机号或昵称" clearable class="w200" @keyup.enter="reload" />
      <el-button @click="reload">查询</el-button>
    </div>

    <ResponsiveTable :rows="rows" :loading="loading" class="table" empty-text="没有符合条件的账号">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="phone" label="手机号" width="130" />
      <el-table-column label="角色" width="90">
        <template #default="{ row }">
          <span class="tag" :class="roleTag(row.role)">{{ roleLabel(row.role) }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="nickname" label="昵称" min-width="120" />
      <el-table-column label="状态" width="110">
        <template #default="{ row }">
          <span v-if="row.status !== 1" class="tag tag--red">已禁用</span>
          <span v-else-if="row.locked" class="tag tag--accent">登录锁定</span>
          <span v-else class="tag">正常</span>
        </template>
      </el-table-column>
      <el-table-column label="最近登录" width="140">
        <template #default="{ row }">{{ row.lastLoginAt ? monthDayTime(row.lastLoginAt) : '—' }}</template>
      </el-table-column>
      <el-table-column label="创建时间" width="140">
        <template #default="{ row }">{{ monthDayTime(row.createTime) }}</template>
      </el-table-column>
      <el-table-column label="操作" width="180" fixed="right">
        <template #default="{ row }">
          <el-button link :type="row.status === 1 ? 'danger' : 'primary'" @click="toggle(row)">
            {{ row.status === 1 ? '禁用' : '启用' }}
          </el-button>
          <el-button link @click="resetPassword(row)">重置密码</el-button>
        </template>
      </el-table-column>
      <template #card="{ row }">
        <div class="spread">
          <span class="card-title">{{ row.nickname || row.phone }}</span>
          <span v-if="row.status !== 1" class="tag tag--red">已禁用</span>
          <span v-else-if="row.locked" class="tag tag--accent">登录锁定</span>
          <span v-else class="tag">正常</span>
        </div>
        <div class="card-row"><span class="k">手机号</span><span class="v">{{ row.phone }}</span></div>
        <div class="card-row"><span class="k">角色</span><span class="v">{{ roleLabel(row.role) }}</span></div>
        <div class="card-row"><span class="k">最近登录</span><span class="v">{{ row.lastLoginAt ? monthDayTime(row.lastLoginAt) : '—' }}</span></div>
        <div class="card-actions">
          <button class="link-btn" type="button" @click="toggle(row)">{{ row.status === 1 ? '禁用' : '启用' }}</button>
          <button class="link-btn" type="button" @click="resetPassword(row)">重置密码</button>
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
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 14px;
}

.w120 {
  width: 120px;
}

.w140 {
  width: 140px;
}

.w200 {
  width: 200px;
}

.table {
  width: 100%;
}

.pager {
  justify-content: flex-end;
  margin-top: 14px;
}
</style>
