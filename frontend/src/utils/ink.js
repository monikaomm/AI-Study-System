/**
 * v-ink   给文字分段切换（.seg / 登录页 .modes）加一条会"滑动"的下划线。
 * v-slide 给导航项加一块会"移动"的选中底块（侧栏、手机底栏）。
 *
 * 两者的做法一样：容器里放一个绝对定位的元素，选中项变化时用 transform + 宽高
 * 平移过去，而不是让选中项自己瞬间变色。都靠 MutationObserver 监听 class 变化，
 * 所以模板里照常写 :class="{ on: ... }" 就行，不需要改动业务代码。
 */
const INK = Symbol('ink')
const SLIDE = Symbol('slide')

/* ---------------- v-ink：下划线 ---------------- */

function placeInk(el, animate = true) {
  const s = el[INK]
  if (!s) return
  const on = el.querySelector(':scope > .on')
  if (!on) {
    s.bar.style.opacity = '0'
    return
  }
  if (!animate) s.bar.style.transition = 'none'
  s.bar.style.opacity = '1'
  s.bar.style.width = on.offsetWidth + 'px'
  s.bar.style.transform = `translateX(${on.offsetLeft}px)`
  if (!animate) {
    void s.bar.offsetWidth
    s.bar.style.transition = ''
  }
}

export const ink = {
  mounted(el) {
    const bar = document.createElement('span')
    bar.className = 'ink-bar'
    bar.setAttribute('aria-hidden', 'true')
    el.appendChild(bar)
    el.classList.add('has-ink')
    const s = { bar, mo: null, ro: null }
    el[INK] = s
    placeInk(el, false)
    s.mo = new MutationObserver(() => placeInk(el))
    s.mo.observe(el, { subtree: true, attributes: true, attributeFilter: ['class'], childList: true })
    if (typeof ResizeObserver !== 'undefined') {
      s.ro = new ResizeObserver(() => placeInk(el, false))
      s.ro.observe(el)
    }
  },
  updated(el) {
    placeInk(el)
  },
  beforeUnmount(el) {
    const s = el[INK]
    if (!s) return
    s.mo?.disconnect()
    s.ro?.disconnect()
    s.bar.remove()
    delete el[INK]
  },
}

/* ---------------- v-slide：选中底块 ---------------- */

const DEFAULTS = {
  selector: '.on', // 用哪个选择器找"当前选中项"
  inset: 3, // 底块相对选中项内缩多少
}

function normalize(value) {
  if (typeof value === 'string') return { ...DEFAULTS, selector: value }
  return { ...DEFAULTS, ...(value || {}) }
}

function placeSlide(el, animate = true) {
  const s = el[SLIDE]
  if (!s) return
  const on = el.querySelector(s.selector)
  if (!on) {
    s.pill.style.opacity = '0'
    return
  }

  // 用 rect 差值算位置，这样竖排、横排、带滚动的容器都能对上
  const host = el.getBoundingClientRect()
  const box = on.getBoundingClientRect()
  const x = box.left - host.left + el.scrollLeft + s.inset
  const y = box.top - host.top + el.scrollTop + s.inset
  const w = Math.max(0, box.width - s.inset * 2)
  const h = Math.max(0, box.height - s.inset * 2)

  if (!animate) s.pill.style.transition = 'none'
  s.pill.style.opacity = '1'
  s.pill.style.width = w + 'px'
  s.pill.style.height = h + 'px'
  s.pill.style.transform = `translate(${x}px, ${y}px)`
  if (!animate) {
    void s.pill.offsetWidth
    s.pill.style.transition = ''
  }
}

export const slide = {
  mounted(el, binding) {
    const opt = normalize(binding.value)
    const pill = document.createElement('span')
    pill.className = 'slide-pill'
    pill.setAttribute('aria-hidden', 'true')
    el.prepend(pill)

    // 已经定位过（如 van-tabbar 的 fixed）就不要再改它的 position
    if (getComputedStyle(el).position === 'static') el.classList.add('slide-host')
    el.classList.add('has-slide')

    const s = { pill, mo: null, ro: null, ...opt, onScroll: null }
    el[SLIDE] = s

    // 首次定位等一帧，保证子项已经完成布局
    requestAnimationFrame(() => placeSlide(el, false))

    s.mo = new MutationObserver(() => placeSlide(el))
    s.mo.observe(el, { subtree: true, attributes: true, attributeFilter: ['class'], childList: true })
    if (typeof ResizeObserver !== 'undefined') {
      s.ro = new ResizeObserver(() => placeSlide(el, false))
      s.ro.observe(el)
    }
    s.onScroll = () => placeSlide(el, false)
    el.addEventListener('scroll', s.onScroll, { passive: true })
  },
  updated(el) {
    placeSlide(el)
  },
  beforeUnmount(el) {
    const s = el[SLIDE]
    if (!s) return
    s.mo?.disconnect()
    s.ro?.disconnect()
    el.removeEventListener('scroll', s.onScroll)
    s.pill.remove()
    delete el[SLIDE]
  },
}

/* ---------------- 注册 ---------------- */

export function registerMotion(app) {
  app.directive('ink', ink)
  app.directive('slide', slide)
}
