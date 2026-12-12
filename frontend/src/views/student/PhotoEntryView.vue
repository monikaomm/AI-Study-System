<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showToast, showConfirmDialog } from 'vant'
import { http } from '@/api/http'
import { useCatalogStore, kpOptions } from '@/stores/catalog'
import MobilePage from '@/components/MobilePage.vue'
import AuthImage from '@/components/AuthImage.vue'
import { TYPE_LABEL } from '@/utils/format'
import { preparePhoto } from '@/utils/preparePhoto'

const router = useRouter()
const catalog = useCatalogStore()
const isDev = import.meta.env.DEV
const MAX_FILES = 9
const REASONS = ['概念不清', '计算失误', '审题错误', '其他']

const drafts = ref([])
const forms = reactive({})
const kpLists = reactive({})
const uploadStatus = ref('')
const fileError = ref('')
const busy = ref(null)
const fileInput = ref(null)

const STATUS = {
  RECOGNIZED: { text: '已识别', cls: 'tag--accent' },
  NO_TEXT: { text: '未识别到文字', cls: '' },
  RETRY_QUEUED: { text: '识别排队中', cls: '' },
  FAILED: { text: '识别失败', cls: '' },
}

async function loadDrafts() {
  drafts.value = await http.get('/student/photo-entries/drafts')
  for (const d of drafts.value) {
    if (!forms[d.draftId]) {
      forms[d.draftId] = {
        stem: d.stem || '',
        subjectId: d.subjectId || '',
        kpId: d.kpId || '',
        questionType: d.questionType || 'CHOICE',
        myAnswer: '',
        correctAnswer: d.correctAnswer || '',
        wrongReason: '',
        error: '',
      }
    }
    if (forms[d.draftId].subjectId) loadKps(d.draftId)
  }
}

async function loadKps(draftId) {
  const sid = forms[draftId].subjectId
  kpLists[draftId] = []
  try {
    const list = await catalog.loadKps(sid)
    if (forms[draftId].subjectId === sid) kpLists[draftId] = kpOptions(list)
  } catch (e) {
    showToast(e.message)
  }
}

function onSubjectChange(draftId) {
  forms[draftId].kpId = ''
  loadKps(draftId)
}

async function onFiles(e) {
  const files = Array.from(e.target.files || [])
  e.target.value = ''
  fileError.value = ''
  if (!files.length || uploadStatus.value) return
  if (files.length > MAX_FILES) {
    fileError.value = `单次最多 ${MAX_FILES} 张，你选了 ${files.length} 张`
    return
  }
  const form = new FormData()
  try {
    for (const [index, file] of files.entries()) {
      uploadStatus.value = `正在处理图片 ${index + 1}/${files.length}…`
      form.append('files', await preparePhoto(file))
    }
    uploadStatus.value = '正在上传和识别…'
    const r = await http.upload('/student/photo-entries', form)
    showToast(`已上传 ${r.drafts.length} 张，请核对识别结果`)
    await loadDrafts()
  } catch (err) {
    fileError.value = err.message
  } finally {
    uploadStatus.value = ''
  }
}

async function confirm(d, mergeIntoId) {
  if (busy.value !== null || uploadStatus.value) return
  const f = forms[d.draftId]
  f.error = ''
  if (!f.stem.trim()) return (f.error = '请填写题干')
  if (!f.subjectId) return (f.error = '请选择科目')
  busy.value = d.draftId
  try {
    const detail = await http.post(`/student/photo-entries/drafts/${d.draftId}/confirm`, {
      stem: f.stem,
      subjectId: Number(f.subjectId),
      kpId: f.kpId ? Number(f.kpId) : null,
      questionType: f.questionType,
      myAnswer: f.myAnswer || null,
      correctAnswer: f.correctAnswer || null,
      wrongReason: f.wrongReason || null,
      mergeIntoId: mergeIntoId || null,
    })
    showToast(mergeIntoId ? '已合并到已有错题' : '已收进错题本')
    drafts.value = drafts.value.filter((x) => x.draftId !== d.draftId)
    if (!drafts.value.length) router.push(`/student/wrong-book/${detail.id}`)
  } catch (e) {
    f.error = e.message
  } finally {
    busy.value = null
  }
}

async function discard(d) {
  try {
    await showConfirmDialog({ title: '放弃这张', message: '识别结果不会进错题本，原图保留。', confirmButtonText: '放弃' })
  } catch {
    return
  }
  if (busy.value !== null || uploadStatus.value) return
  busy.value = d.draftId
  try {
    await http.del(`/student/photo-entries/drafts/${d.draftId}`)
    drafts.value = drafts.value.filter((x) => x.draftId !== d.draftId)
  } catch (e) {
    showToast(e.message)
  } finally {
    busy.value = null
  }
}

onMounted(async () => {
  try {
    await catalog.loadSubjects()
    await loadDrafts()
  } catch (e) {
    showToast(e.message)
  }
})
</script>

