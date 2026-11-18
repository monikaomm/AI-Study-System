<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { http } from '@/api/http'
import ResponsiveTable from '@/components/ResponsiveTable.vue'
import ComposeDialog from './ComposeDialog.vue'
import { monthDayTime } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const papers = ref([])
const classes = ref([])
const composeOpen = ref(false)
const preset = ref(null)
const STATUS_TYPE = { 0: 'info', 1: 'success', 2: 'warning' }

async function load() {
  try {
    ;[papers.value, classes.value] = await Promise.all([http.get('/teacher/papers'), http.get('/teacher/classes')])
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function onCreated(paper) {
  // 生成时的补题说明 / 覆盖率只在生成接口里返回，带到详情页显示
  router.push({ path: `/teacher/papers/${paper.id}`, state: { notice: paper.notice, kpCoverage: paper.kpCoverage } })
}

onMounted(async () => {
  await load()
  // 从"班级弱项"跳过来时直接打开组卷，并带入班级与知识点
  if (route.query.compose) {
    preset.value = {
      clazzId: route.query.clazzId,
      kpIds: String(route.query.kpIds || '').split(',').filter(Boolean).map(Number),
    }
    composeOpen.value = true
    router.replace('/teacher/papers')
  }
})
</script>

<template>
  <div>
    <header class="page-head">
      <h1 class="serif">试卷与作业</h1>
      <el-button type="primary" :disabled="!classes.length" @click="preset = null; composeOpen = true">智能组卷</el-button>
    </header>
    <p v-if="!classes.length" class="empty-note">先创建班级，才能为班级组卷和布置作业。</p>

    <ResponsiveTable v-else :rows="papers" empty-text="还没有试卷。点“智能组卷”按知识点和难度抽题生成草稿。" @row-click="(row) => router.push(`/teacher/papers/${row.id}`)">
      <el-table-column prop="title" label="试卷" min-width="220" />
      <el-table-column prop="className" label="班级" width="130" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }"><el-tag :type="STATUS_TYPE[row.status]" disable-transitions>{{ row.statusText }}</el-tag></template>
      </el-table-column>
      <el-table-column label="题数" width="70" align="right">
        <template #default="{ row }"><span class="num">{{ row.questionCount }}</span></template>
      </el-table-column>
      <el-table-column label="截止" width="140">
        <template #default="{ row }">{{ row.deadline ? monthDayTime(row.deadline) : '—' }}</template>
      </el-table-column>
      <el-table-column label="已交 / 布置" width="110" align="right">
        <template #default="{ row }"><span class="num">{{ row.status === 0 ? '—' : `${row.submitCount} / ${row.studentTotal}` }}</span></template>
      </el-table-column>
      <template #card="{ row }">
        <button class="card-tap" type="button" @click="router.push(`/teacher/papers/${row.id}`)">
          <span class="card-title">{{ row.title }}</span>
          <span class="card-row"><span class="k">班级</span><span class="v">{{ row.className }}</span></span>
          <span class="card-row"><span class="k">状态</span><span class="v">{{ row.statusText }}</span></span>
          <span class="card-row"><span class="k">{{ row.questionCount }} 题 · 截止</span><span class="v">{{ row.deadline ? monthDayTime(row.deadline) : '—' }}</span></span>
          <span class="card-row"><span class="k">已交 / 布置</span><span class="v">{{ row.status === 0 ? '—' : `${row.submitCount} / ${row.studentTotal}` }}</span></span>
        </button>
      </template>
    </ResponsiveTable>

    <ComposeDialog v-model="composeOpen" :classes="classes" :preset="preset" @created="onCreated" />
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
}

.page-head h1 {
  font-size: 24px;
}

:deep(.el-table__row) {
  cursor: pointer;
}
</style>
