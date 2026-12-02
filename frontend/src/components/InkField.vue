<template>
  <div ref="field" class="ink-field" aria-hidden="true">
    <div ref="art" class="ink-art">
      <canvas ref="paper" class="ink-paper"></canvas>
      <canvas ref="canvas" class="ink-waves"></canvas>
    </div>
  </div>
</template>

<script setup>
/**
 * 登录页背景：像墨水滴在纸上散开的一层波纹。
 * 两层画布：静态那层画横格线、两团淡淡的水渍和纸纹；动态那层只在下半部分画波纹，
 * 这样每帧要重绘的像素少很多。手机端不渲染（见 LoginView 的 v-if）。
 * 尊重 prefers-reduced-motion：该开的时候只画一帧，不做漂移。
 */
import { onBeforeUnmount, onMounted, ref } from 'vue'

const field = ref(null)
const art = ref(null)
const paper = ref(null)
const canvas = ref(null)

// 颜色取自 styles/tokens.css：墨 #1E2420、主色 #2F6B57、纸 #FAF8F4
const INK = '30, 36, 32'
const PASS = '47, 107, 87'
const PAPER = '250, 248, 244'
const INTRO_MS = 900
const DRIFT_INTERVAL = 1000 / 30
const WAVE_SPAN = 900
const WAVE_STEP = 12
const WAVE_COUNT = 28
const DARK_LINE = Math.round(WAVE_COUNT * 0.6)
const GREEN_LINE = Math.round(WAVE_COUNT * 0.36)
const MAX_WAVE_PIXELS = 2_500_000

let ctx
let bounds
let width = 0
let height = 0
let waveTop = 0
let pixelRatio = 0
let grain
let waves = []
let motionQuery
let resizeObserver
let raf = 0
let elapsed = 0
let previousFrame = null
let nextDraw = 0
let pointer = null

function getGrain() {
  if (grain) return grain

  grain = document.createElement('canvas')
  grain.width = 140
  grain.height = 140

  const tile = grain.getContext('2d')
  const image = tile.createImageData(grain.width, grain.height)
  for (let i = 0; i < image.data.length; i += 4) {
    image.data[i] = 30
    image.data[i + 1] = 36
    image.data[i + 2] = 32
    image.data[i + 3] = Math.random() * 14
  }
  tile.putImageData(image, 0, 0)
  return grain
}

function drawPaper(paperCtx) {
  paperCtx.beginPath()
  for (let y = 22.5; y < height; y += 22) {
    paperCtx.moveTo(0, y)
    paperCtx.lineTo(width, y)
  }
  paperCtx.strokeStyle = `rgba(${INK}, .05)`
  paperCtx.stroke()

  const size = Math.max(width, height)
  for (const [x, y, radius, color] of [
    [width * 0.86, height * 0.88, size * 0.7, `rgba(${PASS}, .05)`],
    [width * 0.1, height * 0.06, size * 0.55, `rgba(${INK}, .03)`]
  ]) {
    const wash = paperCtx.createRadialGradient(x, y, 0, x, y, radius)
    wash.addColorStop(0, color)
    wash.addColorStop(1, `rgba(${PAPER}, 0)`)
    paperCtx.fillStyle = wash
    paperCtx.fillRect(0, 0, width, height)
  }

  // 四边按纸色柔化，免得画布边界出现硬边；动态层用同样的遮罩
  for (const [x, y, w, h, endX, endY, start, end] of [
    [0, 0, 96, height, 96, 0, 0.95, 0],
    [0, 0, width, 150, 0, 150, 0.92, 0],
    [0, height - 80, width, 80, 0, height, 0, 0.9],
    [width - 44, 0, 44, height, width, 0, 0, 0.8]
  ]) {
    const fade = paperCtx.createLinearGradient(x, y, endX, endY)
    fade.addColorStop(0, `rgba(${PAPER}, ${start})`)
    fade.addColorStop(1, `rgba(${PAPER}, ${end})`)
    paperCtx.fillStyle = fade
    paperCtx.fillRect(x, y, w, h)
  }

  paperCtx.fillStyle = paperCtx.createPattern(getGrain(), 'repeat')
  paperCtx.fillRect(0, 0, width, height)
}

function makeWave(position, index) {
  const bell = Math.sin(position * Math.PI)
  const jitter = 0.7 + 0.5 * Math.abs(Math.sin(index * 1.73))
  const color = index === GREEN_LINE ? PASS : INK
  const opacity = index === DARK_LINE ? 0.38 : index === GREEN_LINE ? 0.4 : 0.018 + 0.1 * bell * bell

  return {
    position,
    base: height * (0.44 + 0.52 * position ** 1.3),
    amplitude: height * (0.006 + 0.055 * bell) * jitter,
    color: `rgba(${color}, ${opacity})`,
    lineWidth: index === DARK_LINE ? 1.1 : index === GREEN_LINE ? 1 : 0.85
  }
}

function waveY(x, { position, base, amplitude }, time, intro) {
  const u = x / WAVE_SPAN
  return base + amplitude * intro * (
    Math.sin(u * 5.2 + position * 4 + time * 0.42)
    + Math.sin(u * 11 - time * 0.31 + position * 2.2) * 0.34
    + Math.cos(u * 2.4 + time * 0.17 + position * 1.1) * 0.46
  )
}

