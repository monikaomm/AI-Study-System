<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'

const route = useRoute()
const studentId = route.params.id
const back = `/parent/children/${studentId}?tab=reports`
const report = ref(null)
const studentName = ref('')
const error = ref('')
const title = computed(() => ({ WEEK: '学情周报', MONTH: '学情月报', ALL: '学情报告' })[report.value?.period] || '学情报告')

function percent(value) {
  return value == null ? '—' : `${Math.round(value)}%`
}

function print() {
  window.print()
}

onMounted(async () => {
  try {
    const [data, children] = await Promise.all([
      http.get(`/parent/children/${studentId}/reports/${route.params.reportId}`),
      http.get('/parent/children').catch(() => []),
    ])
    const child = children.find((item) => String(item.studentId) === String(studentId))
    studentName.value = child?.realName || child?.nickname || ''
    report.value = data
  } catch (e) {
    error.value = e.code === 'SCOPE_HIDDEN' ? '孩子没有开放学情报告给家长查看。' : e.message
  }
})
</script>

<template>
  <MobilePage :title="title" :back="back">
    <p v-if="error" class="empty-note">{{ error }}</p>
    <p v-else-if="!report" class="muted">正在加载报告…</p>
    <template v-else>
      <button class="btn btn--block print-action" type="button" @click="print">打印 / 另存为 PDF</button>
      <article class="sheet paper">
        <h1>{{ title }}</h1>
        <p v-if="studentName">学生：{{ studentName }}</p>
        <p v-if="report.periodStart && report.periodEnd">
          统计区间：{{ report.periodStart.slice(0, 10) }} 至 {{ report.periodEnd.slice(0, 10) }}（截至 {{ report.periodEnd.slice(11, 16) }}）
        </p>
        <p>生成日期：{{ report.generatedAt.slice(0, 10) }}</p>
        <dl class="report-numbers">
          <div><dt>作答题数</dt><dd>{{ report.totalCnt }}</dd></div>
          <div><dt>新增错题</dt><dd>{{ report.wrongTotal }}</dd></div>
          <div><dt>正确率</dt><dd>{{ percent(report.correctRate) }}</dd></div>
          <div><dt>方案完成率</dt><dd>{{ percent(report.planRate) }}</dd></div>
        </dl>
        <section class="report-section">
          <h2>薄弱知识点</h2>
          <ul v-if="report.weakSnapshot.length">
            <li v-for="point in report.weakSnapshot" :key="point.kpId">{{ point.kpName }} · 答错 {{ point.cnt }} 次</li>
          </ul>
          <p v-else>暂无明显薄弱点。</p>
        </section>
        <section v-if="report.suggestion" class="report-section">
          <h2>学习建议</h2>
          <p>{{ report.suggestion }}</p>
        </section>
        <section v-if="report.teacherComment" class="report-section">
          <h2>教师评语</h2>
          <p class="comment">{{ report.teacherComment }}</p>
        </section>
      </article>
    </template>
  </MobilePage>
</template>

<style scoped>
.print-action { margin-bottom: 14px; }
.paper h1 { margin: 0 0 12px; font-size: 24px; }
.report-numbers { display: grid; grid-template-columns: repeat(2, 1fr); gap: 12px; }
.report-numbers dd { margin: 4px 0 0; font-size: 20px; }
.report-section { border-top: 1px solid var(--rule); padding-top: 10px; margin-top: 12px; }
.report-section h2 { font-size: 16px; margin: 0 0 6px; }
.comment { white-space: pre-wrap; overflow-wrap: anywhere; }
@media print {
  .print-action,
  :global(.mhead) { display: none !important; }
  :global(body), :global(.parent-shell) { max-width: none !important; background: #fff !important; }
  :global(.page) { padding: 0 !important; }
  .paper { padding: 0; border: 0; }
  .report-section { break-inside: avoid; }
  @page { size: A4; margin: 16mm 14mm; }
}
</style>
