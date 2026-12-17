<script setup lang="ts">
import Icon from './Icon.vue'

type Tone = 'ok' | 'fail' | 'accent' | 'info' | 'unknown' | 'neutral' | 'solid-ok' | 'solid-fail'

withDefaults(
  defineProps<{
    tone?: Tone
    icon?: string
    dashed?: boolean
  }>(),
  { tone: 'neutral', icon: '', dashed: false },
)
</script>

<template>
  <span class="pill" :class="[`pill--${tone}`, { 'pill--unknown': dashed && tone === 'neutral' }]">
    <Icon v-if="icon" :name="icon" :size="12" class="pill__glyph" />
    <slot />
  </span>
</template>
