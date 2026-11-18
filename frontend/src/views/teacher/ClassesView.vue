<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import { useCatalogStore } from '@/stores/catalog'
import { withConfirm } from '@/utils/confirm'
import { monthDayTime } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const catalog = useCatalogStore()
const classes = ref([])
const selectedId = ref(null)
const detail = ref(null)
const members = ref([])
const requests = ref([])
const weak = ref([])
const tab = ref('members')
const createOpen = ref(false)
const createForm = reactive({ name: '', grade: '', subjectId: null })
const createError = ref('')

const selected = computed(() => classes.value.find((c) => c.id === selectedId.value))

async function loadClasses() {
  classes.value = await http.get('/teacher/classes')
  // 从消息点进来时带 ?clazzId=&tab=requests，直接打开那个班的待确认申请
  const wanted = Number(route.query.clazzId)
  if (!selectedId.value && wanted && classes.value.some((c) => c.id === wanted)) selectedId.value = wanted
  if (!selectedId.value && classes.value.length) selectedId.value = classes.value[0].id
  if (['members', 'requests', 'weak'].includes(route.query.tab)) tab.value = route.query.tab
}

async function loadDetail() {
  if (!selectedId.value) return
  const id = selectedId.value
  const [d, m, r, w] = await Promise.all([
    http.get(`/teacher/classes/${id}`),
    http.get(`/teacher/classes/${id}/members`),
    http.get(`/teacher/classes/${id}/join-requests`),
    http.get(`/teacher/classes/${id}/weak-points`),
  ])
  detail.value = d
  members.value = m
  requests.value = r
  weak.value = w
}

watch(selectedId, () => loadDetail().catch((e) => ElMessage.error(e.message)))

async function create() {
  createError.value = ''
  const name = createForm.name.trim()
  if (!name || [...name].length > 20) return (createError.value = '班级名称需为 1~20 字')
  try {
    const c = await http.post('/teacher/classes', { name, grade: createForm.grade || null, subjectId: createForm.subjectId })
    createOpen.value = false
    Object.assign(createForm, { name: '', grade: '', subjectId: null })
    await loadClasses()
    selectedId.value = c.id
    ElMessage({ type: c.warning ? 'warning' : 'success', message: c.warning ? `已创建（${c.warning}）` : `已创建，邀请码 ${c.inviteCode}` })
  } catch (e) {
    createError.value = e.message
  }
}

async function copyCode() {
  try {
    await navigator.clipboard.writeText(detail.value.inviteCode)
    ElMessage.success('邀请码已复制')
  } catch {
    ElMessage.info('邀请码：' + detail.value.inviteCode)
  }
}

