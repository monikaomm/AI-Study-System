<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { showToast, showConfirmDialog } from 'vant'
import { http } from '@/api/http'
import AppIcon from '@/components/AppIcon.vue'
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
const MAX_PICK = 50 // 后端单次批量删除上限

// 多选：批量删除（≤50）/ 选两道合并
const picking = ref(false)
const picked = ref([])
const busy = ref(false)
const mergeSheet = ref(false)
const pickedItems = computed(() => picked.value.map((id) => items.value.find((w) => w.id === id)).filter(Boolean))
const mergeActions = computed(() => pickedItems.value.map((w) => ({
  name: clip(w.stem || '（未填写题干）', 22),
  subname: `${w.subjectName || '未分科'} · 错 ${w.repeatCount} 次 · ${monthDay(w.firstAt)}录入`,
  id: w.id,
})))

function clip(text, n) {
  return text.length > n ? text.slice(0, n) + '…' : text
}

function loadStats() {
  http.get('/student/wrong-questions/stats').then((s) => (stats.value = s)).catch(() => {})
}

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

function togglePicking() {
  picking.value = !picking.value
  picked.value = []
}

function togglePick(id) {
  const i = picked.value.indexOf(id)
  if (i >= 0) picked.value.splice(i, 1)
  else if (picked.value.length >= MAX_PICK) showToast(`一次最多选 ${MAX_PICK} 道`)
  else picked.value.push(id)
}

function afterChange(message) {
  showToast(message)
  picking.value = false
  picked.value = []
  loadStats()
  load(true)
}

async function removePicked() {
  const n = picked.value.length
  try {
    await showConfirmDialog({ title: `删除 ${n} 道错题`, message: '删除后 30 天内可以在回收站恢复。', confirmButtonText: '删除' })
  } catch {
    return
  }
  busy.value = true
  try {
    const r = await http.post('/student/wrong-questions/batch-delete', { ids: picked.value })
    afterChange(`已删除 ${r.deleted} 道`)
  } catch (e) {
    showToast(e.message)
  } finally {
    busy.value = false
  }
}

/** 选中的两道里保留 target，另一道并入；题干差异大时后端返回 409，确认后带 confirm 重试 */
async function merge(action) {
  mergeSheet.value = false
  const targetId = action.id
  const sourceId = picked.value.find((id) => id !== targetId)
  busy.value = true
  try {
    try {
      await http.post('/student/wrong-questions/merge', { targetId, sourceId, confirm: false })
    } catch (e) {
      if (e.status !== 409 || e.code !== 'MERGE_NEEDS_CONFIRM') throw e
      try {
        await showConfirmDialog({ title: '合并错题', message: e.message, confirmButtonText: '仍然合并' })
      } catch {
        return
      }
      await http.post('/student/wrong-questions/merge', { targetId, sourceId, confirm: true })
    }
    afterChange('已合并，答错次数已累加')
  } catch (e) {
    showToast(e.message)
  } finally {
    busy.value = false
  }
}

watch(filters, () => load(true))

onMounted(async () => {
  catalog.loadSubjects()
  loadStats()
  load()
})
</script>

<template>
  <div class="page wb">
    <header class="top spread">
      <h1 class="serif">错题本</h1>
      <span class="top-links small">
        <button v-if="items.length" type="button" class="link-btn" @click="togglePicking">{{ picking ? '完成' : '选择' }}</button>
        <router-link v-if="!picking" to="/student/wrong-book/print">打印</router-link>
        <router-link v-if="!picking" to="/student/wrong-book/trash">回收站</router-link>
        <router-link v-if="!picking" to="/student/photo">拍照录题</router-link>
      </span>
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
        <component
          :is="picking ? 'button' : 'router-link'"
          v-bind="picking ? { type: 'button', 'aria-pressed': picked.includes(w.id) } : { to: `/student/wrong-book/${w.id}` }"
          class="row"
          :class="{ pick: picking }"
          @click="picking && togglePick(w.id)"
        >
          <span v-if="picking" class="box" :class="{ on: picked.includes(w.id) }">
            <AppIcon v-if="picked.includes(w.id)" name="check" :size="14" />
          </span>
          <span class="stack">
            <span class="stem">{{ w.stem || '（未填写题干）' }}</span>
            <span class="muted small">
              {{ w.subjectName || '未分科' }} · {{ TYPE_LABEL[w.questionType] || '—' }} · {{ w.chapter }} · {{ MASTERY_LABEL[w.masteryStatus] }}
              <template v-if="w.repeatCount > 1"> · <span class="red-count">错 {{ w.repeatCount }} 次</span></template>
            </span>
          </span>
          <span class="muted small date">{{ monthDay(w.firstAt) }}</span>
        </component>
      </li>
    </ul>
    <button v-if="items.length < total" class="btn btn--ghost btn--block more" type="button" :disabled="loading" @click="more">
      {{ loading ? '加载中…' : `再看 ${Math.min(SIZE, total - items.length)} 道` }}
    </button>

    <div v-if="picking" class="pick-bar">
      <span class="small">已选 <b class="num">{{ picked.length }}</b> 道<span class="muted">（最多 {{ MAX_PICK }}）</span></span>
      <button class="btn btn--ghost btn--sm" type="button" :disabled="busy || picked.length !== 2" @click="mergeSheet = true">合并</button>
      <button class="btn btn--danger btn--sm" type="button" :disabled="busy || !picked.length" @click="removePicked">删除</button>
    </div>

    <van-action-sheet
      v-model:show="mergeSheet"
      title="保留哪一道？"
      description="另一道并入保留的这道，答错次数累加，原图与错因以保留的这道为准"
      :actions="mergeActions"
      cancel-text="取消"
      close-on-click-action
      @select="merge"
    />
  </div>
</template>

<style scoped>
.top {
  padding: 20px 0 14px;
}

.top h1 {
  font-size: 24px;
}

.top-links {
  display: flex;
  gap: 14px;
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

/* 多选时整行是按钮 */
.row.pick {
  width: 100%;
  border: 0;
  background: none;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.box {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 18px;
  height: 18px;
  border: 1.5px solid var(--rule-strong);
  border-radius: 2px;
  color: var(--accent);
}

.box.on {
  border-color: var(--accent);
}

/* 多选操作条：贴在底部导航上方 */
.pick-bar {
  position: sticky;
  bottom: calc(50px + env(safe-area-inset-bottom));
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 12px calc(-1 * var(--gutter)) -32px;
  padding: 10px var(--gutter);
  border-top: 1px solid var(--rule);
  background: var(--paper);
}

.pick-bar > span {
  flex: 1;
}

.pick-bar b {
  font-weight: 600;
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
