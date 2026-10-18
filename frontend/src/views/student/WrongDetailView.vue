<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { showToast, showConfirmDialog } from 'vant'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import AuthImage from '@/components/AuthImage.vue'
import AskAi from '@/components/AskAi.vue'
import { useCatalogStore, kpOptions } from '@/stores/catalog'
import { TYPE_LABEL, MASTERY_LABEL, monthDay, mastery } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const w = ref(null)
const error = ref('')
const REASONS = ['概念不清', '计算失误', '审题错误', '其他']
const SOURCE = { PHOTO: '拍照录入', EXAM: '做题答错', MANUAL: '手动录入' }

// 改知识点：已分科的错题只能在本科目里选；未分科的先选科目
const catalog = useCatalogStore()
const editingKp = ref(false)
const kpSubjectId = ref('')
const kpId = ref('')
const kpList = ref([])
const savingKp = ref(false)
const kpChoices = computed(() => kpOptions(kpList.value))

async function startEditKp() {
  editingKp.value = true
  kpSubjectId.value = w.value.subjectId || ''
  kpId.value = w.value.kpId || ''
  catalog.loadSubjects().catch((e) => showToast(e.message))
  await loadKpList()
}

async function loadKpList() {
  try {
    kpList.value = kpSubjectId.value ? await catalog.loadKps(kpSubjectId.value) : []
  } catch (e) {
    showToast(e.message)
  }
}

watch(kpSubjectId, (v, old) => {
  if (old === undefined || !editingKp.value) return
  if (v !== w.value.subjectId) kpId.value = ''
  loadKpList()
})

async function saveKp() {
  if (!kpId.value) return showToast('请选择知识点')
  savingKp.value = true
  try {
    w.value = await http.put(`/student/wrong-questions/${w.value.id}/knowledge-point`, { kpId: Number(kpId.value) })
    editingKp.value = false
    showToast('已修改，分类统计已更新')
  } catch (e) {
    showToast(e.message)
  } finally {
    savingKp.value = false
  }
}

// 练一练（UC-S-06）：重做原题 / 练同类题，都是一张自主练习卷，交卷后掌握度自动回写
const starting = ref('')
const redoBlocked = computed(() => {
  if (!w.value) return ''
  if (!w.value.questionId) return '拍照录入的题，题库里没有原题，不能直接重做'
  if (w.value.questionRemoved) return '原题已下架，不能直接重做'
  if (w.value.questionType === 'SUBJECTIVE') return '主观题要老师批阅，不能自己重做'
  return ''
})

async function practise(mode) {
  starting.value = mode
  try {
    const url = `/student/wrong-questions/${w.value.id}/${mode}` + (mode === 'similar' ? '?count=3' : '')
    const paper = await http.post(url)
    if (mode === 'similar' && paper.questionCount < 3) showToast(`这个知识点只找到 ${paper.questionCount} 道其他题`)
    router.push({ path: `/student/practice/${paper.paperId}`, query: { wrong: w.value.id, mode } })
  } catch (e) {
    showToast(e.message)
  } finally {
    starting.value = ''
  }
}

async function load() {
  try {
    w.value = await http.get(`/student/wrong-questions/${route.params.id}`)
  } catch (e) {
    error.value = e.message
  }
}

async function setReason(r) {
  try {
    w.value = await http.put(`/student/wrong-questions/${w.value.id}/reason`, { wrongReason: r })
  } catch (e) {
    showToast(e.message)
  }
}

async function remove() {
  try {
    await showConfirmDialog({ title: '删除这道错题', message: '删除后 30 天内可以恢复。', confirmButtonText: '删除' })
  } catch {
    return
  }
  try {
    await http.post('/student/wrong-questions/batch-delete', { ids: [w.value.id] })
    showToast('已删除')
    router.replace('/student/wrong-book')
  } catch (e) {
    showToast(e.message)
  }
}

onMounted(load)
</script>

