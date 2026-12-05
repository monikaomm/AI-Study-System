<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { cropQuestionFigure } from '@/utils/questionFigure'

const props = defineProps({
  pages: { type: Array, required: true },
  initialPage: { type: Number, default: 0 },
})
const emit = defineEmits(['apply', 'cancel'])
const dialog = ref(null)
const image = ref(null)
const viewport = ref(null)
const page = ref(props.initialPage)
const ready = ref(false)
const saving = ref(false)
const zoom = ref(1)
const panning = ref(false)
const error = ref('')
const selection = ref(null)
let drag = null

const valid = computed(() => {
  const box = selection.value
  return ready.value && box && box.right > box.left && box.bottom > box.top
})
const boxStyle = computed(() => {
  if (!valid.value) return null
  const { left, top, right, bottom } = selection.value
  return { left: left * 100 + '%', top: top * 100 + '%',
    width: (right - left) * 100 + '%', height: (bottom - top) * 100 + '%' }
})
const sides = [
  { key: 'left', label: '左' }, { key: 'top', label: '上' },
  { key: 'right', label: '右' }, { key: 'bottom', label: '下' },
]

onMounted(() => dialog.value.showModal())
watch(page, () => {
  ready.value = false
  error.value = ''
  selection.value = null
  drag = null
  zoom.value = 1
  panning.value = false
})
watch(zoom, (scale) => {
  drag = null
  if (scale === 1) panning.value = false
})

function clamp(value) {
  return Math.min(1, Math.max(0, value))
}

function location(event) {
  const bounds = image.value.getBoundingClientRect()
  return {
    x: clamp((event.clientX - bounds.left) / bounds.width),
    y: clamp((event.clientY - bounds.top) / bounds.height),
  }
}

function start(event) {
  if (!ready.value || saving.value || event.button !== 0 || drag) return
  if (panning.value && event.pointerType !== 'mouse') return
  event.preventDefault()
  event.currentTarget.setPointerCapture(event.pointerId)
  drag = panning.value
    ? { id: event.pointerId, pan: true, x: event.clientX, y: event.clientY,
        left: viewport.value.scrollLeft, top: viewport.value.scrollTop }
    : { id: event.pointerId, ...location(event) }
  error.value = ''
  move(event)
}

function move(event) {
  if (drag?.id !== event.pointerId) return
  if (drag.pan) {
    viewport.value.scrollLeft = drag.left + drag.x - event.clientX
    viewport.value.scrollTop = drag.top + drag.y - event.clientY
    return
  }
  const { x, y } = location(event)
  selection.value = { left: Math.min(x, drag.x), right: Math.max(x, drag.x),
    top: Math.min(y, drag.y), bottom: Math.max(y, drag.y) }
}

function end(event) {
  if (drag?.id !== event.pointerId) return
  if (event.type === 'pointerup') move(event)
  drag = null
}

function adjust(side, value) {
  if (value === '' || !Number.isFinite(Number(value))) return
  selection.value = { ...(selection.value || { left: 0, top: 0, right: 1, bottom: 1 }),
    [side]: clamp(Number(value) / 100) }
}

function cancel() {
  if (!saving.value) emit('cancel')
}

