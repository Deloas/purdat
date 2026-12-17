<script setup lang="ts">
import Icon from './Icon.vue'
import CopyButton from './CopyButton.vue'

withDefaults(
  defineProps<{
    title: string
    text: string | null | undefined
    icon?: string
    tight?: boolean
    copyLabel?: string
  }>(),
  { icon: 'doc', tight: false, copyLabel: '复制' },
)
</script>

<template>
  <figure class="evidence">
    <div class="evidence__bar">
      <span class="evidence__title">
        <Icon :name="icon" :size="13" />
        <span class="break-anywhere">{{ title }}</span>
      </span>
      <CopyButton :text="text ?? ''" :label="copyLabel" dark />
    </div>
    <pre class="evidence__body" :class="{ 'evidence__body--tight': tight }">{{ text ?? '（未采集）' }}</pre>
  </figure>
</template>
