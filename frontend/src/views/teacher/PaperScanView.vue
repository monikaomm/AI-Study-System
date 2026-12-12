<script setup>
/**
 * 整卷识别：老师拍一组试卷照片（顺序可以乱）→ 识别成多道题 → 勾选确认 → 写进班级题库。
 *
 * 一次把全部页交给模型，让它按页脚排页序、把跨页文章合并、把小题按题号排好。
 * 识别结果只在这里停留，不入库：模型会认错字、切错题，必须让老师看一眼再决定。
 */
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { http } from '@/api/http'
import { useCatalogStore, kpOptions } from '@/stores/catalog'
import QuestionFigureCropper from '@/components/QuestionFigureCropper.vue'
import { questionImportForm } from '@/utils/questionFigure'
import { withConfirm } from '@/utils/confirm'

const router = useRouter()
const catalog = useCatalogStore()

const classes = ref([])
const clazzId = ref(null)
const subjectId = ref(null)
const kps = ref([])

const previews = ref([])
const preparing = ref(false)
const scanning = ref(false)
const importing = ref(false)
const notice = ref('')
const error = ref('')
const drafts = ref([])
const materials = ref([])
const pages = ref([])
const openMaterial = ref(0)
const cropDraft = ref(null)
let disposed = false

/** 老师自带的 AI Key（可选）：填了就用他的额度，没填走全局 */
const aiOpen = ref(false)
const aiCfg = ref({ provider: 'deepseek', apiKey: '', model: '', visionModel: '', configured: false, apiKeyMask: '' })
const aiSaving = ref(false)
const aiMessage = ref('')

const PROVIDERS = [
  { value: 'deepseek', label: 'DeepSeek', hint: 'deepseek-flash（可看图，每图最多 1024 tokens）' },
  { value: 'dashscope', label: '通义千问', hint: 'qwen3.7-plus（默认）' },
  { value: 'custom', label: '自定义', hint: '任意 OpenAI 兼容接口' },
]

async function loadAiConfig() {
  try {
    const v = await http.get('/teacher/ai-config')
    aiCfg.value = { provider: v.provider || 'deepseek', apiKey: '', model: v.model || '', visionModel: v.visionModel || '', configured: v.configured, apiKeyMask: v.apiKeyMask || '' }
  } catch {
    // 没配过就当空
  }
}

async function saveAiConfig() {
  if (!aiCfg.value.apiKey && !aiCfg.value.configured) {
    aiMessage.value = '请先填 API Key'
    return
  }
  aiSaving.value = true
  aiMessage.value = ''
  try {
    const v = await http.put('/teacher/ai-config', {
      provider: aiCfg.value.provider,
      apiKey: aiCfg.value.apiKey || undefined,
      model: aiCfg.value.model || undefined,
      visionModel: aiCfg.value.visionModel || undefined,
    })
    aiCfg.value = { ...aiCfg.value, apiKey: '', configured: true, apiKeyMask: v.apiKeyMask }
    aiMessage.value = '已保存，下次识别用你的 key'
  } catch (e) {
    aiMessage.value = e.message
  } finally {
    aiSaving.value = false
  }
}

async function clearAiConfig() {
  aiSaving.value = true
  try {
    await http.del('/teacher/ai-config')
    aiCfg.value = { provider: 'deepseek', apiKey: '', model: '', visionModel: '', configured: false, apiKeyMask: '' }
    aiMessage.value = '已清除，回到默认配置'
  } catch (e) {
    aiMessage.value = e.message
  } finally {
    aiSaving.value = false
  }
}

const TYPES = [
  { value: 'CHOICE', label: '单选' },
  { value: 'MULTI', label: '多选' },
  { value: 'FILL', label: '填空' },
  { value: 'SUBJECTIVE', label: '解答' },
]

const MAX_PAGES = 8
const kpChoices = computed(() => kpOptions(kps.value))
const picked = computed(() => drafts.value.filter((d) => d.selected))
const clazz = computed(() => classes.value.find((c) => c.id === clazzId.value))
/**
 * 页序只在页码可信时展示：模型读页脚常读错（多页都读成同一个数），
 * 与其显示假的顺序，不如直接告诉老师"按题号排好了"。
 */
