import type { Directive } from 'vue'

/**
 * v-reveal="delayMs?"：进入视口一次后加 .reveal--in。
 * 纯 transform/opacity；prefers-reduced-motion 时直接就位（CSS 也有兜底）。
 */
export const vReveal: Directive<HTMLElement, number | string | undefined> = {
  mounted(el, binding) {
    el.classList.add('reveal')
    const delay = Number(binding.value ?? 0)
    if (Number.isFinite(delay) && delay > 0) el.style.transitionDelay = `${delay}ms`

    const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    if (reduce || typeof IntersectionObserver === 'undefined') {
      el.classList.add('reveal--in')
      return
    }

    const io = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            el.classList.add('reveal--in')
            io.disconnect()
          }
        }
      },
      { threshold: 0.1, rootMargin: '0px 0px -6% 0px' },
    )
    io.observe(el)
  },
}
