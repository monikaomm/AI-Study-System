<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { http } from '@/api/http'
import { useAuthStore } from '@/stores/auth'
import { useCatalogStore } from '@/stores/catalog'
import MobilePage from '@/components/MobilePage.vue'
import AuthImage from '@/components/AuthImage.vue'
import { TYPE_LABEL, MASTERY_LABEL, monthDay, today } from '@/utils/format'

// 错题打印 / 导出 PDF（UC-S-07 学生、UC-P-05 家长只读）：筛选 → 排成 A4 → 浏览器"打印 / 另存为 PDF"
const route = useRoute()
const auth = useAuthStore()
const catalog = useCatalogStore()
const isParent = computed(() => auth.role === 'PARENT')
const childId = computed(() => route.params.id)
const back = computed(() => (isParent.value ? `/parent/children/${childId.value}` : '/student/wrong-book'))

const f = reactive({ subjectId: '', questionType: '', masteryStatus: '', from: '', to: '' })
const showAnswers = ref(true)
const items = ref(null)
const loading = ref(false)
const error = ref('')
const childName = ref('')
const printedOn = today().label

const title = computed(() => {
  const subject = catalog.subjects.find((s) => String(s.id) === String(f.subjectId))?.name
  return `${isParent.value ? childName.value || '孩子' : auth.user?.nickname || ''}的错题本${subject ? ' · ' + subject : ''}`
})
const range = computed(() => (f.from || f.to ? `${f.from || '最早'} 至 ${f.to || '今天'}` : '全部时间'))

async function load() {
  error.value = ''
  loading.value = true
  try {
    const query = { subjectId: f.subjectId, from: f.from, to: f.to }
    if (!isParent.value) Object.assign(query, { questionType: f.questionType, masteryStatus: f.masteryStatus })
    const url = isParent.value ? `/parent/children/${childId.value}/wrong-questions/export` : '/student/wrong-questions/export'
    items.value = await http.get(url, query)
  } catch (e) {
    items.value = null
    error.value = e.code === 'SCOPE_HIDDEN' ? '孩子没有开放错题给家长查看。' : e.message
  } finally {
    loading.value = false
  }
}

function print() {
  window.print()
}

onMounted(async () => {
  await catalog.loadSubjects()
  if (isParent.value) {
    const kids = await http.get('/parent/children').catch(() => [])
    const kid = kids.find((k) => String(k.studentId) === String(childId.value))
    childName.value = kid ? kid.realName || kid.nickname : ''
  }
  load()
})
</script>