/** 页码可信吗？多页读成同一个数就不可信，此时不显示页码徽标，免得误导 */
const pageNumbersReliable = computed(() => {
  const list = pages.value.filter((p) => p.index > 0)
  if (!list.length) return false
  const nums = list.map((p) => p.pageNo)
  return nums.every((n) => n != null) && new Set(nums).size === nums.length
})

const pageOrder = computed(() => {
  const list = pages.value.filter((p) => p.index > 0)
  if (!list.length) return ''
  const nums = list.map((p) => p.pageNo).filter((n) => n != null)
  const reliable = nums.length === list.length && new Set(nums).size === nums.length
  if (reliable) {
    return [...list].sort((a, b) => a.pageNo - b.pageNo).map((p) => `第${p.pageNo}页`).join(' → ')
  }
  const nos = drafts.value.map((d) => Number(d.no)).filter((n) => Number.isFinite(n))
  if (nos.length) {
    return `页码不可靠，已按题号排序（第 ${Math.min(...nos)}–${Math.max(...nos)} 题）`
  }
  return `${list.length} 页，按上传顺序`
})

const cropInitialPage = computed(() => {
  if (cropDraft.value?.figure) return cropDraft.value.figure.page
  const source = pageNumbersReliable.value && pages.value.find((p) => p.pageNo === cropDraft.value?.pageNo)
  return source && source.index > 0 && source.index <= previews.value.length ? source.index - 1 : 0
})

/**
 * 上传前把长边压到 1600：手机原图 3~8MB，压完通常 300~600KB，
 * 传得快，模型也够看清。压缩失败由调用方回退原图。
 */
async function compressImage(file) {
  if (!file.type.startsWith('image/') || file.size < 400 * 1024) return file
  const bitmap = await createImageBitmap(file)
  try {
    const scale = Math.min(1, 1600 / Math.max(bitmap.width, bitmap.height))
    if (scale === 1 && file.size < 1024 * 1024) return file
    const canvas = document.createElement('canvas')
    canvas.width = Math.round(bitmap.width * scale)
    canvas.height = Math.round(bitmap.height * scale)
    canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height)
    const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.85))
    return blob ? new File([blob], 'paper.jpg', { type: 'image/jpeg' }) : file
  } finally {
    bitmap.close()
  }
}

function removeFigure(draft) {
  if (draft.figure) URL.revokeObjectURL(draft.figure.preview)
  draft.figure = null
}

function applyFigure({ file, page }) {
  const draft = cropDraft.value
  if (!draft) return
  removeFigure(draft)
  draft.figure = { file, page, preview: URL.createObjectURL(file) }
  cropDraft.value = null
}

/** 两题挤在一条里了：把当前题并进上一题 */
function mergeUp(i) {
  if (i === 0) return
  const prev = drafts.value[i - 1]
  const cur = drafts.value[i]
  if (prev.figure && cur.figure) {
    error.value = '两题都有配图，请先移除其中一张再合并'
    return
  }
  if (cur.figure) prev.figure = cur.figure
  prev.stem = `${prev.stem}\n${cur.stem}`.trim()
  prev.options = [...prev.options, ...cur.options]
  if (!prev.answer) prev.answer = cur.answer
  if (!prev.analysis) prev.analysis = cur.analysis
  if (!prev.kpId && cur.kpId) prev.kpId = cur.kpId
  prev.warnings = []
  drafts.value.splice(i, 1)
  error.value = ''
}

/** 一题被切断了：按题干里的题号再切一次（中英文题号都认） */
function splitDraft(i) {
  const d = drafts.value[i]
  // 仅在行首或空白后的完整题号处切分，避免把 12. 拆成 1 和 2.，或把 3.14 当题号。
  const parts = d.stem.trim()
    .split(/\s+(?=(?:[（(]\d{1,3}[)）]|\d{1,3}(?:[)）、]|\.(?!\d))|[一二三四五六七八九十]+[、.])\s*\S)/)
    .map(s => s.trim())
    .filter(Boolean)
  if (parts.length < 2) {
    error.value = '这一题里没找到第二个题号，拆不开；可以手动复制成两道'
    return
  }
  const extra = parts.slice(1).map((stem, k) => ({
    selected: true,
    stem,
    options: [],
    answer: '',
    analysis: '',
    type: d.type,
    difficulty: d.difficulty,
    kpId: d.kpId,
    kpName: d.kpName,
    pageNo: d.pageNo,
    no: d.no ? `${d.no}-${k + 2}` : '',
    warnings: ['从上一题拆出来的，请核对'],
  }))
  d.stem = parts[0]
  d.warnings = []
  drafts.value.splice(i + 1, 0, ...extra)
  error.value = ''
}

