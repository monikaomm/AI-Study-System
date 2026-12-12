<script setup>
import { onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { showConfirmDialog, showToast } from 'vant'
import { http } from '@/api/http'
import { useCatalogStore, kpOptions } from '@/stores/catalog'

const router = useRouter()
const catalog = useCatalogStore()
const subjectId = ref('')
const kpId = ref('')
const kps = ref([])
const count = ref(5)
const starting = ref(false)
const needGrade = ref(false)
const grade = ref('')
const error = ref('')

watch(subjectId, async (v) => {
  kpId.value = ''
  kps.value = []
  if (!v) return
  try {
    const list = await catalog.loadKps(v)
    if (subjectId.value === v) kps.value = kpOptions(list)
  } catch (e) {
    if (subjectId.value === v) showToast(e.message)
  }
})

function step(d) {
  const current = Number.isFinite(count.value) ? Math.trunc(count.value) : 0
  count.value = Math.min(50, Math.max(1, current + d))
}

function normalizeCount() {
  if (Number.isInteger(count.value)) step(0)
}

async function start(allowFewer = false) {
  error.value = ''
  if (!subjectId.value) return (error.value = '请选择科目')
  if (!Number.isInteger(count.value) || count.value < 1 || count.value > 50) {
    error.value = '请输入 1~50 之间的整数题量'
    return
  }
  starting.value = true
  try {
    const paper = await http.post('/student/practice', {
      subjectId: Number(subjectId.value),
      kpId: kpId.value ? Number(kpId.value) : null,
      count: count.value,
      allowFewer,
    })
    router.push(`/student/practice/${paper.paperId}`)
  } catch (e) {
    if (e.code === 'INSUFFICIENT_QUESTIONS') {
      try {
        await showConfirmDialog({ title: '题目不够', message: e.message, confirmButtonText: `做 ${e.data} 题` })
        return start(true)
      } catch {
        return
      }
    }
    if (e.code === 'PROFILE_INCOMPLETE') needGrade.value = true
    error.value = e.message
  } finally {
    starting.value = false
  }
}

async function saveGrade() {
  if (!grade.value.trim()) return showToast('请填写年级')
  try {
    await http.put('/student/profile', { grade: grade.value.trim() })
    needGrade.value = false
    error.value = ''
    showToast('已保存')
  } catch (e) {
    showToast(e.message)
  }
}

onMounted(() => catalog.loadSubjects())
</script>

<template>
  <div class="page">
    <header class="top">
      <h1 class="serif">练习</h1>
      <p class="muted small">自主练习只抽取可即时判分的客观题，做错的题自动收进错题本。主观题由老师在作业中布置和批阅。</p>
    </header>

    <div class="sheet">
      <label class="form-row">
        <span class="label">科目</span>
        <select v-model="subjectId" class="select">
          <option value="">请选择</option>
          <option v-for="s in catalog.subjects" :key="s.id" :value="s.id">{{ s.name }}</option>
        </select>
      </label>
      <label class="form-row">
        <span class="label">知识点（选章节会包含其下小节）</span>
        <select v-model="kpId" class="select" :disabled="!subjectId">
          <option value="">整个科目</option>
          <option v-for="k in kps" :key="k.id" :value="k.id">{{ k.label }}</option>
        </select>
      </label>
      <div class="form-row">
        <span class="label">题量（1~50）</span>
        <div class="stepper">
          <button type="button" aria-label="减少" @click="step(-1)">−</button>
          <input v-model.number="count" class="input num" type="number" min="1" max="50" step="1" @change="normalizeCount" />
          <button type="button" aria-label="增加" @click="step(1)">+</button>
        </div>
      </div>

      <p v-if="error" class="err small">{{ error }}</p>
      <div v-if="needGrade" class="grade">
        <input v-model="grade" class="input" placeholder="如：八年级" maxlength="16" />
        <button class="btn btn--sm" type="button" @click="saveGrade">保存年级</button>
      </div>

      <button class="btn btn--block" type="button" :disabled="starting" @click="start()">{{ starting ? '抽题中…' : '开始练习' }}</button>
    </div>
  </div>
</template>

<style scoped>
.top {
  padding: 20px 0 14px;
}

.top h1 {
  font-size: 24px;
}

.top p {
  margin: 4px 0 0;
}

.stepper {
  display: flex;
  gap: 8px;
  width: 180px;
}

.stepper button {
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  border: 1px solid var(--rule-strong);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink);
  font-size: 18px;
  cursor: pointer;
}

.stepper .input {
  text-align: center;
}

.err {
  margin: 0 0 10px;
  color: var(--red);
}

.grade {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
</style>
