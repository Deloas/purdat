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
let ticking = false

// 吸顶 header(56) + subnav(46) + 呼吸间距
const SPY_OFFSET = 132

function recompute() {
  ticking = false
  let current = ''
  for (const item of props.items) {
    const el = document.getElementById(item.id)
    if (!el) continue
    if (el.getBoundingClientRect().top - SPY_OFFSET <= 0) current = item.id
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
  <nav class="subnav" aria-label="报告小节导航">
    <div class="shell subnav__inner">
      <a
        v-for="item in items"
        :key="item.id"
        class="subnav__link"
        :href="`#${item.id}`"
        :aria-current="activeId === item.id ? 'true' : undefined"
        :class="{ 'is-active': activeId === item.id }"
      >
        <span class="subnav__index" aria-hidden="true">{{ item.index }}</span>
        {{ item.label }}
      </a>
    </div>
  </nav>
</template>