function removeDraft(i) {
  removeFigure(drafts.value[i])
  drafts.value.splice(i, 1)
  error.value = ''
}

function resetResults() {
  cropDraft.value = null
  drafts.value.forEach(removeFigure)
  drafts.value = []
  materials.value = []
  pages.value = []
  notice.value = ''
  error.value = ''
}

const locked = computed(() => scanning.value || preparing.value || importing.value)
async function loadKps() {
  const id = subjectId.value
  kps.value = []
  if (!id) return
  try {
    const list = await catalog.loadKps(id)
    if (id === subjectId.value) kps.value = list
  } catch (e) {
    if (id === subjectId.value) error.value = e.message
  }
}

function onSubjectChange() {
  for (const d of drafts.value) d.kpId = null
  loadKps()
}

function onClassChange() {
  if (!clazz.value?.subjectId || clazz.value.subjectId === subjectId.value) return
  subjectId.value = clazz.value.subjectId
  onSubjectChange()
}

async function onPick(event) {
  const list = [...(event.target.files || [])]
  event.target.value = ''
  if (locked.value || !clazzId.value || !list.length) return
  const bad = list.find((f) => !/^image\/(jpeg|png|webp)$/.test(f.type))
  if (bad) {
    error.value = '只支持 jpg / png / webp 图片'
    return
  }
  if (list.length > MAX_PAGES) {
    error.value = `一次最多 ${MAX_PAGES} 页，多了请分两次`
    return
  }
  if (drafts.value.length && !window.confirm('识别成功后会替换当前未导入的题目和修改，继续吗？')) return
  preparing.value = true
  const prepared = []
  try {
    for (const f of list) {
      try {
        prepared.push(await compressImage(f))
      } catch {
        prepared.push(f)
      }
    }
    if (disposed) return
    await scan(prepared, list)
  } finally {
    preparing.value = false
  }
}

async function scan(prepared, originals) {
  scanning.value = true
  error.value = ''
  try {
    const fd = new FormData()
    for (const f of prepared) fd.append('files', f)
    const res = await http.upload(`/teacher/classes/${clazzId.value}/questions/paper-scan`, fd)
    if (disposed) return
    if (!res.questions?.length && drafts.value.length) {
      error.value = '新图片未识别出题目，已保留原先的试题。'
      return
    }
    resetResults()
    previews.value.forEach(url => URL.revokeObjectURL(url))
    previews.value = originals.map(f => URL.createObjectURL(f))
    notice.value = res.notice || ''
    pages.value = res.pages || []
    materials.value = res.materials || []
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
      pageNo: q.pageNo || null,
      no: q.no || '',
      warnings: q.warnings || [],
    }))
    if (!drafts.value.length && !notice.value) {
      notice.value = '没识别出题目，换一张更清晰的图片试试'
    }
  } catch (e) {
    error.value = e.message
  } finally {
    scanning.value = false
  }
}

/** 模型给的是知识点名称：能在当前科目里对上就自动选中，对不上留给老师手选 */
function guessKp(name) {
  if (!name) return null
  const norm = (s) => s.replace(/[的\s]/g, '')
  const target = norm(name)
  const hit = kpChoices.value.find((k) => k.label.trim() === name.trim())
    || kpChoices.value.find((k) => norm(k.label) === target)
    || kpChoices.value.find((k) => norm(k.label).includes(target) || target.includes(norm(k.label)))
  return hit ? hit.id : null
}

function toggleAll(on) {
  drafts.value.forEach((d) => (d.selected = on))
}

