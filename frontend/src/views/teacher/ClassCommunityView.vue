<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import ResponsiveTable from '@/components/ResponsiveTable.vue'
import { monthDayTime } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const clazzId = route.params.clazzId

const info = ref(null)
const posts = ref([])
const total = ref(0)
const page = ref(1)
const size = 20
const loading = ref(false)
const sending = ref(false)
const draft = ref('')
const loadError = ref('')

const MAX = 500
const remain = computed(() => posts.value.length < total.value)

async function loadInfo() {
  try {
    info.value = await http.get(`/teacher/classes/${clazzId}/community`)
    loadError.value = ''
  } catch (e) {
    loadError.value = e.message
  }
}

async function load(reset = false) {
  if (loading.value) return
  loading.value = true
  try {
    if (reset) page.value = 1
    const res = await http.get(`/teacher/classes/${clazzId}/community/posts`, {
      page: page.value,
      size,
    })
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
  if (!content) return ElMessage.warning('内容不能为空')
  if (content.length > MAX) return ElMessage.warning(`不超过 ${MAX} 字`)
  sending.value = true
  try {
    await http.post(`/teacher/classes/${clazzId}/community/posts`, { content })
    draft.value = ''
    await load(true)
    await loadInfo()
    ElMessage.success('已发布到班级社区')
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    sending.value = false
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除 ${row.senderName} 的这条帖子吗？删除后学生端也看不到。`,
      '删除帖子',
      { type: 'warning', confirmButtonText: '删除' },
    )
  } catch {
    return
  }
  try {
    await http.del(`/teacher/classes/${clazzId}/community/posts/${row.id}`)
    await load(true)
    await loadInfo()
    ElMessage.success('已删除')
  } catch (e) {
    ElMessage.error(e.message)
  }
}

onMounted(async () => {
  await loadInfo()
  await load(true)
})
</script>

<template>
  <div class="page">
    <header class="page-head">
      <div>
        <h1 class="serif">班级社区</h1>
        <p class="muted small">
          {{ info?.clazzName || '—' }}
          <template v-if="info"> · 共 {{ info.postCount }} 条讨论</template>
        </p>
      </div>
      <button class="btn btn--ghost" type="button" @click="router.back()">返回</button>
    </header>

    <p v-if="loadError" class="empty-note">{{ loadError }}</p>

    <template v-else>
      <section class="sheet">
        <h2 class="section-title">在社区发一条</h2>
        <el-input
          v-model="draft"
          type="textarea"
          :rows="3"
          :maxlength="MAX"
          show-word-limit
          placeholder="布置讨论题、提醒作业、表扬某位同学都可以"
        />
        <div class="spread" style="margin-top: 10px">
          <span class="muted small">学生端会看到这条内容，被管理员拦截后学生就看不到了。</span>
          <el-button type="primary" :loading="sending" @click="send">发布</el-button>
        </div>
      </section>

      <section class="sheet">
        <h2 class="section-title">全部讨论</h2>
        <ResponsiveTable
          :rows="posts"
          row-key="id"
          :loading="loading"
          empty-text="还没有人发言。"
        >
          <el-table-column label="时间" width="150">
            <template #default="{ row }">
              <span class="small muted">{{ monthDayTime(row.sendTime) }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="senderName" label="作者" width="110" />
          <el-table-column label="身份" width="80">
            <template #default="{ row }">
              <span :class="row.senderRole === 'TEACHER' ? 'tag tag--accent' : 'tag'">
                {{ row.senderRole === 'TEACHER' ? '老师' : '学生' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column prop="content" label="内容" min-width="260" show-overflow-tooltip />
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <span v-if="row.blocked" class="tag tag--red">已拦截</span>
              <span v-else class="muted small">正常</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="90" align="right">
            <template #default="{ row }">
              <button class="link-btn" type="button" @click="remove(row)">删除</button>
            </template>
          </el-table-column>
          <template #card="{ row }">
            <div class="spread">
              <span class="card-title">{{ row.senderName }}</span>
              <span class="tag" :class="{ 'tag--accent': row.senderRole === 'TEACHER' }">
                {{ row.senderRole === 'TEACHER' ? '老师' : '学生' }}
              </span>
            </div>
            <p class="card-body">{{ row.content }}</p>
            <div class="spread">
              <span class="muted small">{{ monthDayTime(row.sendTime) }}</span>
              <span v-if="row.blocked" class="tag tag--red">已拦截</span>
            </div>
            <div class="card-actions">
              <button class="link-btn" type="button" @click="remove(row)">删除</button>
            </div>
          </template>
        </ResponsiveTable>
        <p v-if="!posts.length && !loading" class="empty-note">还没有人发言。</p>
        <div v-if="remain" class="spread" style="margin-top: 10px">
          <span class="muted small">已显示 {{ posts.length }} / {{ total }}</span>
          <button class="btn btn--ghost" type="button" :disabled="loading" @click="page += 1; load()">
            加载更多
          </button>
        </div>
      </section>
    </template>
  </div>
</template>
