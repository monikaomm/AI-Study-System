<script setup>
/**
 * 整卷识别：老师拍一张试卷 → 识别成多道题 → 勾选确认 → 写进班级题库。
 *
 * 识别结果只在这里停留，不入库：模型会认错字、把页眉当题干，
 * 必须让老师看一眼再决定。默认全选，但每道题都能改。
 */
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { http } from '@/api/http'
import { useCatalogStore, kpOptions } from '@/stores/catalog'

const router = useRouter()
const catalog = useCatalogStore()

const classes = ref([])
const clazzId = ref(null)
const subjectId = ref(null)
const kps = ref([])

const file = ref(null)
const preview = ref('')
const scanning = ref(false)
const importing = ref(false)
const notice = ref('')
const error = ref('')
const drafts = ref([])

const TYPES = [
  { value: 'CHOICE', label: '单选' },
  { value: 'MULTI', label: '多选' },
  { value: 'FILL', label: '填空' },
  { value: 'SUBJECTIVE', label: '解答' },
]

const kpChoices = computed(() => kpOptions(kps.value))
const picked = computed(() => drafts.value.filter((d) => d.selected))
const clazz = computed(() => classes.value.find((c) => c.id === clazzId.value))

function resetDrafts() {
  drafts.value = []
  notice.value = ''
  error.value = ''
}

async function loadKps() {
  if (!subjectId.value) {
    kps.value = []
    return
  }
  kps.value = await catalog.loadKps(subjectId.value)
}

function onSubjectChange() {
  loadKps()
}

async function onPick(event) {
  const f = event.target.files?.[0]
  if (!f) return
  if (!/^image\/(jpeg|png|webp)$/.test(f.type)) {
    error.value = '只支持 jpg / png / webp 图片'
    return
  }
  file.value = f
  preview.value = URL.createObjectURL(f)
  resetDrafts()
  await scan()
}

async function scan() {
  if (!file.value || !clazzId.value) {
    error.value = '请先选择班级和图片'
    return
  }
  scanning.value = true
  error.value = ''
  notice.value = ''
  drafts.value = []
  try {
    const fd = new FormData()
    fd.append('file', file.value)
    const res = await http.upload(`/teacher/classes/${clazzId.value}/questions/paper-scan`, fd)
    notice.value = res.notice || ''
    drafts.value = (res.questions || []).map((q) => ({
      selected: true,
      stem: q.stem || '',
      options: q.options || [],
      answer: q.answer || '',
      analysis: q.analysis || '',
      type: q.type || 'SUBJECTIVE',
      difficulty: 3,
      kpId: guessKp(q.kpName),
      kpName: q.kpName || '',
    }))
    if (!drafts.value.length && !notice.value) notice.value = '没识别出题目，换一张更清晰的图片试试'
  } catch (e) {
    error.value = e.message
  } finally {
    scanning.value = false
  }
}

/** 模型给的是知识点名称：能在当前科目里对上就自动选中，对不上留给老师手选 */
function guessKp(name) {
  if (!name) return null
  const hit = kpChoices.value.find((k) => k.label.trim() === name.trim())
    || kpChoices.value.find((k) => k.label.includes(name) || name.includes(k.label.trim()))
  return hit ? hit.id : null
}

function toggleAll(on) {
  drafts.value.forEach((d) => (d.selected = on))
}

async function importAll() {
  if (!picked.value.length) {
    error.value = '请至少勾选一道题'
    return
  }
  const missing = picked.value.find((d) => !d.kpId)
  if (missing) {
    const index = drafts.value.indexOf(missing) + 1
    error.value = `第 ${index} 题还没选知识点（红色下拉框），选了才能导入`
    return
  }
  importing.value = true
  error.value = ''
  try {
    const body = picked.value.map((d) => ({
      kpId: d.kpId,
      type: d.type,
      difficulty: d.difficulty,
      stem: d.stem.trim(),
      options: d.type === 'CHOICE' || d.type === 'MULTI' ? d.options : null,
      answer: d.answer.trim(),
      analysis: d.analysis.trim() || null,
      confirmDuplicate: false,
    }))
    const created = await http.post(`/teacher/classes/${clazzId.value}/questions/batch`, body)
    router.push({ path: '/teacher/questions', query: { clazzId: clazzId.value, imported: created.length } })
  } catch (e) {
    error.value = e.message
  } finally {
    importing.value = false
  }
}