<template>
  <MobilePage title="错题详情">
    <p v-if="error" class="empty-note">{{ error }}</p>
    <template v-else-if="w">
      <div class="tags">
        <span class="tag">{{ w.subjectName || '未分科' }}</span>
        <span class="tag">{{ TYPE_LABEL[w.questionType] || '未标题型' }}</span>
        <span class="tag">{{ w.kpName || w.chapter }}</span>
        <span class="tag">{{ SOURCE[w.source] }}</span>
      </div>

      <article class="sheet paper">
        <p class="stem">{{ w.stem }}</p>
        <ul v-if="w.options?.length" class="opts">
          <li v-for="(o, i) in w.options" :key="i">{{ o }}</li>
        </ul>
        <AuthImage v-if="w.imageUrl" :src="w.imageUrl" class="img" alt="错题原图" />
        <p v-if="w.questionRemoved" class="muted small">原题已下架，这里显示的是收录时的题干。</p>

        <div class="answers">
          <p><span class="muted">我的答案</span><span class="red-mark">{{ w.myAnswer || '（未记录）' }}</span></p>
          <p><span class="muted">正确答案</span><span class="correct">{{ w.correctAnswer || '（未记录）' }}</span></p>
        </div>
        <div v-if="w.analysis" class="analysis">
          <p class="muted small">解析</p>
          <p>{{ w.analysis }}</p>
        </div>
      </article>

      <section class="block meta">
        <div class="spread">
          <span class="muted small">掌握情况</span>
          <span>{{ MASTERY_LABEL[w.masteryStatus] }} · <span class="num">{{ mastery(w.mastery) }}</span></span>
        </div>
        <div class="spread">
          <span class="muted small">答错次数</span>
          <span :class="{ red: w.repeatCount > 1 }">{{ w.repeatCount }} 次</span>
        </div>
        <div class="spread">
          <span class="muted small">首次录入</span>
          <span>{{ monthDay(w.firstAt) }}</span>
        </div>
      </section>

      <section class="block">
        <h2 class="section-title">
          问 AI
          <router-link class="more" to="/student/qa">全部答疑记录</router-link>
        </h2>
        <AskAi :target="{ wrongQuestionId: w.id }" />
      </section>

      <section class="block">
        <h2 class="section-title">练一练</h2>
        <div class="practise">
          <button class="btn btn--sm" type="button" :disabled="!!redoBlocked || !!starting" @click="practise('redo')">
            {{ starting === 'redo' ? '出题中…' : '重做这道题' }}
          </button>
          <button class="btn btn--ghost btn--sm" type="button" :disabled="!w.kpId || !!starting" @click="practise('similar')">
            {{ starting === 'similar' ? '出题中…' : '练 3 道同类题' }}
          </button>
        </div>
        <p class="muted small hint">
          <template v-if="redoBlocked">{{ redoBlocked }}；可以练同类题。</template>
          <template v-else-if="!w.kpId">先在下面标注知识点，才能找同类题。</template>
          <template v-else>重做答对，掌握度 +0.3（到 0.8 算已掌握）；答错，答错次数 +1。同类题计入这个知识点的正确率。</template>
        </p>
      </section>

      <section class="block">
        <h2 class="section-title">
          知识点
          <button class="more link-btn" type="button" @click="editingKp ? (editingKp = false) : startEditKp()">{{ editingKp ? '取消' : '修改' }}</button>
        </h2>
        <p v-if="!editingKp" class="kp">
          {{ w.kpName || '未标注知识点' }}<span v-if="w.chapter" class="muted small"> · {{ w.chapter }}</span>
        </p>
        <div v-else class="kp-edit">
          <select v-model="kpSubjectId" class="select" aria-label="科目" :disabled="!!w.subjectId">
            <option value="" disabled>选择科目</option>
            <option v-for="s in catalog.subjects" :key="s.id" :value="s.id">{{ s.name }}</option>
          </select>
          <select v-model="kpId" class="select" aria-label="知识点" :disabled="!kpChoices.length">
            <option value="" disabled>{{ kpSubjectId ? '选择知识点' : '先选科目' }}</option>
            <option v-for="k in kpChoices" :key="k.id" :value="k.id">{{ k.label }}</option>
          </select>
          <p v-if="w.subjectId" class="muted small">只能改成本科目（{{ w.subjectName }}）下的知识点，章节会跟着更新。</p>
          <button class="btn btn--sm" type="button" :disabled="savingKp || !kpId || kpId === w.kpId" @click="saveKp">保存</button>
        </div>
      </section>

      <section class="block">
        <h2 class="section-title">错因</h2>
        <div class="reasons">
          <button v-for="r in REASONS" :key="r" type="button" class="reason" :class="{ on: w.wrongReason === r }" @click="setReason(r)">{{ r }}</button>
        </div>
      </section>

      <button class="btn btn--danger btn--block" type="button" @click="remove">删除这道错题</button>
    </template>
  </MobilePage>
</template>

<style scoped>
.tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 12px;
}

.paper {
  margin-bottom: 20px;
}

.stem {
  margin: 0 0 10px;
  font-size: 16px;
  line-height: 1.7;
  white-space: pre-wrap;
}

.opts {
  margin: 0 0 10px;
  padding: 0;
  list-style: none;
  color: var(--ink-2);
}

.img {
  max-height: 260px;
  margin: 8px 0;
  object-fit: contain;
}

.answers {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--rule-strong);
}

.answers p {
  display: flex;
  gap: 14px;
  margin: 4px 0;
}

.analysis {
  margin-top: 10px;
}

.analysis p {
  margin: 0 0 2px;
}

.meta .spread {
  padding: 8px 0;
  border-bottom: 1px solid var(--rule);
}

.red {
  color: var(--red);
}

.kp {
  margin: 0;
}

.practise {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.hint {
  margin: 8px 0 0;
}

.kp-edit {
  display: grid;
  gap: 8px;
}

.kp-edit p {
  margin: 0;
}

.kp-edit .btn {
  justify-self: start;
}

.reasons {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
}

.reason {
  height: 36px;
  border: 1px solid var(--rule-strong);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink-2);
  font-size: 14px;
  cursor: pointer;
}

.reason.on {
  border-color: var(--accent);
  background: var(--accent-wash);
  color: var(--accent);
}
</style>
