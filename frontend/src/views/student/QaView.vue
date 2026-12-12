<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { showToast } from 'vant'
import AppIcon from '@/components/AppIcon.vue'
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

// 拍题问 AI：直接把图发给视觉模型，先认题再讲思路
const photo = ref(null)
const photoPreview = ref('')
const photoText = ref('')
const asking = ref(false)

async function compress(file) {
  if (file.size < 500 * 1024) return file
  const bitmap = await createImageBitmap(file)
  try {
    const scale = Math.min(1, 1600 / Math.max(bitmap.width, bitmap.height))
    const canvas = document.createElement('canvas')
    canvas.width = Math.round(bitmap.width * scale)
    canvas.height = Math.round(bitmap.height * scale)
    canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height)
    const blob = await new Promise((r) => canvas.toBlob(r, 'image/jpeg', 0.85))
    return blob ? new File([blob], 'question.jpg', { type: 'image/jpeg' }) : file
  } finally {
    bitmap.close()
  }
}

const preparing = ref(false)
let disposed = false
function clearPhoto() {
  if (photoPreview.value) URL.revokeObjectURL(photoPreview.value)
  photoPreview.value = ''
  photo.value = null
}
onBeforeUnmount(() => {
  disposed = true
  clearPhoto()
})

async function onPickPhoto(event) {
  const raw = event.target.files?.[0]
  event.target.value = ''
  if (!raw || asking.value || preparing.value) return
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(raw.type)) {
    showToast('请选择 JPG、PNG 或 WebP 图片')
    return
  }
  preparing.value = true
  try {
    const file = await compress(raw).catch(() => raw)
    if (disposed) return
    if (file.size > 8 * 1024 * 1024) {
      showToast('图片超过 8 MB，请缩小后再试')
      return
    }
    clearPhoto()
    photo.value = file
    photoPreview.value = URL.createObjectURL(file)
  } finally {
    preparing.value = false
  }
}

async function askByPhoto() {
  if (asking.value || preparing.value) return
  if (!photo.value) {
    showToast('请先拍一张题目')
    return
  }
  asking.value = true
  try {
    const fd = new FormData()
    fd.append('file', photo.value)
    if (photoText.value.trim()) fd.append('askText', photoText.value.trim())
    const r = await http.upload('/student/qa/photo', fd)
    if (disposed) return
    clearPhoto()
    records.value = [r, ...records.value.filter(q => q.id !== r.id)]
    total.value += 1
    load()
    photoText.value = ''
  } catch (e) {
    showToast(e.message)
  } finally {
    asking.value = false
  }
}

watch(subjectId, async (v) => {
  kpId.value = ''
  kps.value = []
  if (!v) return
  try {
    const list = await catalog.loadKps(v)
    if (subjectId.value === v) kps.value = list
  } catch (e) {
    if (subjectId.value === v) showToast(e.message)
  }
})

const historyError = ref('')
let request = 0
async function load(reset = true) {
  const id = ++request
  historyError.value = ''
  if (reset) page.value = 1
  loading.value = true
  try {
    const r = await http.get('/student/qa', { page: page.value, size: SIZE })
    if (id !== request) return
    if (!Array.isArray(r?.records)) throw new Error('答疑记录格式异常，请重新加载')
    records.value = reset ? r.records : [...records.value, ...r.records.filter(q => !records.value.some(old => old.id === q.id))]
    total.value = r.total
  } catch (e) {
    if (id !== request) return
    historyError.value = e.message
    if (!reset) page.value-- // 加载更多失败时回退页码
    showToast(e.message)
  } finally {
    if (id === request) loading.value = false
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
  load()
  try {
    const subjects = await catalog.loadSubjects()
    if (subjects.length) subjectId.value = subjects[0].id
  } catch (e) {
    showToast(e.message)
  }
})
</script>

<template>
  <MobilePage title="AI 答疑">
    <section class="block">
      <h2 class="section-title">拍一道题问 AI</h2>
      <label class="photo-drop">
        <input type="file" accept="image/jpeg,image/png,image/webp" :disabled="asking || preparing" class="file-control" aria-label="拍照或选择题目" @change="onPickPhoto" />
        <img v-if="photoPreview" :src="photoPreview" class="photo-preview" alt="题目预览" />
        <span v-else class="photo-hint"><AppIcon name="camera" :size="29" />拍照或从相册选择题目</span>
        <span v-if="asking || preparing" class="photo-mask">{{ preparing ? '正在处理图片…' : 'AI 正在看题…' }}</span>
      </label>
      <button v-if="photo" type="button" class="link-btn small" :disabled="asking || preparing" @click="clearPhoto">移除图片</button>
      <input :disabled="asking" v-model="photoText" class="photo-input" maxlength="500" placeholder="想具体问什么？（选填）" />
      <button class="btn btn--block ask-btn" type="button" :disabled="asking || preparing || !photo" @click="askByPhoto">
        {{ asking ? '讲解中…' : '问 AI' }}
      </button>
      <p class="muted small rule">AI 会先识别题目，再讲解思路。回答仅供参考。</p>
    </section>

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
      <p v-if="historyError" role="alert" class="small">{{ historyError }}
        <button class="link-btn" type="button" @click="load()">重试</button>
      </p>
      <p v-if="!historyError && !loading && !records.length" class="empty-note">还没有提过问题。</p>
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
.photo-drop {
  position: relative;
  display: grid;
  place-items: center;
  min-height: 150px;
  padding: 12px;
  border: 1px dashed var(--rule-strong);
  border-radius: var(--radius);
  background: var(--sheet);
  cursor: pointer;
  overflow: hidden;
}

.photo-preview {
  max-width: 100%;
  max-height: 220px;
  object-fit: contain;
}

.photo-hint {
  color: var(--ink-3);
  font-size: 13px;
}

.photo-mask {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  background: rgba(250, 248, 244, 0.8);
  font-size: 13px;
  color: var(--ink);
}

.photo-input {
  width: 100%;
  height: 38px;
  margin: 8px 0;
  padding: 0 10px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
  font: inherit;
  font-size: 13px;
}

.ask-btn {
  margin-bottom: 6px;
}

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
.file-control { position:absolute; inset:0; width:100%; height:100%; opacity:0; cursor:pointer; z-index:1 }
.photo-drop:focus-within { outline:3px solid var(--accent) }
.photo-drop { background:var(--accent-wash); border:1px dashed var(--accent); min-height:154px }
.photo-hint { display:grid; justify-items:center; gap:10px; color:var(--accent-strong); font-size:15px }
</style>