async function importAll() {
  if (locked.value) return
  if (picked.value.length > 30) {
    error.value = '每批最多导入 30 道，未选题目会保留，可继续导入。'
    return
  }
  if (picked.value.some(d => !d.stem.trim())) {
    error.value = '请补齐已选题目的题干'
    return
  }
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
  const unanswered = picked.value.find((d) => !d.answer.trim())
  if (unanswered) {
    error.value = '第 ' + (drafts.value.indexOf(unanswered) + 1) + ' 题还没填答案，请补齐后导入'
    return
  }
  importing.value = true
  error.value = ''
  try {
    const selected = [...picked.value]
    const classId = clazzId.value
    const body = selected.map((d) => ({
      kpId: d.kpId,
      type: d.type,
      difficulty: d.difficulty,
      stem: d.stem.trim(),
      options: d.type === 'CHOICE' || d.type === 'MULTI' ? d.options : null,
      answer: d.answer.trim(),
      analysis: d.analysis.trim() || null,
    }))
    const path = '/teacher/classes/' + classId + '/questions/batch'
    const figures = selected.map((d) => d.figure?.file)
    const hasFigures = figures.some(Boolean)
    const created = await withConfirm((confirmDuplicate) => {
      const rows = body.map((row) => ({ ...row, confirmDuplicate }))
      return hasFigures ? http.upload(path, questionImportForm(rows, figures)) : http.post(path, rows)
    }, ['DUPLICATE_STEM'], { title: '有相同题干', confirmText: '保留并导入' })
    if (created === undefined) return
    selected.forEach(removeFigure)
    drafts.value = drafts.value.filter(d => !selected.includes(d))
    if (drafts.value.length) {
      notice.value = `已导入 ${created.length} 道，剩余 ${drafts.value.length} 道可继续勾选。`
      return
    }
    router.push({ path: '/teacher/questions', query: { clazzId: classId, imported: created.length } })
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
  loadAiConfig()
  classes.value = await http.get('/teacher/classes')
  if (classes.value.length) {
    clazzId.value = classes.value[0].id
    await catalog.loadSubjects()
    subjectId.value = classes.value[0].subjectId || catalog.subjects[0]?.id || null
    await loadKps()
  }
})
onBeforeUnmount(() => {
  disposed = true
  previews.value.forEach((url) => URL.revokeObjectURL(url))
  drafts.value.forEach(removeFigure)
})
</script>