<template>
  <MobilePage title="打印错题" :back="back">
    <form class="filters no-print" novalidate @submit.prevent="load">
      <select v-model="f.subjectId" class="select" :class="{ wide: isParent }" aria-label="科目">
        <option value="">全部科目</option>
        <option v-for="s in catalog.subjects" :key="s.id" :value="s.id">{{ s.name }}</option>
      </select>
      <template v-if="!isParent">
        <select v-model="f.questionType" class="select" aria-label="题型">
          <option value="">全部题型</option>
          <option v-for="(v, k) in TYPE_LABEL" :key="k" :value="k">{{ v }}</option>
        </select>
        <select v-model="f.masteryStatus" class="select wide" aria-label="掌握情况">
          <option value="">全部掌握情况</option>
          <option v-for="(v, i) in MASTERY_LABEL" :key="i" :value="i">{{ v }}</option>
        </select>
      </template>
      <label class="date"><span class="muted small">从</span><input v-model="f.from" type="date" class="input" aria-label="录入从" /></label>
      <label class="date"><span class="muted small">到</span><input v-model="f.to" type="date" class="input" aria-label="录入到" /></label>
      <label class="check small"><input v-model="showAnswers" type="checkbox" /> 打印答案与解析（不勾选则留出作答空白，用来重做）</label>
      <div class="actions">
        <button class="btn btn--ghost btn--sm" type="submit" :disabled="loading">{{ loading ? '加载中…' : '按条件筛选' }}</button>
        <button class="btn btn--sm" type="button" :disabled="!items?.length" @click="print">打印 / 另存为 PDF</button>
      </div>
      <p class="muted small">在打印窗口里选“另存为 PDF”即可导出。一次最多 200 道，多了请缩小科目或时间范围。</p>
    </form>

    <p v-if="error" class="empty-note">{{ error }}</p>
    <p v-else-if="items && !items.length" class="empty-note">没有符合条件的错题。</p>

    <!-- 打印区域：A4 纸面 -->
    <article v-else-if="items" class="paper-sheet">
      <header class="print-head">
        <h1 class="serif">{{ title }}</h1>
        <p class="muted small">{{ range }} · 共 {{ items.length }} 道 · 打印于 {{ printedOn }}</p>
      </header>
      <section v-for="(w, i) in items" :key="w.id" class="q">
        <p class="q-meta small muted">
          {{ i + 1 }}. {{ w.subjectName || '未分科' }} · {{ TYPE_LABEL[w.questionType] || '—' }} · {{ w.kpName || w.chapter || '未标注' }}
          · 错 {{ w.repeatCount }} 次 · {{ MASTERY_LABEL[w.masteryStatus] }} · {{ monthDay(w.firstAt) }}录入
        </p>
        <p class="stem">{{ w.stem || '（未填写题干）' }}</p>
        <ul v-if="w.options?.length" class="opts">
          <li v-for="(o, j) in w.options" :key="j">{{ o }}</li>
        </ul>
        <AuthImage v-if="w.imageUrl && !isParent" :src="w.imageUrl" class="img" alt="错题原图" />
        <template v-if="showAnswers">
          <p class="ans small"><span class="muted">当时的答案</span> <span class="red-mark">{{ w.myAnswer || '（未记录）' }}</span>
            <span class="muted gap">正确答案</span> <b>{{ w.correctAnswer || '（未记录）' }}</b></p>
          <p v-if="w.analysis" class="analysis small"><span class="muted">解析</span> {{ w.analysis }}</p>
        </template>
        <div v-else class="blank" aria-hidden="true"><i /><i /><i /></div>
      </section>
    </article>
  </MobilePage>
</template>

<style scoped>
.filters {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  margin-bottom: 16px;
}

.filters .select,
.filters .input {
  height: 36px;
  font-size: 14px;
}

.date {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.date .input {
  flex: 1;
  min-width: 0;
}

.wide,
.check,
.filters > p,
.actions {
  grid-column: 1 / -1;
}

.check {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--ink-2);
}

.actions {
  margin-top: 0;
}

.filters > p {
  margin: 0;
}

/* 纸面：屏幕上是一张白纸，打印时铺满 A4 */
.paper-sheet {
  padding: 20px 18px;
  border: 1px solid var(--rule);
  background: #fff;
}

.print-head {
  margin-bottom: 14px;
  padding-bottom: 10px;
  border-bottom: 1.5px solid var(--ink);
}

.print-head h1 {
  font-size: 20px;
}

.print-head p {
  margin: 4px 0 0;
}

.q {
  padding: 12px 0;
  border-bottom: 1px solid var(--rule);
  break-inside: avoid;
}

.q-meta {
  margin: 0 0 4px;
}

.stem {
  margin: 0 0 6px;
  white-space: pre-wrap;
  line-height: 1.7;
}

.opts {
  margin: 0 0 6px;
  padding: 0;
  list-style: none;
}

.img {
  max-height: 220px;
  margin: 4px 0;
}

.ans,
.analysis {
  margin: 4px 0 0;
}

.gap {
  margin-left: 14px;
}

/* 重做用的书写横线：三行细线 */
.blank {
  margin-top: 6px;
}

.blank i {
  display: block;
  height: 24px;
  border-bottom: 1px solid var(--rule-strong);
}

@media print {
  .no-print,
  :global(.mhead) {
    display: none !important;
  }

  :global(body),
  :global(.student-shell),
  :global(.parent-shell) {
    max-width: none !important;
    background: #fff !important;
  }

  :global(.page) {
    padding: 0 !important;
  }

  .paper-sheet {
    padding: 0;
    border: 0;
  }

  @page {
    size: A4;
    margin: 16mm 14mm;
  }
}
</style>
