<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { http } from '@/api/http'

const props = defineProps({
  clazzId: { type: Number, required: true },
  studentId: { type: Number, required: true },
})

const reports = ref(null)
const draft = ref({})
const loading = ref(false)
const error = ref('')
const saving = ref(null)
const path = `/teacher/classes/${props.clazzId}/students/${props.studentId}/weekly-comments`

async function load() {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    reports.value = await http.get(path)
    draft.value = Object.fromEntries(reports.value.map((report) => [report.id, report.teacherComment || '']))
  } catch (e) {
    error.value = e.message
  } finally {
    loading.value = false
  }
}

async function save(id) {
  const content = draft.value[id]?.trim()
  if (!content || saving.value !== null) return
  saving.value = id
  try {
    const saved = await http.put(`${path}/${id}`, { content })
    reports.value = reports.value.map((r) => r.id === id ? saved : r)
    draft.value[id] = saved.teacherComment
    ElMessage.success('周报评语已保存')
  } catch (e) {
    ElMessage.error(e.message)
    if (e.code === 'COMMENT_ALREADY_WRITTEN') await load()
  } finally {
    saving.value = null
  }
}

function open(event) {
  if (event.target.open && reports.value === null) load()
}

function title(report) {
  return report.periodStart && report.periodEnd
    ? `${report.periodStart.slice(0, 10)} 至 ${report.periodEnd.slice(0, 10)}（截至 ${report.periodEnd.slice(11, 16)}）`
    : `${report.generatedAt.slice(0, 10)} 生成`
}
</script>

<template>
  <details class="sheet weekly-comments" @toggle="open">
    <summary class="section-title">学情周报评语</summary>
    <p v-if="loading" class="muted">正在加载周报…</p>
    <p v-else-if="error" class="empty-note">{{ error }} <button class="btn btn--ghost btn--sm" @click="load">重试</button></p>
    <p v-else-if="reports && !reports.length" class="muted">该学生暂无周报。</p>
    <article v-for="report in reports || []" :key="report.id">
      <h3>{{ title(report) }}</h3>
      <form v-if="report.editable" @submit.prevent="save(report.id)">
        <el-input v-model="draft[report.id]" type="textarea" :rows="3" maxlength="512"
          :aria-label="`周报评语 ${title(report)}`" placeholder="填写给家长的学习建议" />
        <el-button native-type="submit" type="primary" :disabled="!draft[report.id]?.trim() || saving !== null"
          :loading="saving === report.id">{{ report.teacherComment ? '更新评语' : '保存评语' }}</el-button>
      </form>
      <p v-else class="muted small">这份周报已有评语，原作者可修改。</p>
    </article>
  </details>
</template>

<style scoped>
.weekly-comments { margin: 20px 0; }
summary { cursor: pointer; margin: 0; }
article { border-top: 1px solid var(--rule); padding: 12px 0 0; margin-top: 12px; }
h3 { margin: 0 0 8px; font-size: 14px; }
form .el-button { margin-top: 8px; }
</style>