<template>
  <div class="page scan">
    <header class="page-head">
      <div>
        <h1 class="serif">拍照导入试卷</h1>
        <p class="muted small">选择班级与科目 → 上传试卷 → 核对题目 → 导入班级题库</p>
      </div>
      <button class="btn btn--ghost btn--sm" type="button" @click="router.push('/teacher/questions')">返回题库</button>
    </header>

    <section class="setup">
      <label class="inline">
        <span>班级</span>
        <select v-model="clazzId" :disabled="locked" @change="onClassChange" class="input">
          <option v-for="c in classes" :key="c.id" :value="c.id">{{ c.name }}</option>
        </select>
      </label>
      <label class="inline">
        <span>科目</span>
        <select v-model="subjectId" :disabled="locked" class="input" @change="onSubjectChange">
          <option v-for="s in catalog.subjects" :key="s.id" :value="s.id">{{ s.name }}</option>
        </select>
      </label>
      <span class="hint">{{ clazzId ? '请核对班级和科目，再选择图片' : '请先创建或加入班级' }}</span>
    </section>

    <section class="ai-box">
      <button class="ai-head" type="button" @click="aiOpen = !aiOpen">
        <span>
          AI 接口
          <b v-if="aiCfg.configured" class="on">已用自己的 Key（{{ aiCfg.apiKeyMask }}）</b>
          <span v-else class="muted">默认配置</span>
        </span>
        <span class="muted small">{{ aiOpen ? '收起' : '设置' }}</span>
      </button>
      <div v-if="aiOpen" class="ai-body">
        <label class="inline">
          <span>提供方</span>
          <select v-model="aiCfg.provider" class="input">
            <option v-for="p in PROVIDERS" :key="p.value" :value="p.value">{{ p.label }}</option>
          </select>
        </label>
        <input v-model="aiCfg.apiKey" class="input key" type="password" autocomplete="off"
               :placeholder="aiCfg.configured ? '留空表示沿用已保存的 Key' : '粘贴你的 API Key'" />
        <label class="inline">
          <span>视觉模型</span>
          <input v-model="aiCfg.visionModel" class="input mini-model" placeholder="默认" />
        </label>
        <label class="inline">
          <span>文本模型</span>
          <input v-model="aiCfg.model" class="input mini-model" placeholder="默认" />
        </label>
        <span class="ai-actions">
          <button class="btn btn--sm" type="button" :disabled="aiSaving" @click="saveAiConfig">保存</button>
          <button v-if="aiCfg.configured" class="link-btn small" type="button" :disabled="aiSaving" @click="clearAiConfig">清除</button>
        </span>
        <p class="hint">{{ PROVIDERS.find((p) => p.value === aiCfg.provider)?.hint }}</p>
        <p v-if="aiMessage" class="notice small">{{ aiMessage }}</p>
      </div>
    </section>

    <label class="drop" :class="{ busy: scanning || preparing }">
      <input type="file" accept="image/jpeg,image/png,image/webp" multiple class="scan-input" aria-label="选择试卷图片"
             :disabled="locked || !clazzId" @change="onPick" />
      <span v-if="previews.length" class="thumbs">
        <img v-for="(src, i) in previews" :key="i" :src="src" :alt="`第 ${i + 1} 张`" class="thumb" />
      </span>
      <span v-else class="drop-text">
        点这里拍照或选择试卷图片
        <small>最多 8 页 · 识别后请核对页序和跨页题目</small>
      </span>
      <span v-if="preparing && !scanning" class="mask">正在准备图片…</span>
      <span v-if="scanning" class="mask">识别中…（多页大约需要 1 分钟）</span>
    </label>

    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-else-if="!error && notice" class="notice">{{ notice }}</p>

    <section v-if="pages.length" class="order">
      <span class="muted small">卷面页序</span>
      <b>{{ pageOrder || '未能读出页码，已按题号排序' }}</b>
    </section>

    <section v-if="materials.length" class="materials">
      <h2 class="section-title">阅读材料（{{ materials.length }} 篇，仅作对照，不入库）</h2>
      <article v-for="(m, mi) in materials" :key="mi" class="material">
        <button class="material-head" type="button" @click="openMaterial = openMaterial === mi ? -1 : mi">
          <span>{{ m.title || `材料 ${mi + 1}` }}</span>
          <span class="muted small">
            p{{ m.pageFrom || '?' }}–{{ m.pageTo || '?' }} · {{ m.text.length }} 字
          </span>
        </button>
        <pre v-if="openMaterial === mi" class="material-body">{{ m.text }}</pre>
      </article>
    </section>

    <div v-if="drafts.length" :inert="locked">
      <section class="bar">
        <span class="muted small">识别到 {{ drafts.length }} 道，已选 {{ picked.length }} 道</span>
        <span class="bar-actions">
          <button v-if="drafts.length > 30" class="link-btn small" type="button" @click="drafts.forEach((d, i) => d.selected = i < 30)">选前 30 道</button>
          <button class="link-btn small" type="button" @click="toggleAll(true)">全选</button>
          <button class="link-btn small" type="button" @click="toggleAll(false)">全不选</button>
        </span>
      </section>

      <article v-for="(d, i) in drafts" :key="i" class="draft" :class="{ off: !d.selected }">
        <header class="draft-head">
          <label class="tick">
            <input v-model="d.selected" type="checkbox" />
            <span v-if="d.no" class="no">No.{{ d.no }}</span>
            第 {{ i + 1 }} 题
            <span v-if="d.pageNo && pageNumbersReliable" class="page">p{{ d.pageNo }}</span>
          </label>
          <span class="badges">
            <button v-if="i > 0" class="link-btn small" type="button" title="这一题其实是上一题的一部分" @click="mergeUp(i)">并入上题</button>
            <button class="link-btn small" type="button" title="按题号再切一次" @click="splitDraft(i)">拆分</button>
            <button class="link-btn small danger" type="button" @click="removeDraft(i)">删除</button>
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

        <p v-if="d.warnings.length" class="warns">
          <span v-for="(w, wi) in d.warnings" :key="wi" class="warn">{{ w }}</span>
        </p>

        <textarea v-model="d.stem" class="input area" rows="3" placeholder="题干" />
        <div class="draft-figure">
          <img v-if="d.figure" :src="d.figure.preview" alt="本题配图预览" />
          <div class="figure-actions">
            <button class="btn btn--ghost btn--sm" type="button" :disabled="preparing || importing"
                    @click="cropDraft = d">{{ d.figure ? '重新裁剪题图' : '从原卷裁剪题图' }}</button>
            <button v-if="d.figure" class="link-btn small danger" type="button" :disabled="importing"
                    @click="removeFigure(d)">移除配图</button>
          </div>
        </div>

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
        <p v-if="error" class="error">{{ error }}</p>
        <span v-if="picked.length > 30" class="small" role="alert">每批最多 30 道，未选题目会保留</span>
        <button class="btn" type="button" :disabled="picked.length > 30 || preparing || importing || !picked.length" @click="importAll">
          {{ importing ? '导入中…' : `导入 ${picked.length} 道到题库` }}
        </button>
      </footer>
    </div>
    <QuestionFigureCropper v-if="cropDraft" :pages="previews" :initial-page="cropInitialPage"
                           @apply="applyFigure" @cancel="cropDraft = null" />
  </div>
