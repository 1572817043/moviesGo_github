import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

/**
 * 触底自动加载：把 sentinel 放在列表末尾，进入视口且 canLoad() 为真时调用 loadMore。
 * 不支持 IntersectionObserver 的环境下不报错，只是不自动加载。
 */
export function useInfiniteScroll(canLoad, loadMore) {
  const sentinel = ref(null)
  let observer = null
  let lastCheck = 0

  const trigger = () => {
    if (canLoad()) loadMore()
  }

  // 滚动兜底：部分环境下 IntersectionObserver 不触发，用时间戳节流的 scroll 监听补上
  const onScroll = () => {
    const now = Date.now()
    if (now - lastCheck < 150) return
    lastCheck = now
    const el = sentinel.value
    if (el && el.getBoundingClientRect().top < window.innerHeight + 240) {
      trigger()
    }
  }

  onMounted(() => {
    window.addEventListener('scroll', onScroll, { passive: true })
    if (typeof IntersectionObserver === 'undefined') return
    observer = new IntersectionObserver((entries) => {
      if (entries.some((entry) => entry.isIntersecting)) trigger()
    }, { rootMargin: '240px 0px' })
    if (sentinel.value) observer.observe(sentinel.value)
  })

  watch(sentinel, (el, old) => {
    if (!observer) return
    if (old) observer.unobserve(old)
    if (el) observer.observe(el)
  })

  onBeforeUnmount(() => {
    if (observer) observer.disconnect()
    window.removeEventListener('scroll', onScroll)
  })

  return { sentinel }
}
