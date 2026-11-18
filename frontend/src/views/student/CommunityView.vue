<script setup>
import { onMounted, ref } from 'vue'
import { showConfirmDialog, showToast } from 'vant'
import { http } from '@/api/http'
import MobilePage from '@/components/MobilePage.vue'
import { monthDayTime } from '@/utils/format'

const MAX = 500

const info = ref(null)
const posts = ref([])
const total = ref(0)
const page = ref(1)
const size = 20
const loading = ref(false)
const sending = ref(false)
const draft = ref('')
const loadError = ref('')
const classes = ref([])
const clazzId = ref(null)
const postUrl = (id = '') => `/student/community/posts${id ? '/' + id : ''}${clazzId.value ? '?clazzId=' + clazzId.value : ''}`

async function switchClass() {
  info.value = null
  posts.value = []
  total.value = 0
  draft.value = ''
  await loadInfo()
  if (info.value) await loadPosts(true)
}

async function loadInfo() {
  try {
    info.value = await http.get('/student/community', { clazzId: clazzId.value })
    loadError.value = ''
  } catch (e) {
    loadError.value = e.message
  }
}

async function loadPosts(reset = false) {
  if (loading.value) return
  loading.value = true
  try {
    if (reset) page.value = 1
    const res = await http.get('/student/community/posts', { clazzId: clazzId.value, page: page.value, size })
    posts.value = reset ? res.records : posts.value.concat(res.records)
    total.value = res.total
  } catch (e) {
    loadError.value = e.message
  } finally {
    loading.value = false
  }
}

async function send() {
  const content = draft.value.trim()
  if (!content) return showToast('说点什么吧')
  if (content.length > MAX) return showToast(`不超过 ${MAX} 字`)
  sending.value = true
  try {
    await http.post(postUrl(), { content })
    draft.value = ''
    await loadPosts(true)
    await loadInfo()
  } catch (e) {
    showToast(e.message)
  } finally {
    sending.value = false
  }
}

async function remove(p) {
  try {
    await showConfirmDialog({ title: '删除这条帖子？', message: '删掉之后同学就看不到了', confirmButtonText: '删除' })
  } catch {
    return
  }
  try {
    await http.del(postUrl(p.id))
    await loadPosts(true)
    await loadInfo()
  } catch (e) {
    showToast(e.message)
  }
}

async function more() {
  page.value += 1
  await loadPosts()
}

onMounted(async () => {
  try {
    classes.value = (await http.get('/student/classes')).filter(c => c.status === 'MEMBER')
    clazzId.value = classes.value[0]?.clazzId ?? null
    await switchClass()
  } catch (e) { loadError.value = e.message }
})
</script>

<template>
  <MobilePage title="班级社区">
    <label v-if="classes.length > 1" class="form-row">
      <span>选择班级</span>
      <select v-model="clazzId" class="input" :disabled="loading || sending" @change="switchClass">
        <option v-for="c in classes" :key="c.clazzId" :value="c.clazzId">{{ c.name }}</option>
      </select>
    </label>
    <p v-if="loadError" class="empty-note">{{ loadError }}</p>

    <template v-else-if="info">
      <section class="block">
        <div class="sheet head">
          <h2 class="serif">{{ info.clazzName }}</h2>
          <p class="muted small">
            班主任 {{ info.teacherName || '—' }} · 共 {{ info.postCount }} 条讨论
          </p>
        </div>
      </section>

      <section class="block">
        <h2 class="section-title">发一条</h2>
        <form class="sheet" novalidate @submit.prevent="send">
          <label class="form-row">
            <textarea
              v-model="draft"
              class="textarea"
              rows="3"
              :maxlength="MAX"
              placeholder="问题、想法、学习笔记都可以，注意别发和班级无关的内容"
            />
          </label>
          <div class="spread">
            <span class="muted small">{{ draft.length }} / {{ MAX }}</span>
            <button class="btn" type="submit" :disabled="sending">{{ sending ? '发送中…' : '发送' }}</button>
          </div>
        </form>
      </section>

      <section class="block">
        <h2 class="section-title">大家在说</h2>
        <p v-if="!posts.length && !loading" class="empty-note">
          还没有人发言，来做第一个吧。
        </p>
        <ul v-else class="list-sheet">
          <li v-for="p in posts" :key="p.id" class="post">
            <div class="spread">
              <span class="who">
                {{ p.senderName }}
                <span v-if="p.senderRole === 'TEACHER'" class="tag tag--accent">老师</span>
                <span v-if="p.mine" class="tag">我</span>
              </span>
              <span class="muted small">{{ monthDayTime(p.sendTime) }}</span>
            </div>
            <p class="content">{{ p.content }}</p>
            <div v-if="p.mine" class="actions">
              <button class="link-btn" type="button" @click="remove(p)">删除</button>
            </div>
          </li>
        </ul>
        <button
          v-if="posts.length < total"
          class="btn btn--block more"
          type="button"
          :disabled="loading"
          @click="more"
        >
          {{ loading ? '加载中…' : '加载更多' }}
        </button>
      </section>
    </template>
  </MobilePage>
</template>

<style scoped>
.head h2 {
  margin: 0 0 4px;
  font-size: 20px;
}

.post {
  padding: 12px 0;
}

.post + .post {
  border-top: 1px solid var(--rule);
}

.who {
  font-size: 14px;
}

.content {
  margin: 6px 0 0;
  font-size: 15px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}

.actions {
  margin-top: 6px;
  text-align: right;
}

.more {
  margin-top: 12px;
}

.tag {
  margin-left: 6px;
}
</style>