function addOption(d) {
  if (d.options.length < 6) d.options.push('')
}

function removeOption(d, i) {
  d.options.splice(i, 1)
}

onMounted(async () => {
  classes.value = await http.get('/teacher/classes')
  if (classes.value.length) {
    clazzId.value = classes.value[0].id
    await catalog.loadSubjects()
    subjectId.value = classes.value[0].subjectId || catalog.subjects[0]?.id || null
    await loadKps()
  }
})
</script>

<template>
  <div class="page scan">
    <header class="page-head">
      <div>
        <h1 class="serif">拍照导入试卷</h1>
      </div>
      <button class="btn btn--ghost btn--sm" type="button" @click="router.push('/teacher/questions')">返回题库</button>
    </header>

    <section class="setup">
      <label class="inline">
        <span>班级</span>
        <select v-model="clazzId" class="input">
          <option v-for="c in classes" :key="c.id" :value="c.id">{{ c.name }}</option>
        </select>
      </label>
      <label class="inline">
        <span>科目</span>
        <select v-model="subjectId" class="input" @change="onSubjectChange">
          <option v-for="s in catalog.subjects" :key="s.id" :value="s.id">{{ s.name }}</option>
        </select>
      </label>
      <span v-if="clazz && clazz.subjectId" class="hint">本班默认科目：{{ catalog.subjects.find((s) => s.id === clazz.subjectId)?.name || '—' }}</span>
    </section>

    <label class="drop" :class="{ busy: scanning }">
      <input type="file" accept="image/jpeg,image/png,image/webp" hidden @change="onPick" />
      <img v-if="preview" :src="preview" alt="试卷预览" class="preview" />
      <span v-else class="drop-text">
        点这里拍照或选择试卷图片
        <small>整页拍，光线足一点，题目会一次性识别出来</small>
      </span>
      <span v-if="scanning" class="mask">识别中…</span>
    </label>

    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-else-if="notice" class="notice">{{ notice }}</p>

    <template v-if="drafts.length">
      <section class="bar">
        <span class="muted small">识别到 {{ drafts.length }} 道，已选 {{ picked.length }} 道</span>
        <span class="bar-actions">
          <button class="link-btn small" type="button" @click="toggleAll(true)">全选</button>
          <button class="link-btn small" type="button" @click="toggleAll(false)">全不选</button>
        </span>
      </section>

      <article v-for="(d, i) in drafts" :key="i" class="draft" :class="{ off: !d.selected }">
        <header class="draft-head">
          <label class="tick">
            <input v-model="d.selected" type="checkbox" />
            第 {{ i + 1 }} 题
          </label>
          <span class="badges">
            <select v-model="d.type" class="mini">
              <option v-for="t in TYPES" :key="t.value" :value="t.value">{{ t.label }}</option>
            </select>
            <select v-model="d.difficulty" class="mini">
              <option v-for="n in 5" :key="n" :value="n">难度 {{ n }}</option>
            </select>
            <select v-model="d.kpId" class="mini kp" :class="{ unset: !d.kpId }">
              <option :value="null" disabled>{{ d.kpName || '选择知识点' }}</option>
              <option v-for="k in kpChoices" :key="k.id" :value="k.id">{{ k.label }}</option>
            </select>
          </span>
        </header>

        <textarea v-model="d.stem" class="input area" rows="3" placeholder="题干" />

        <div v-if="d.type === 'CHOICE' || d.type === 'MULTI'" class="options">
          <label v-for="(o, oi) in d.options" :key="oi" class="option-row">
            <span class="letter">{{ 'ABCDEF'[oi] }}</span>
            <input v-model="d.options[oi]" class="input" />
            <button class="link-btn small" type="button" @click="removeOption(d, oi)">删</button>
          </label>
          <button v-if="d.options.length < 6" class="link-btn small" type="button" @click="addOption(d)">加选项</button>
        </div>

        <label class="sub">
          <span>答案</span>
          <input v-model="d.answer" class="input" placeholder="识别不到就自己填" />
        </label>
        <label class="sub">
          <span>解析</span>
          <textarea v-model="d.analysis" class="input area" rows="2" placeholder="选填" />
        </label>
      </article>

      <footer class="submit-bar">
        <button class="btn" type="button" :disabled="importing || !picked.length" @click="importAll">
          {{ importing ? '导入中…' : `导入 ${picked.length} 道到题库` }}
        </button>
      </footer>
    </template>
  </div>
