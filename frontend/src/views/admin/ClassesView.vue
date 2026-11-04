<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { http } from '@/api/http'
import ResponsiveTable from '@/components/ResponsiveTable.vue'
const rows = ref([])
const keyword = ref('')
const page = ref(1)
const total = ref(0)
const loading = ref(false)
const editor = ref(null)
const saving = ref(false)
async function load() {
  loading.value = true
  try {
    const result = await http.get('/admin/classes', { keyword: keyword.value, page: page.value, size: 20 })
    rows.value = result.records
    total.value = result.total
  } catch (e) { ElMessage.error(e.message) }
  finally { loading.value = false }
}
async function save() {
  saving.value = true
  try {
    await http.put(`/admin/classes/${editor.value.id}`, editor.value)
    editor.value = null
    await load()
    ElMessage.success('已保存班级资料和学校归属')
  } catch (e) { ElMessage.error(e.message) }
  finally { saving.value = false }
}
onMounted(load)
</script>
<template>
  <div>
    <h1 class="serif">班级与学校</h1>
    <form class="filters" @submit.prevent="page = 1; load()">
      <el-input v-model="keyword" placeholder="搜索班级或学校" clearable />
      <el-button native-type="submit">搜索</el-button>
    </form>
    <ResponsiveTable :rows="rows" :loading="loading" empty-text="没有符合条件的班级">
      <el-table-column prop="name" label="班级" min-width="160" />
      <el-table-column prop="grade" label="年级" width="100" />
      <el-table-column prop="school" label="学校" min-width="180" />
      <el-table-column prop="teacherId" label="教师 ID" width="100" />
      <el-table-column prop="memberCount" label="学生数" width="100" />
      <el-table-column label="操作" width="100"><template #default="{ row }"><el-button link @click="editor = { ...row }">维护资料</el-button></template></el-table-column>
      <template #card="{ row }">
        <strong>{{ row.name }}</strong><p>{{ row.school || '未设置学校' }} · {{ row.grade || '未设置年级' }} · {{ row.memberCount }} 名学生</p>
        <el-button link @click="editor = { ...row }">维护资料</el-button>
      </template>
    </ResponsiveTable>
    <el-pagination v-if="total > 20" v-model:current-page="page" :total="total" :page-size="20" layout="prev, pager, next" @current-change="load" />
    <el-dialog :model-value="!!editor" title="班级资料与学校归属" width="min(460px, 94vw)" @close="editor = null">
      <el-form v-if="editor" label-position="top">
        <el-form-item label="班级名称"><el-input v-model="editor.name" maxlength="20" /></el-form-item>
        <el-form-item label="年级"><el-input v-model="editor.grade" maxlength="16" /></el-form-item>
        <el-form-item label="学校"><el-input v-model="editor.school" maxlength="64" /></el-form-item>
      </el-form>
      <template #footer><el-button @click="editor = null">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
  </div>
</template>
<style scoped>.filters { display:flex; gap:10px; max-width:420px; margin:16px 0; }</style>
