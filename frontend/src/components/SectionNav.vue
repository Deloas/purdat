<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'

export interface NavItem {
  id: string
  index: string
  label: string
}

const props = defineProps<{ items: NavItem[] }>()
// 顶部 hero 区默认高亮第一节；任何时刻都有唯一 active，不残留上一次 IO 状态
const activeId = ref<string>(props.items[0]?.id ?? '')
const navEl = ref<HTMLElement | null>(null)
let ticking = false

// 判定线 = 吸顶页头 + 目录条实测高度 + 呼吸间距。
// 两个高度都从真实布局取（目录条改版/换行后不再漂移），禁止写死魔数。
const SPY_GAP = 16

function spyOffset(): number {
  const headerH = document.querySelector<HTMLElement>('.app-header')?.offsetHeight ?? 56
  return headerH + (navEl.value?.offsetHeight ?? 40) + SPY_GAP
}

function recompute() {
  ticking = false
  const offset = spyOffset()
  let current = ''
  for (const item of props.items) {
    const el = document.getElementById(item.id)
    if (!el) continue
    if (el.getBoundingClientRect().top - offset <= 0) current = item.id
  }
  // 滚到页面底部时，最后一节可能仍短于判定线，强制收口
  if (window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 6) {
    current = props.items[props.items.length - 1]?.id ?? current
  }
  activeId.value = current || props.items[0]?.id || ''
}

function schedule() {
  if (!ticking) {
    ticking = true
    requestAnimationFrame(recompute)
  }
}

onMounted(() => {
  recompute()
  window.addEventListener('scroll', schedule, { passive: true })
  window.addEventListener('resize', schedule)
})

onBeforeUnmount(() => {
  window.removeEventListener('scroll', schedule)
  window.removeEventListener('resize', schedule)
})
</script>

<template>
  <nav ref="navEl" class="toc" aria-label="报告目录">
    <div class="shell toc__inner">
      <span class="toc__caption" aria-hidden="true">目录</span>
      <ol class="toc__list">
        <li v-for="item in items" :key="item.id" class="toc__item">
          <a
            class="toc__link"
            :href="`#${item.id}`"
            :aria-current="activeId === item.id ? 'location' : undefined"
            :class="{ 'is-active': activeId === item.id }"
          >
            <span class="toc__index" aria-hidden="true">{{ item.index }}</span>
            <span class="toc__label">{{ item.label }}</span>
          </a>
        </li>
      </ol>
    </div>
  </nav>
</template>
