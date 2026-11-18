/**
 * v-ink：给文字分段切换（.seg / 登录页 .modes）加一条会"滑动"的下划线。
 *
 * 原来的做法是选中项自己画 border-bottom，切换时下划线是瞬间跳过去的；
 * 这里在容器里放一条绝对定位的墨线，选中项（.on）变化时用 transform + width 平移过去。
 * 没有 JS / 指令没生效时，CSS 里的 border-bottom 仍然兜底（见 base.css 的 .has-ink 规则）。
 */
const STATE = Symbol('ink')

function place(el, animate = true) {
  const s = el[STATE]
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
    // 强制回流后恢复过渡，首次定位不做动画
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
    el[STATE] = s
    place(el, false)
    // 选中项是通过 class 切换的，监听子元素 class 变化即可
    s.mo = new MutationObserver(() => place(el))
    s.mo.observe(el, { subtree: true, attributes: true, attributeFilter: ['class'], childList: true })
    if (typeof ResizeObserver !== 'undefined') {
      s.ro = new ResizeObserver(() => place(el, false))
      s.ro.observe(el)
    }
  },
  updated(el) {
    place(el)
  },
  beforeUnmount(el) {
    const s = el[STATE]
    if (!s) return
    s.mo?.disconnect()
    s.ro?.disconnect()
    s.bar.remove()
    delete el[STATE]
  },
}