<template>
  <MobilePage title="拍照录题">
    <section class="block">
      <div class="upload sheet">
        <p>拍下做错的题，系统识别题干并推荐知识点，核对后收进错题本。</p>
        <p class="muted small">支持 JPG、PNG、WebP，一次最多 9 张。大图会先压缩再上传。</p>
        <input ref="fileInput" type="file" accept="image/jpeg,image/png,image/webp" multiple hidden @change="onFiles" />
        <button class="btn btn--block" type="button" :disabled="Boolean(uploadStatus) || busy !== null" @click="fileInput.click()">
          {{ uploadStatus || '拍照或选择图片' }}
        </button>
        <p v-if="fileError" class="err small">{{ fileError }}</p>
        <p v-if="isDev" class="muted small dev">开发环境用的是模拟识别：文件名含 sample-1 ~ sample-4 返回固定题目，含 blur 模拟识别不出，含 timeout 模拟服务繁忙。</p>
      </div>
    </section>

    <section class="block">
      <h2 class="section-title">待核对（{{ drafts.length }}）</h2>
      <p v-if="!drafts.length" class="empty-note">没有待核对的照片。上传后在这里核对题干、选知识点，再收进错题本。</p>

      <article v-for="d in drafts" :key="d.draftId" class="sheet draft">
        <div class="spread">
          <span class="tag" :class="STATUS[d.status]?.cls">{{ STATUS[d.status]?.text || d.status }}</span>
          <span class="muted small">{{ d.originalName }}</span>
        </div>
        <AuthImage v-if="d.imageUrl" :src="d.imageUrl" class="thumb" :alt="d.originalName" />
        <p class="small msg" :class="{ dup: d.duplicateOfId }">{{ d.message }}</p>

        <label class="form-row">
          <span class="label">题干</span>
          <textarea v-model="forms[d.draftId].stem" class="textarea" maxlength="2000" placeholder="识别不出时在这里手动录入" />
        </label>
        <div class="two">
          <label class="form-row">
            <span class="label">科目</span>
            <select v-model="forms[d.draftId].subjectId" class="select" @change="onSubjectChange(d.draftId)">
              <option value="">请选择</option>
              <option v-for="s in catalog.subjects" :key="s.id" :value="s.id">{{ s.name }}</option>
            </select>
          </label>
          <label class="form-row">
            <span class="label">题型</span>
            <select v-model="forms[d.draftId].questionType" class="select">
              <option v-for="(v, k) in TYPE_LABEL" :key="k" :value="k">{{ v }}</option>
            </select>
          </label>
        </div>
        <label class="form-row">
          <span class="label">知识点（可不选）</span>
          <select v-model="forms[d.draftId].kpId" class="select" :disabled="!forms[d.draftId].subjectId">
            <option value="">不选，归入未分类</option>
            <option v-for="k in kpLists[d.draftId] || []" :key="k.id" :value="k.id">{{ k.label }}</option>
          </select>
        </label>
        <div class="two">
          <label class="form-row">
            <span class="label">我的答案</span>
            <input v-model="forms[d.draftId].myAnswer" class="input" maxlength="512" />
          </label>
          <label class="form-row">
            <span class="label">正确答案</span>
            <input v-model="forms[d.draftId].correctAnswer" class="input" maxlength="512" />
          </label>
        </div>
        <label class="form-row">
          <span class="label">错因（可不选）</span>
          <select v-model="forms[d.draftId].wrongReason" class="select">
            <option value="">不选</option>
            <option v-for="r in REASONS" :key="r" :value="r">{{ r }}</option>
          </select>
        </label>

        <p v-if="forms[d.draftId].error" class="err small">{{ forms[d.draftId].error }}</p>
        <div class="actions">
          <button class="btn btn--sm" type="button" :disabled="busy !== null || !!uploadStatus" @click="confirm(d)">收进错题本</button>
          <button v-if="d.duplicateOfId" class="btn btn--sm btn--ghost" type="button" :disabled="busy !== null || !!uploadStatus" @click="confirm(d, d.duplicateOfId)">
            合并到已有错题
          </button>
          <button class="btn btn--sm btn--ghost" type="button" :disabled="busy !== null || !!uploadStatus" @click="discard(d)">放弃</button>
        </div>
      </article>
    </section>
  </MobilePage>
</template>

<style scoped>
.upload p {
  margin: 0 0 6px;
}

.upload .btn {
  margin-top: 8px;
}

.dev {
  margin-top: 10px !important;
}

.err {
  margin: 8px 0 0;
  color: var(--red);
}

.draft {
  margin-bottom: 14px;
}

.thumb {
  max-height: 200px;
  margin: 10px 0 6px;
  object-fit: contain;
}

.msg {
  margin: 6px 0 12px;
  color: var(--ink-2);
}

.msg.dup {
  padding-left: 8px;
  border-left: 2px solid var(--red);
}

.two {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}
</style>
