import { onMounted, onUnmounted, ref } from 'vue'

/**
 * 断点与 styles/base.css 里的 --shell-w 保持一致：720px 以下按手机处理。
 * 用 matchMedia 而不是监听 resize，从根上跟着浏览器的媒体查询走，避免抖动。
 */
export function useIsMobile(maxWidth = 720) {
  const supported = typeof window !== 'undefined' && typeof window.matchMedia === 'function'
  const mq = supported ? window.matchMedia(`(max-width: ${maxWidth}px)`) : null
  const isMobile = ref(mq ? mq.matches : false)

  const onChange = (e) => {
    isMobile.value = e.matches
  }

  onMounted(() => {
    if (!mq) return
    isMobile.value = mq.matches
    // 老 Safari 只有 addListener
    if (mq.addEventListener) mq.addEventListener('change', onChange)
    else mq.addListener(onChange)
  })

  onUnmounted(() => {
    if (!mq) return
    if (mq.removeEventListener) mq.removeEventListener('change', onChange)
    else mq.removeListener(onChange)
  })

  return isMobile
}