</template>

<style scoped>
.scan {
  max-width: 760px;
}

.setup {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 16px;
  margin-bottom: 14px;
}

.inline {
  display: inline-flex;
  align-items: center;
  flex-shrink: 0;
  gap: 8px;
  white-space: nowrap;
  font-size: 13px;
  color: var(--ink-3);
}

.hint {
  font-size: 12px;
  color: var(--ink-3);
}

.input {
  padding: 0 10px;
  height: 34px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink);
  font: inherit;
  font-size: 13px;
}

.area {
  height: auto;
  padding: 8px 10px;
  line-height: 1.6;
  resize: vertical;
}

.drop {
  position: relative;
  display: grid;
  place-items: center;
  min-height: 160px;
  padding: 16px;
  border: 1px dashed var(--rule-strong);
  border-radius: var(--radius);
  background: var(--sheet);
  cursor: pointer;
  overflow: hidden;
}

.drop.busy {
  cursor: progress;
}

.preview {
  max-width: 100%;
  max-height: 220px;
  object-fit: contain;
}

.drop-text {
  display: grid;
  gap: 6px;
  justify-items: center;
  color: var(--ink-2);
  font-size: 14px;
}

.drop-text small {
  color: var(--ink-3);
  font-size: 12px;
}

.mask {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  background: rgba(250, 248, 244, 0.72);
  color: var(--ink);
  font-size: 14px;
}

.bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 18px 0 10px;
}

.bar-actions {
  display: flex;
  gap: 12px;
}

.draft {
  padding: 14px;
  margin-bottom: 12px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.draft.off {
  opacity: 0.55;
}

.draft-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

.tick {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: var(--ink-2);
}

.badges {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 6px;
}

.mini {
  height: 30px;
  padding: 0 6px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
  color: var(--ink-2);
  font: inherit;
  font-size: 12px;
}

.mini.kp {
  max-width: 190px;
}

/* 没选知识点就红了，免得点导入才发现 */
.mini.kp.unset {
  border-color: var(--red);
  color: var(--red);
}

.options {
  display: grid;
  gap: 6px;
  margin: 8px 0;
}

.option-row {
  display: grid;
  grid-template-columns: 20px 1fr auto;
  align-items: center;
  gap: 8px;
}

.letter {
  color: var(--ink-3);
  font-size: 12px;
}

.sub {
  display: grid;
  grid-template-columns: 40px 1fr;
  align-items: start;
  gap: 8px;
  margin-top: 8px;
  font-size: 12px;
  color: var(--ink-3);
}

.sub > span {
  padding-top: 8px;
}

.submit-bar {
  position: sticky;
  bottom: 0;
  padding: 12px 0 16px;
  background: linear-gradient(to top, var(--paper) 70%, transparent);
}

.submit-bar .btn {
  width: 100%;
}

.error {
  color: var(--red);
  font-size: 13px;
}

.notice {
  color: var(--ink-2);
  font-size: 13px;
}
</style>
