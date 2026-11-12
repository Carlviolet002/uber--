import { ref, onMounted, onBeforeUnmount } from 'vue'

/**
 * 断点监听：手机 <768 / 平板 768-1023 / 桌面 >=1024
 * 用 matchMedia 监听而非轮询 innerWidth，避免 resize 抖动。
 * 与 styles/responsive.css 中的 @media 断点保持一致。
 */
export function useBreakpoint() {
  const mq = window.matchMedia('(max-width: 767px)')
  const isMobile = ref(mq.matches)

  const onChange = (e) => {
    isMobile.value = e.matches
  }

  onMounted(() => {
    isMobile.value = mq.matches
    mq.addEventListener('change', onChange)
  })

  onBeforeUnmount(() => {
    mq.removeEventListener('change', onChange)
  })

  return { isMobile }
}