async function apply() {
  if (!valid.value || saving.value) return
  saving.value = true
  error.value = ''
  try {
    emit('apply', { file: await cropQuestionFigure(image.value, selection.value), page: page.value })
  } catch (e) {
    error.value = e.message
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <dialog ref="dialog" class="figure-dialog" aria-labelledby="figure-crop-title" @cancel.prevent="cancel">
    <header class="crop-header">
      <h2 id="figure-crop-title">裁剪题图</h2>
      <label>
        原卷
        <select v-model="page" class="input" :disabled="saving">
          <option v-for="(source, i) in pages" :key="source" :value="i">第 {{ i + 1 }} 张图</option>
        </select>
      </label>
    </header>
    <div class="crop-tools">
      <p class="crop-hint">在原卷上拖动框选要加到这道题的图片。</p>
      <label>
        缩放
        <select v-model.number="zoom" class="input" :disabled="saving">
          <option :value="1">100%</option>
          <option :value="1.5">150%</option>
          <option :value="2">200%</option>
        </select>
      </label>
      <button v-if="zoom > 1" class="btn btn--ghost btn--sm" type="button"
              :disabled="saving" :aria-pressed="panning" @click="panning = !panning">
        {{ panning ? '返回框选' : '移动原卷' }}
      </button>
    </div>
    <div ref="viewport" class="crop-viewport" tabindex="0" aria-label="原卷裁剪区">
      <div class="crop-stage" :class="{ panning }" :style="{ '--crop-zoom': zoom }"
           @pointerdown="start" @pointermove="move" @pointerup="end"
           @pointercancel="end" @lostpointercapture="end">
        <img :key="page" ref="image" :src="pages[page]" alt="用于裁剪的原卷" draggable="false"
             @load="ready = true" @error="error = '原卷图片加载失败'" />
        <div v-if="boxStyle" class="crop-box" :style="boxStyle"></div>
      </div>
    </div>
    <details class="crop-adjust">
      <summary>手动调整选区</summary>
      <div class="crop-coordinates">
        <label v-for="side in sides" :key="side.key">
          {{ side.label }} (%)
          <input class="input" type="number" min="0" max="100" step="0.5" :disabled="saving || !ready"
                 :value="selection ? Math.round(selection[side.key] * 1000) / 10 : ''"
                 @change="adjust(side.key, $event.target.value)" />
        </label>
      </div>
    </details>
    <p v-if="error" class="crop-error" role="alert">{{ error }}</p>
    <footer class="crop-actions">
      <button class="btn btn--ghost" type="button" :disabled="saving" @click="cancel">取消</button>
      <button class="btn" type="button" :disabled="!valid || saving" @click="apply">添加题图</button>
    </footer>
  </dialog>
</template>

<style scoped>
.figure-dialog {
  width: min(680px, calc(100vw - 20px));
  max-height: calc(100dvh - 20px);
  padding: 16px;
  margin: auto;
  overflow: auto;
  border: 1px solid var(--rule);
  border-radius: var(--radius);
  background: var(--paper);
  color: var(--ink);
}
.figure-dialog::backdrop { background: rgb(21 26 33 / 55%); }
.crop-header, .crop-actions, .crop-tools { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; }
.crop-header { justify-content: space-between; }
.crop-header h2 { font-size: 18px; margin: 0; }
.crop-header .input, .crop-tools .input { width: auto; }
.crop-tools { margin: 8px 0; font-size: 13px; }
.crop-hint { font-size: 13px; margin: 8px 0; color: var(--ink-3); }
.crop-viewport { max-height: 55dvh; overflow: auto; background: var(--paper-sunk); padding: 6px; }
.crop-stage { position: relative; width: max-content; margin: 0 auto; touch-action: none; cursor: crosshair; }
.crop-stage.panning { touch-action: pan-x pan-y; cursor: grab; }
.crop-stage img {
  display: block;
  max-width: min(calc(628px * var(--crop-zoom)), calc((100vw - 84px) * var(--crop-zoom)));
  max-height: calc(53dvh * var(--crop-zoom));
  width: auto;
  height: auto;
  user-select: none;
}
.crop-box {
  position: absolute;
  border: 2px solid #176acc;
  box-shadow: 0 0 0 1px white;
  background: rgb(23 106 204 / 15%);
  pointer-events: none;
}
.crop-adjust { margin-top: 10px; font-size: 13px; }
.crop-coordinates { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 8px; margin-top: 6px; }
.crop-error { color: var(--danger, #a32424); margin: 8px 0 0; }
.crop-actions { justify-content: flex-end; margin-top: 12px; }
</style>
