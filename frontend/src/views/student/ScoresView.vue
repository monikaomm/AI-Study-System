<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from 'vant'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import { monthDayTime } from '@/utils/format'

// UC-S-03 成绩查询：练习与作业的得分、分级、鼓励评语
const router = useRouter()
const type = ref('')
const data = ref(null)
const records = ref([])
const page = ref(1)
const loading = ref(false)
const SIZE = 20
const TYPES = [
  { v: '', label: '全部' },
  { v: 'PRACTICE', label: '练习' },
  { v: 'HOMEWORK', label: '作业' },
]

const trendMax = computed(() => 100)

async function load(reset = true) {
  if (reset) page.value = 1
  loading.value = true
  try {
    const r = await http.get('/student/scores', { type: type.value || undefined, page: page.value, size: SIZE })
    data.value = r
    records.value = reset ? r.records : [...records.value, ...r.records]
  } catch (e) {
    if (!reset) page.value-- // 加载更多失败时回退页码
    showToast(e.message)
  } finally {
    loading.value = false
  }
}

function open(s) {
  router.push(s.type === 'HOMEWORK' ? `/student/assignments/${s.paperId}` : `/student/practice/${s.paperId}`)
}

watch(type, () => load())
onMounted(load)
</script>

<template>
  <MobilePage title="我的成绩">
    <div v-ink class="seg">
      <button v-for="t in TYPES" :key="t.v" type="button" :class="{ on: type === t.v }" @click="type = t.v">{{ t.label }}</button>
    </div>

    <section v-if="data?.summary.count" class="sheet summary block">
      <div class="figures">
        <div><span class="big-num">{{ data.summary.count }}</span><span class="muted small">份已出分</span></div>
        <div><span class="big-num">{{ Math.round(data.summary.average) }}</span><span class="muted small">平均分</span></div>
        <div><span class="big-num">{{ Math.round(data.summary.best) }}</span><span class="muted small">最好</span></div>
      </div>
      <div v-if="data.summary.trend.length > 1" class="trend" aria-label="最近得分走势">
        <span v-for="(p, i) in data.summary.trend" :key="i" class="col">
          <i :style="{ height: Math.max(4, (p / trendMax) * 100) + '%' }" :class="{ low: p < 60 }" />
        </span>
      </div>
      <p v-if="data.summary.trend.length > 1" class="muted small trend-note">最近 {{ data.summary.trend.length }} 份（左旧右新）</p>
    </section>

    <p v-if="!loading && !records.length" class="empty-note">还没有交过练习或作业。做完一份，成绩就会出现在这里。</p>
    <ul v-else class="list-sheet">
      <li v-for="s in records" :key="s.paperId">
        <button type="button" class="row" @click="open(s)">
          <span class="stack">
            <span class="title">{{ s.title }}</span>
            <span class="muted small">{{ s.type === 'HOMEWORK' ? '作业' : '练习' }} · {{ monthDayTime(s.submitAt) }} · 对 {{ s.correct }} 题</span>
            <span class="comment small">{{ s.comment }}</span>
          </span>
          <span class="score">
            <span class="num big">{{ s.score }}<span class="muted small"> / {{ s.totalScore }}</span></span>
            <span class="tag" :class="{ 'tag--accent': s.level === 'EXCELLENT' || s.level === 'GOOD', 'tag--red': s.level === 'IMPROVE' }">{{ s.levelText }}</span>
          </span>
        </button>
      </li>
    </ul>
    <button v-if="data && records.length < data.total" class="btn btn--ghost btn--block more" type="button" :disabled="loading"
      @click="page++; load(false)">更早的成绩</button>
    <p class="muted small rule">分级按百分制：90 分以上优秀、75 分以上良好、60 分以上及格。作业里还有主观题没批完时显示“待批阅”，不计入平均。</p>
  </MobilePage>
</template>

<style scoped>
.figures {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
}

.figures > div {
  display: flex;
  flex-direction: column;
}

.figures > div + div {
  padding-left: 14px;
  border-left: 1px solid var(--rule);
}

/* 走势：细竖条，像本子边上的刻度 */
.trend {
  display: flex;
  align-items: flex-end;
  gap: 6px;
  height: 56px;
  margin-top: 14px;
  padding-bottom: 2px;
  border-bottom: 1px solid var(--rule);
}

.trend .col {
  display: flex;
  flex: 1;
  align-items: flex-end;
  height: 100%;
}

.trend i {
  width: 100%;
  background: var(--accent-wash);
  border-top: 2px solid var(--accent);
}

.trend i.low {
  border-top-color: var(--red);
}

.trend-note {
  margin: 4px 0 0;
}

.row {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  padding: 12px 0;
  border: 0;
  background: none;
  color: var(--ink);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.comment {
  color: var(--ink-2);
}

.score {
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  align-items: flex-end;
  gap: 4px;
}

.big {
  font-family: var(--font-serif);
  font-size: 20px;
}

.more {
  margin-top: 12px;
}

.rule {
  margin: 14px 0 0;
}
</style>