</template>

<style scoped>
.scan {
  max-width: 920px;
}

.draft-figure {
  display: grid;
  gap: 8px;
  justify-items: start;
  margin: 8px 0 12px;
}
.draft-figure img {
  max-width: 100%;
  max-height: 260px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
}
.figure-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; }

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

.ai-box {
  margin-bottom: 14px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.ai-head {
  display: flex;
  width: 100%;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  border: 0;
  background: none;
  color: var(--ink-2);
  font: inherit;
  font-size: 13px;
  cursor: pointer;
}

.ai-head .on {
  color: var(--accent);
  font-weight: 500;
}

.ai-body {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  padding: 0 12px 12px;
}

.ai-body .key {
  flex: 1 1 240px;
}

.mini-model {
  width: 150px;
}

.ai-actions {
  display: inline-flex;
  gap: 10px;
  align-items: center;
}

.ai-body .hint,
.ai-body .notice {
  flex-basis: 100%;
  margin: 0;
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

.thumbs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  justify-content: center;
}

.thumb {
  max-height: 150px;
  max-width: 110px;
  object-fit: contain;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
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
  background: rgba(250, 248, 244, 0.78);
  color: var(--ink);
  font-size: 14px;
}

.order {
  display: flex;
  align-items: baseline;
  gap: 10px;
  margin: 12px 0 4px;
  font-size: 13px;
}

.materials {
  margin: 18px 0 8px;
}

.material {
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
  margin-bottom: 8px;
}

.material-head {
  display: flex;
  width: 100%;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 12px;
  border: 0;
  background: none;
  color: var(--ink);
  font: inherit;
  font-size: 13px;
  cursor: pointer;
  text-align: left;
}

.material-body {
  margin: 0;
  padding: 0 12px 12px;
  max-height: 320px;
  overflow: auto;
  white-space: pre-wrap;
  font: inherit;
  font-size: 12.5px;
  line-height: 1.8;
  color: var(--ink-2);
}

.no {
  color: var(--ink-3);
  font-size: 12px;
}

.page {
  color: var(--ink-3);
  font-size: 11.5px;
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

.warns {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin: 0 0 8px;
}

/* 可疑提示：用的是批改的红，不打断操作 */
.warn {
  padding: 2px 8px;
  border: 1px solid #E2CFCA;
  border-radius: var(--radius);
  background: var(--red-wash);
  color: var(--red);
  font-size: 11.5px;
}

.link-btn.danger {
  color: var(--red);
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
.drop { background:var(--accent-wash); border-color:var(--accent); min-height:190px }
.scan-input { position:absolute; inset:0; width:100%; height:100%; opacity:0; cursor:pointer; z-index:1 }
.drop:focus-within { outline:3px solid var(--accent) }
.drop-text { color:var(--accent-strong); font-weight:600 }
.setup { padding:16px; border:1px solid var(--rule); border-radius:var(--radius); background:var(--sheet) }
.draft { border-left:4px solid var(--accent); padding:clamp(12px,2vw,22px) }
.draft.off { border-left-color:var(--rule-strong) }
.draft-head,.bar,.bar-actions,.badges { flex-wrap:wrap }
</style>