function drawWaves() {
  if (!ctx) return

  const time = motionQuery.matches ? 0 : elapsed / 1000
  const intro = motionQuery.matches ? 1 : 1 - (1 - Math.min(1, elapsed / INTRO_MS)) ** 3

  ctx.clearRect(0, waveTop, width, height - waveTop)

  for (const wave of waves) {
    ctx.beginPath()
    ctx.moveTo(0, waveY(0, wave, time, intro))
    for (let x = WAVE_STEP; x < width; x += WAVE_STEP) {
      ctx.lineTo(x, waveY(x, wave, time, intro))
    }
    ctx.lineTo(width, waveY(width, wave, time, intro))
    ctx.strokeStyle = wave.color
    ctx.lineWidth = wave.lineWidth
    ctx.stroke()
  }

  // 绿线上那颗跟着漂的小点，像笔尖
  const dotX = (0.34 + 0.2 * Math.sin(time * 0.11)) * WAVE_SPAN
  const dotY = waveY(dotX, waves[GREEN_LINE], time, intro)

  ctx.beginPath()
  ctx.arc(dotX, dotY, 6, 0, Math.PI * 2)
  ctx.fillStyle = `rgba(${PASS}, .07)`
  ctx.fill()

  ctx.beginPath()
  ctx.arc(dotX, dotY, 2.4, 0, Math.PI * 2)
  ctx.fillStyle = `rgba(${PASS}, .85)`
  ctx.fill()
}

function resize() {
  bounds = field.value.getBoundingClientRect()
  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  if (!bounds.width || !bounds.height) return
  if (width === bounds.width && height === bounds.height && pixelRatio === dpr) return

  width = bounds.width
  height = bounds.height
  pixelRatio = dpr

  const background = paper.value
  background.width = Math.ceil(width * dpr)
  background.height = Math.ceil(height * dpr)
  const paperCtx = background.getContext('2d')
  paperCtx.setTransform(background.width / width, 0, 0, background.height / height, 0, 0)
  drawPaper(paperCtx)

  // 波纹只在下半部分，缩小每帧要刷新的区域
  const waveCanvas = canvas.value
  const waveHeight = height * 0.64
  waveTop = height - waveHeight
  const waveDpr = Math.min(dpr, 1.5, Math.sqrt(MAX_WAVE_PIXELS / (width * waveHeight)))
  waveCanvas.width = Math.ceil(width * waveDpr)
  waveCanvas.height = Math.ceil(waveHeight * waveDpr)
  ctx = waveCanvas.getContext('2d')
  const scaleY = waveCanvas.height / waveHeight
  ctx.setTransform(waveCanvas.width / width, 0, 0, scaleY, 0, -waveTop * scaleY)

  waves = Array.from({ length: WAVE_COUNT }, (_, index) => makeWave(index / (WAVE_COUNT - 1), index))
  drawWaves()
}

function onPointerMove(event) {
  if (event.pointerType === 'mouse' && !motionQuery.matches && !document.hidden) {
    pointer = event
  }
}

function frame(now) {
  if (previousFrame !== null) elapsed += now - previousFrame
  previousFrame = now

  if (pointer && bounds.width && bounds.height) {
    const x = (pointer.clientX - bounds.left) / bounds.width - 0.5
    const y = (pointer.clientY - bounds.top) / bounds.height - 0.5
    art.value.style.transform = `translate3d(${(x * 12).toFixed(1)}px, ${(y * 9).toFixed(1)}px, 0) scale(1.015)`
    pointer = null
  }

  if (elapsed < INTRO_MS || elapsed + 0.5 >= nextDraw) {
    drawWaves()
    nextDraw = elapsed < INTRO_MS
      ? elapsed
      : nextDraw + (Math.floor(Math.max(0, elapsed - nextDraw) / DRIFT_INTERVAL) + 1) * DRIFT_INTERVAL
  }

  raf = requestAnimationFrame(frame)
}

function stopFrames() {
  cancelAnimationFrame(raf)
  raf = 0
  previousFrame = null
  pointer = null
}

function syncMotion() {
  if (document.hidden || motionQuery.matches) {
    stopFrames()
  } else if (!raf) {
    raf = requestAnimationFrame(frame)
  }
}

function onMotionPreferenceChange() {
  if (motionQuery.matches) {
    elapsed = Math.max(elapsed, INTRO_MS)
    nextDraw = elapsed
    art.value.style.transform = ''
    drawWaves()
  }
  syncMotion()
}

onMounted(() => {
  motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)')
  if (motionQuery.matches) elapsed = INTRO_MS

  resize()
  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(resize)
    resizeObserver.observe(field.value)
  }
  window.addEventListener('resize', resize)
  window.addEventListener('pointermove', onPointerMove, { passive: true })
  document.addEventListener('visibilitychange', syncMotion)
  motionQuery.addEventListener('change', onMotionPreferenceChange)
  syncMotion()
})

onBeforeUnmount(() => {
  stopFrames()
  resizeObserver?.disconnect()
  window.removeEventListener('resize', resize)
  window.removeEventListener('pointermove', onPointerMove)
  document.removeEventListener('visibilitychange', syncMotion)
  motionQuery?.removeEventListener('change', onMotionPreferenceChange)
})
</script>

<style scoped>
.ink-field {
  width: 100%;
  height: 100%;
  pointer-events: none;
}

.ink-art,
.ink-paper {
  position: absolute;
  inset: 0;
}

.ink-art {
  transition: transform 0.55s cubic-bezier(0.22, 0.61, 0.36, 1);
}

.ink-paper,
.ink-waves {
  width: 100%;
  display: block;
}

.ink-paper {
  height: 100%;
}

.ink-waves {
  position: absolute;
  bottom: 0;
  height: 64%;
  mask-image:
    linear-gradient(to right, rgb(0 0 0 / 5%), #000 96px, #000 calc(100% - 44px), rgb(0 0 0 / 20%)),
    linear-gradient(to bottom, #000 calc(100% - 80px), rgb(0 0 0 / 10%));
  mask-composite: intersect;
}

@media (prefers-reduced-motion: reduce) {
  .ink-art {
    transition: none;
  }
}
</style>
