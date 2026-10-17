<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import { showToast } from 'vant'
import { http } from '@/api/http'
import { useCatalogStore } from '@/stores/catalog'
import { TYPE_LABEL, MASTERY_LABEL, monthDay } from '@/utils/format'

const catalog = useCatalogStore()
const stats = ref(null)
const items = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const filters = reactive({ subjectId: '', questionType: '', masteryStatus: '', sort: 'newest' })
const SIZE = 20

async function load(reset = true) {
  if (reset) page.value = 1
  loading.value = true
  try {
    const r = await http.get('/student/wrong-questions', { ...filters, page: page.value, size: SIZE })
    items.value = reset ? r.records : [...items.value, ...r.records]
    total.value = r.total
  } catch (e) {
    showToast(e.message)
  } finally {
    loading.value = false
  }
}

function more() {
  page.value += 1
  load(false)
}

watch(filters, () => load(true))

onMounted(async () => {
  catalog.loadSubjects()
  http.get('/student/wrong-questions/stats').then((s) => (stats.value = s)).catch(() => {})
  load()
})
</script>

<template>
  <div class="page wb">
    <header class="top spread">
      <h1 class="serif">错题本</h1>
      <router-link to="/student/photo" class="small">拍照录题</router-link>
    </header>

    <section v-if="stats" class="summary sheet">
      <div>
        <span class="big-num">{{ stats.total }}</span>
        <span class="muted"> 道错题</span>
      </div>
      <p class="muted small by">
        <span v-for="s in stats.bySubject" :key="s.subjectId">{{ s.subjectName }} {{ s.cnt }}</span>
      </p>
    </section>

    <div class="filters">
      <select v-model="filters.subjectId" class="select" aria-label="科目">
        <option value="">全部科目</option>
        <option v-for="s in catalog.subjects" :key="s.id" :value="s.id">{{ s.name }}</option>
      </select>
      <select v-model="filters.questionType" class="select" aria-label="题型">
        <option value="">全部题型</option>
        <option v-for="(v, k) in TYPE_LABEL" :key="k" :value="k">{{ v }}</option>
      </select>
      <select v-model="filters.masteryStatus" class="select" aria-label="掌握情况">
        <option value="">全部掌握情况</option>
        <option v-for="(v, i) in MASTERY_LABEL" :key="i" :value="i">{{ v }}</option>
      </select>
      <select v-model="filters.sort" class="select" aria-label="排序">
        <option value="newest">最近录入</option>
        <option value="oldest">最早录入</option>
      </select>
    </div>

    <p v-if="!loading && !items.length" class="empty-note">
      {{ stats?.total ? '没有符合筛选条件的错题。' : '错题本还是空的。做题答错会自动收进来，也可以拍照录入。' }}
    </p>
    <ul v-else class="list-sheet">
      <li v-for="w in items" :key="w.id">
        <router-link :to="`/student/wrong-book/${w.id}`" class="row">
          <span class="stack">
            <span class="stem">{{ w.stem || '（未填写题干）' }}</span>
            <span class="muted small">
              {{ w.subjectName || '未分科' }} · {{ TYPE_LABEL[w.questionType] || '—' }} · {{ w.chapter }} · {{ MASTERY_LABEL[w.masteryStatus] }}
              <template v-if="w.repeatCount > 1"> · <span class="red-count">错 {{ w.repeatCount }} 次</span></template>
            </span>
          </span>
          <span class="muted small date">{{ monthDay(w.firstAt) }}</span>
        </router-link>
      </li>
    </ul>
    <button v-if="items.length < total" class="btn btn--ghost btn--block more" type="button" :disabled="loading" @click="more">
      {{ loading ? '加载中…' : `再看 ${Math.min(SIZE, total - items.length)} 道` }}
    </button>
  </div>
</template>

<style scoped>
.top {
  padding: 20px 0 14px;
}

.top h1 {
  font-size: 24px;
}

.summary {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 14px;
}

.by {
  display: flex;
  gap: 10px;
  margin: 0;
}

.filters {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  margin-bottom: 14px;
}

.filters .select {
  height: 36px;
  font-size: 14px;
}

.row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 0;
  color: var(--ink);
}

.row:hover {
  text-decoration: none;
}

.row:hover .stem {
  color: var(--accent);
}

.stem {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

.date {
  flex-shrink: 0;
}

.red-count {
  color: var(--red);
}

.more {
  margin-top: 12px;
}
</style>
