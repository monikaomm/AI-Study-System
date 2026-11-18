<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { showToast } from 'vant'
import { http } from '@/api/http'
import { useCatalogStore, kpOptions } from '@/stores/catalog'
import MobilePage from '@/components/MobilePage.vue'
import AskAi from '@/components/AskAi.vue'
import QaAnswer from '@/components/QaAnswer.vue'

// UC-S-13：按知识点问 AI + 我的答疑记录（针对某道错题的提问在错题详情里）
const catalog = useCatalogStore()
const subjectId = ref('')
const kpId = ref('')
const kps = ref([])
const kpChoices = computed(() => kpOptions(kps.value))
const records = ref([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)
const SIZE = 20

watch(subjectId, async (v) => {
  kpId.value = ''
  kps.value = v ? await catalog.loadKps(v) : []
})

async function load(reset = true) {
  if (reset) page.value = 1
  loading.value = true
  try {
    const r = await http.get('/student/qa', { page: page.value, size: SIZE })
    records.value = reset ? r.records : [...records.value, ...r.records]
    total.value = r.total
  } catch (e) {
    if (!reset) page.value-- // 加载更多失败时回退页码
    showToast(e.message)
  } finally {
    loading.value = false
  }
}

async function retry(q) {
  try {
    Object.assign(q, await http.post(`/student/qa/${q.id}/retry`))
  } catch (e) {
    showToast(e.message)
  }
}

onMounted(async () => {
  const subjects = await catalog.loadSubjects()
  if (subjects.length) subjectId.value = subjects[0].id
  load()
})
</script>

<template>
  <MobilePage title="AI 答疑">
    <section class="block">
      <h2 class="section-title">问一个知识点</h2>
      <div class="pick">
        <select v-model="subjectId" class="select" aria-label="科目">
          <option v-for="s in catalog.subjects" :key="s.id" :value="s.id">{{ s.name }}</option>
        </select>
        <select v-model="kpId" class="select" aria-label="知识点">
          <option value="" disabled>选择知识点</option>
          <option v-for="k in kpChoices" :key="k.id" :value="k.id">{{ k.label }}</option>
        </select>
      </div>
      <AskAi v-if="kpId" :key="kpId" :target="{ kpId: Number(kpId) }" placeholder="想弄明白什么？（不超过 500 字）" @answered="load()" />
      <p v-else class="muted small">先选知识点。针对某道错题提问，请在错题详情里点“问 AI”。</p>
      <p class="muted small rule">AI 回答仅供参考；你的提问和回答，家长在你开放“答疑记录”后可以查看（不能回复）。</p>
    </section>

    <section class="block">
      <h2 class="section-title">我的答疑记录</h2>
      <p v-if="!loading && !records.length" class="empty-note">还没有提过问题。</p>
      <ul v-else class="list-sheet">
        <li v-for="q in records" :key="q.id">
          <QaAnswer :qa="q">
            <template #retry><button type="button" class="link-btn small" @click="retry(q)">重发</button></template>
          </QaAnswer>
        </li>
      </ul>
      <button v-if="records.length < total" class="btn btn--ghost btn--block more" type="button" :disabled="loading"
        @click="page++; load(false)">更早的记录</button>
    </section>
  </MobilePage>
</template>

<style scoped>
.pick {
  display: grid;
  grid-template-columns: 1fr 1.4fr;
  gap: 8px;
  margin-bottom: 10px;
}

.pick .select {
  height: 36px;
  font-size: 14px;
}

.rule {
  margin: 10px 0 0;
}

.more {
  margin-top: 12px;
}
</style>