async function resetCode() {
  try {
    await ElMessageBox.confirm('重置后旧邀请码立即失效，还没加入的学生需要用新码。', '重置邀请码', { confirmButtonText: '重置', cancelButtonText: '取消' })
  } catch {
    return
  }
  try {
    detail.value = await http.post(`/teacher/classes/${selectedId.value}/invite-code/reset`)
    await loadClasses()
    ElMessage.success('邀请码已重置')
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function removeMember(m) {
  try {
    const done = await withConfirm((confirm) => http.del(`/teacher/classes/${selectedId.value}/members/${m.studentId}`, { confirm }),
      ['CONFIRM_REQUIRED'], { title: '移除成员', confirmText: '移除', danger: true })
    if (done === undefined) return
    ElMessage.success('已移除')
    await Promise.all([loadClasses(), loadDetail()])
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function approve(r) {
  try {
    await http.post(`/teacher/classes/${selectedId.value}/join-requests/${r.id}/approve`)
    ElMessage.success('已通过')
    await Promise.all([loadClasses(), loadDetail()])
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function reject(r) {
  let reason = ''
  try {
    const res = await ElMessageBox.prompt('拒绝原因（可不填，学生能看到）', '拒绝申请', {
      confirmButtonText: '拒绝', cancelButtonText: '取消', inputValidator: (v) => !v || v.length <= 64 || '不超过 64 字',
    })
    reason = res.value
  } catch {
    return
  }
  try {
    await http.post(`/teacher/classes/${selectedId.value}/join-requests/${r.id}/reject`, { reason })
    await Promise.all([loadClasses(), loadDetail()])
  } catch (e) {
    ElMessage.error(e.message)
  }
}

function composeFromWeak() {
  router.push({ path: '/teacher/papers', query: { compose: 1, clazzId: selectedId.value, kpIds: weak.value.map((w) => w.kpId).join(',') } })
}

function nameOf(s) {
  return s.realName || s.nickname || '学生 ' + s.studentId
}

onMounted(async () => {
  catalog.loadSubjects().catch(() => {})
  try {
    await loadClasses()
  } catch (e) {
    ElMessage.error(e.message)
  }
})
</script>

<template>
  <div>
    <header class="page-head">
      <h1 class="serif">班级</h1>
      <el-button type="primary" @click="createOpen = true">创建班级</el-button>
    </header>

    <div v-if="!classes.length" class="empty-note">还没有班级。创建班级后会生成 6 位邀请码，学生凭码申请加入，你确认后成为成员。</div>

    <div v-else class="two-pane">
      <ul class="class-list">
        <li v-for="c in classes" :key="c.id">
          <button type="button" :class="{ on: c.id === selectedId }" @click="selectedId = c.id">
            <span class="stack">
              <span class="name">{{ c.name }}</span>
              <span class="muted small">{{ c.grade || '未填年级' }} · {{ c.memberCount }} 人</span>
            </span>
            <span v-if="c.pendingCount" class="tag tag--red">{{ c.pendingCount }} 待确认</span>
          </button>
        </li>
      </ul>

      <section v-if="detail && selected" class="panel">
        <div class="panel-head">
          <div>
            <h2 class="serif">{{ detail.name }}</h2>
            <p class="muted small">{{ detail.grade || '未填年级' }} · {{ detail.subjectName || '未设学科' }} · {{ detail.memberCount }} 名学生</p>
          </div>
          <div class="code">
            <el-button size="small" @click="router.push(`/teacher/classes/${selectedId}/community`)">
              班级社区
            </el-button>
            <span class="muted small">邀请码</span>
            <span class="code-text">{{ detail.inviteCode }}</span>
            <el-button size="small" @click="copyCode">复制</el-button>
            <el-button size="small" @click="resetCode">重置</el-button>
          </div>
        </div>

        <el-tabs v-model="tab">
          <el-tab-pane :label="`成员（${members.length}）`" name="members">
            <el-table :data="members" empty-text="还没有成员。把邀请码发给学生，他们申请后在“待确认”里通过。">
              <el-table-column label="学生" min-width="120">
                <template #default="{ row }">
                  <router-link :to="`/teacher/classes/${selectedId}/students/${row.studentId}`">{{ nameOf(row) }}</router-link>
                </template>
              </el-table-column>
              <el-table-column prop="studentNo" label="学号" width="110" />
              <el-table-column label="错题数" width="90" align="right">
                <template #default="{ row }"><span class="num">{{ row.wrongCount }}</span></template>
              </el-table-column>
              <el-table-column label="最近活跃" width="140">
                <template #default="{ row }">{{ row.activeAt ? monthDayTime(row.activeAt) : '—' }}</template>
              </el-table-column>
              <el-table-column label="加入时间" width="140">
                <template #default="{ row }">{{ monthDayTime(row.joinedAt) }}</template>
              </el-table-column>
              <el-table-column label="" width="80" align="right">
                <template #default="{ row }">
                  <el-button link type="danger" @click="removeMember(row)">移除</el-button>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane :label="`待确认（${requests.length}）`" name="requests">
            <el-table :data="requests" empty-text="没有待确认的申请。">
              <el-table-column label="学生" min-width="140">
                <template #default="{ row }">{{ nameOf(row) }}</template>
              </el-table-column>
              <el-table-column label="申请时间" width="160">
                <template #default="{ row }">{{ monthDayTime(row.applyAt) }}</template>
              </el-table-column>
              <el-table-column label="" width="140" align="right">
                <template #default="{ row }">
                  <el-button link type="primary" @click="approve(row)">通过</el-button>
                  <el-button link @click="reject(row)">拒绝</el-button>
                </template>
              </el-table-column>
            </el-table>
          </el-tab-pane>

          <el-tab-pane label="班级弱项" name="weak">
            <el-table :data="weak" empty-text="成员还没有达到弱项标准的知识点（同一知识点累计错 3 次）。">
              <el-table-column prop="kpName" label="知识点" min-width="160" />
              <el-table-column label="是弱项的学生" width="130" align="right">
                <template #default="{ row }"><span class="num">{{ row.studentCount }} 人</span></template>
              </el-table-column>
              <el-table-column label="累计错误" width="110" align="right">
                <template #default="{ row }"><span class="num">{{ row.errorCount }} 次</span></template>
              </el-table-column>
            </el-table>
            <el-button v-if="weak.length" class="compose" type="primary" plain @click="composeFromWeak">用这些知识点组卷</el-button>
            <router-link class="compose-link small" :to="{ path: '/teacher/analytics', query: { clazzId: selectedId } }">完整的班级学情</router-link>
          </el-tab-pane>
        </el-tabs>
      </section>
    </div>

    <el-dialog v-model="createOpen" title="创建班级" width="420px">
      <el-form label-position="top" @submit.prevent="create">
        <el-form-item label="班级名称（1~20 字）">
          <el-input v-model="createForm.name" maxlength="20" show-word-limit placeholder="如：八年级 3 班" />
        </el-form-item>
        <el-form-item label="年级">
          <el-input v-model="createForm.grade" maxlength="16" placeholder="可不填" />
        </el-form-item>
        <el-form-item label="学科">
          <el-select v-model="createForm.subjectId" placeholder="可不选" clearable>
            <el-option v-for="s in catalog.subjects" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <p v-if="createError" class="err small">{{ createError }}</p>
      <template #footer>
        <el-button @click="createOpen = false">取消</el-button>
        <el-button type="primary" @click="create">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 20px;
}

.page-head h1 {
  font-size: 24px;
}

.two-pane {
  display: grid;
  grid-template-columns: 240px 1fr;
  gap: 20px;
  align-items: start;
}

.class-list {
  margin: 0;
  padding: 0;
  list-style: none;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.class-list li + li {
  border-top: 1px solid var(--rule);
}

.class-list button {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  padding: 12px 14px;
  border: 0;
  border-left: 3px solid transparent;
  background: none;
  text-align: left;
  cursor: pointer;
}

.class-list button:hover {
  background: var(--paper);
}

.class-list button.on {
  border-left-color: var(--accent);
  background: var(--accent-wash);
}

.name {
  color: var(--ink);
}

.panel {
  padding: 18px 20px;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--sheet);
}

.panel-head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 8px;
}

.panel-head h2 {
  font-size: 20px;
}

.panel-head p {
  margin: 4px 0 0;
}

.code {
  display: flex;
  align-items: center;
  gap: 8px;
}

/* 邀请码用等宽衬线，字母数字一眼区分 */
.code-text {
  padding: 2px 10px;
  border: 1px dashed var(--rule-strong);
  border-radius: var(--radius);
  font-family: "Consolas", "SFMono-Regular", monospace;
  font-size: 20px;
  letter-spacing: 3px;
}

.compose {
  margin-top: 14px;
}

.compose-link {
  margin-left: 14px;
}

.err {
  color: var(--red);
}

@media (max-width: 900px) {
  .two-pane {
    grid-template-columns: 1fr;
  }
}
</style>
