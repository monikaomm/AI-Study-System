<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { http } from '@/api/http'
import { useCatalogStore, kpOptions } from '@/stores/catalog'

/**
 * 智能组卷（UC-T-06）：班级 → 知识点（可一键带入班级弱项）→ 题量 1~50 → 难度分布（合计必须 100%）。
 * 题目不足时后端返回 409 INSUFFICIENT_QUESTIONS，这里列出三种补救方式让老师选一种再生成。
 */
const props = defineProps({
  modelValue: Boolean,
  classes: { type: Array, default: () => [] },
  preset: { type: Object, default: null }, // {clazzId, kpIds}
})
const emit = defineEmits(['update:modelValue', 'created'])

const catalog = useCatalogStore()
const form = reactive({ clazzId: null, subjectId: null, kpIds: [], count: 10, title: '', diff: { 1: 0, 2: 30, 3: 50, 4: 20, 5: 0 } })
const kps = ref([])
const error = ref('')
const shortage = ref(null) // {message, missing, options}
const remedy = ref('')
const submitting = ref(false)

const REMEDY = {
  LOWER_DIFFICULTY: '用低一些难度的题补上',
  FEWER: '减少题量，按现有的题出卷',
  CROSS_KP: '从同科目其他知识点补题',
}

const sum = computed(() => Object.values(form.diff).reduce((a, b) => a + (Number(b) || 0), 0))

watch(() => props.modelValue, async (open) => {
  if (!open) return
  error.value = ''
  shortage.value = null
  await catalog.loadSubjects()
  if (props.preset) {
    form.clazzId = Number(props.preset.clazzId) || null
    if (props.preset.kpIds?.length) {
      // 由班级弱项带入：先找到这些知识点所属的科目
      for (const s of catalog.subjects) {
        const list = await catalog.loadKps(s.id)
        if (list.some((k) => props.preset.kpIds.includes(k.id))) {
          form.subjectId = s.id
          break
        }
      }
      form.kpIds = [...props.preset.kpIds]
    }
  }
  if (!form.clazzId && props.classes.length) form.clazzId = props.classes[0].id
  if (!form.subjectId) {
    const c = props.classes.find((x) => x.id === form.clazzId)
    form.subjectId = c?.subjectId || catalog.subjects[0]?.id || null
  }
})

watch(() => form.subjectId, async (sid, old) => {
  kps.value = sid ? kpOptions(await catalog.loadKps(sid)) : []
  if (old && sid !== old) form.kpIds = []
})

async function bringWeak() {
  if (!form.clazzId) return
  const weak = await http.get(`/teacher/classes/${form.clazzId}/weak-points`)
  const ids = weak.filter((w) => !form.subjectId || w.subjectId === form.subjectId).map((w) => w.kpId)
  if (!ids.length) error.value = '这个班级在该科目下还没有弱项知识点'
  else form.kpIds = Array.from(new Set([...form.kpIds, ...ids]))
}

async function submit() {
  error.value = ''
  if (!form.clazzId) return (error.value = '请选择班级')
  if (!form.kpIds.length) return (error.value = '请选择知识点')
  if (sum.value !== 100) return (error.value = `难度分布合计需为 100%，现在是 ${sum.value}%`)
  submitting.value = true
  try {
    const difficulty = Object.fromEntries(Object.entries(form.diff).filter(([, v]) => Number(v) > 0))
    const paper = await http.post('/teacher/papers/generate', {
      clazzId: form.clazzId,
      title: form.title || null,
      kpIds: form.kpIds,
      count: form.count,
      difficulty,
      allowLowerDifficulty: remedy.value === 'LOWER_DIFFICULTY',
      allowFewer: remedy.value === 'FEWER',
      allowCrossKp: remedy.value === 'CROSS_KP',
    })
    shortage.value = null
    remedy.value = ''
    emit('update:modelValue', false)
    emit('created', paper)
  } catch (e) {
    if (e.code === 'INSUFFICIENT_QUESTIONS') {
      shortage.value = { message: e.message, options: e.data?.options || [] }
      remedy.value = shortage.value.options[0] || ''
    } else {
      error.value = e.message
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog :model-value="modelValue" title="智能组卷" width="560px" @update:model-value="emit('update:modelValue', $event)">
    <el-form label-position="top">
      <div class="grid2">
        <el-form-item label="班级">
          <el-select v-model="form.clazzId" placeholder="选择班级">
            <el-option v-for="c in classes" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="科目">
          <el-select v-model="form.subjectId" placeholder="选择科目">
            <el-option v-for="s in catalog.subjects" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
        </el-form-item>
      </div>
      <el-form-item>
        <template #label>
          <span class="label-row">知识点（选章节包含其下小节）<el-button link type="primary" @click="bringWeak">带入班级弱项</el-button></span>
        </template>
        <el-select v-model="form.kpIds" multiple filterable placeholder="选择一个或多个知识点">
          <el-option v-for="k in kps" :key="k.id" :label="k.label" :value="k.id" />
        </el-select>
      </el-form-item>
      <div class="grid2">
        <el-form-item label="题量（1~50）">
          <el-input-number v-model="form.count" :min="1" :max="50" />
        </el-form-item>
        <el-form-item label="试卷标题">
          <el-input v-model="form.title" maxlength="64" placeholder="不填则按知识点命名" />
        </el-form-item>
      </div>
      <el-form-item>
        <template #label>
          <span class="label-row">难度分布（%）<span class="sum" :class="{ bad: sum !== 100 }">合计 {{ sum }}%</span></span>
        </template>
        <div class="diff">
          <label v-for="lv in [1, 2, 3, 4, 5]" :key="lv">
            <span class="muted small">{{ lv }} 级</span>
            <el-input-number v-model="form.diff[lv]" :min="0" :max="100" :step="10" size="small" controls-position="right" />
          </label>
        </div>
        <p class="muted small hint">1 级最易，5 级最难。本班专属题优先，不够再用公共题；所选知识点至少 80% 要有题覆盖。</p>
      </el-form-item>
    </el-form>

    <div v-if="shortage" class="shortage">
      <p>{{ shortage.message }}。选一种办法后重新生成：</p>
      <el-radio-group v-model="remedy">
        <el-radio v-for="o in shortage.options" :key="o" :value="o">{{ REMEDY[o] }}</el-radio>
      </el-radio-group>
    </div>
    <p v-if="error" class="err small">{{ error }}</p>

    <template #footer>
      <el-button @click="emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="submitting" @click="submit">{{ shortage ? '按所选办法生成' : '生成草稿' }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.grid2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}

.label-row {
  display: inline-flex;
  align-items: center;
  gap: 12px;
}

.diff {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 8px;
  width: 100%;
}

.diff label {
  display: flex;
  flex-direction: column;
}

.diff :deep(.el-input-number) {
  width: 100%;
}

.sum {
  font-variant-numeric: tabular-nums;
  color: var(--ink-2);
}

/* 合计不是 100%：红笔标出来 */
.sum.bad {
  color: var(--red);
}

.hint {
  margin: 6px 0 0;
  line-height: 1.5;
}

.shortage {
  margin: 4px 0 8px;
  padding: 10px 12px;
  border-left: 2px solid var(--red);
  background: var(--paper-sunk);
}

.shortage p {
  margin: 0 0 6px;
}

.shortage :deep(.el-radio-group) {
  flex-direction: column;
  align-items: flex-start;
}

.err {
  margin: 4px 0 0;
  color: var(--red);
}
</style>
