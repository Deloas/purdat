<script setup lang="ts">
import { onBeforeUnmount, ref } from 'vue'
import Icon from './Icon.vue'

const props = withDefaults(defineProps<{ text: string; label?: string; dark?: boolean }>(), {
  label: '复制',
  dark: false,
})

const copied = ref(false)
let timer: ReturnType<typeof setTimeout> | undefined

async function copy() {
  const text = props.text ?? ''
  let ok = false
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text)
      ok = true
    }
  } catch {
    ok = false
  }
  if (!ok) {
    // 非安全上下文（http 内网 IP）兜底
    const ta = document.createElement('textarea')
    ta.value = text
    ta.setAttribute('readonly', '')
    ta.style.position = 'fixed'
    ta.style.opacity = '0'
    document.body.appendChild(ta)
    ta.select()
    try {
      ok = document.execCommand('copy')
    } catch {
      ok = false
    }
    document.body.removeChild(ta)
  }
  if (ok) {
    copied.value = true
    clearTimeout(timer)
    timer = setTimeout(() => (copied.value = false), 1800)
  }
}

onBeforeUnmount(() => clearTimeout(timer))
</script>

<template>
  <span class="copy-control" style="display: inline-flex; align-items: center; gap: 8px">
    <button
      type="button"
      class="btn btn--small"
      :class="dark ? 'btn--on-dark' : ''"
      :aria-label="copied ? '已复制到剪贴板' : label"
      @click="copy"
    >
      <Icon :name="copied ? 'check' : 'copy'" :size="13" />
      {{ copied ? '已复制' : label }}
    </button>
    <span class="visually-hidden" role="status" aria-live="polite">{{ copied ? '已复制到剪贴板' : '' }}</span>
  </span>
</template>
