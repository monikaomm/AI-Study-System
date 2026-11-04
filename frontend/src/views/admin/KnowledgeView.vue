<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { http } from '@/api/http'
import { useIsMobile } from '@/utils/responsive'
const isMobile = useIsMobile()

// UC-A-03 知识点维护：科目 → 知识点树。新增 / 改名 / 删除；有下级或被引用时不允许删。
const subjects = ref([])
const subjectId = ref(null)
const flat = ref([])
const loading = ref(false)

// 弹窗：null = 关闭；{ mode, parentId, node }
const editor = reactive({ open: false, mode: 'create', parentId: null, node: null, name: '' })
const saving = ref(false)

const tree = computed(() => {
  const byParent = new Map()
  for (const k of flat.value) {
    const key = k.parentId ?? 0
    if (!byParent.has(key)) byParent.set(key, [])
    byParent.get(key).push(k)
  }
  const build = (parentId) =>
    (byParent.get(parentId) || []).map((k) => {
      const children = build(k.id)
      return children.length ? { ...k, children } : { ...k }
    })
  return build(0)
})

const LEVEL_LABEL = { 1: '章节', 2: '小节', 3: '知识点' }
const mobileRows = computed(() => {
  const flatten = (nodes) => nodes.flatMap(row => [row, ...flatten(row.children || [])])
  return flatten(tree.value)
})

async function loadSubjects() {
  try {
    subjects.value = await http.get('/catalog/subjects')
    if (!subjectId.value && subjects.value.length) {
      subjectId.value = subjects.value[0].id
    }
  } catch (e) {
    ElMessage.error(e.message)
  }
}

async function loadKps() {
  if (!subjectId.value) return
  loading.value = true
  try {
    flat.value = await http.get('/admin/knowledge-points', { subjectId: subjectId.value })
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

watch(subjectId, loadKps)
onMounted(async () => {
  await loadSubjects()
  await loadKps()
})

function openCreate(parentId) {
  Object.assign(editor, { open: true, mode: 'create', parentId, node: null, name: '' })
}

function openRename(node) {
  Object.assign(editor, { open: true, mode: 'rename', parentId: null, node, name: node.name })
}

async function save() {
  const name = editor.name.trim()
  if (!name) {
    ElMessage.warning('请填写名称')
    return
  }
  saving.value = true
  try {
    if (editor.mode === 'create') {
      await http.post('/admin/knowledge-points', { subjectId: subjectId.value, parentId: editor.parentId, name })
      ElMessage.success('已新增')
    } else {
      await http.put(`/admin/knowledge-points/${editor.node.id}`, { name })
      ElMessage.success('已保存')
    }
    editor.open = false
    await loadKps()
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    saving.value = false
  }
}

async function remove(node) {
  try {
    await ElMessageBox.confirm(`删除「${node.name}」？删除后不可恢复。`, '确认删除', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await http.del(`/admin/knowledge-points/${node.id}`)
    ElMessage.success('已删除')
    await loadKps()
  } catch (e) {
    if (e.code === 'HAS_CHILDREN') ElMessage.error('该知识点还有下级，请先删除下级')
    else if (e.code === 'KP_IN_USE') ElMessage.error('该知识点已被题目 / 错题 / 计划任务引用，不能删除')
    else ElMessage.error(e.message)
  }
}
</script>

<template>
  <div class="page">
    <header class="page-head">
      <h1 class="serif">知识点</h1>
      <span class="muted small">共 {{ flat.length }} 个</span>
    </header>

    <div class="filters">
      <el-select v-model="subjectId" class="w160" placeholder="选择科目">
        <el-option v-for="s in subjects" :key="s.id" :label="s.name" :value="s.id" />
      </el-select>
      <el-button type="primary" plain @click="openCreate(null)">新增章节</el-button>
    </div>

    <ul v-if="isMobile" class="list-sheet">
      <li v-for="row in mobileRows" :key="row.id" :style="{ paddingLeft: `${12 + (row.level - 1) * 14}px` }">
        <div class="spread"><strong>{{ row.name }}</strong><span class="muted small">{{ LEVEL_LABEL[row.level] }} · {{ row.questionCount }} 题</span></div>
        <div class="actions">
          <el-button v-if="row.level < 3" link type="primary" @click="openCreate(row.id)">加下级</el-button>
          <el-button link @click="openRename(row)">改名</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </div>
      </li>
      <li v-if="!flat.length">{{ loading ? '加载中…' : '这个科目还没有知识点' }}</li>
    </ul>
    <el-table v-else
      v-loading="loading"
      :data="tree"
      row-key="id"
      default-expand-all
      :tree-props="{ children: 'children' }"
      class="table"
      empty-text="这个科目还没有知识点"
    >
      <el-table-column prop="name" label="名称" min-width="240" />
      <el-table-column label="层级" width="100">
        <template #default="{ row }">
          <span class="muted small">{{ LEVEL_LABEL[row.level] || row.level }}</span>
        </template>
      </el-table-column>
      <el-table-column label="题目数" width="90">
        <template #default="{ row }">
          <span class="num">{{ row.questionCount }}</span>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <el-button v-if="row.level < 3" link type="primary" @click="openCreate(row.id)">加下级</el-button>
          <el-button link @click="openRename(row)">改名</el-button>
          <el-button link type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="editor.open" :title="editor.mode === 'create' ? '新增知识点' : '改名'" width="420px">
      <p v-if="editor.mode === 'create'" class="muted small dialog-hint">
        {{ editor.parentId ? '将创建为选中节点的下级。' : '将创建一个顶层章节（层级 1）。' }}
      </p>
      <el-input v-model="editor.name" maxlength="64" show-word-limit placeholder="名称，例如 一元二次方程" @keyup.enter="save" />
      <template #footer>
        <el-button @click="editor.open = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  margin-bottom: 16px;
}

.page-head h1 {
  margin: 0;
  font-size: 26px;
}

.filters {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 14px;
}

.w160 {
  width: 160px;
}

.table {
  width: 100%;
}

.dialog-hint {
  margin: 0 0 10px;
}
</style>
