<script setup lang="ts">
import Icon from './Icon.vue'

defineProps<{ runCode?: string; source?: 'api' | 'fixture' }>()
</script>

<template>
  <header class="app-header">
    <div class="shell app-header__inner">
      <a class="brand" href="/" aria-label="DB Rehearsal 返回首页">
        <svg class="brand__mark" viewBox="0 0 24 24" fill="none" aria-hidden="true" focusable="false">
          <ellipse cx="12" cy="5.5" rx="7.5" ry="2.8" stroke="currentColor" stroke-width="1.5" />
          <path
            d="M4.5 5.5v6c0 1.55 3.36 2.8 7.5 2.8s7.5-1.25 7.5-2.8v-6M4.5 11.5v6c0 1.55 3.36 2.8 7.5 2.8s7.5-1.25 7.5-2.8v-6"
            stroke="currentColor"
            stroke-width="1.5"
          />
        </svg>
        <span class="brand__name">DB Rehearsal</span>
        <span class="brand__tag">变更预演 · 证据报告</span>
      </a>
      <div class="app-header__meta">
        <span v-if="source" class="source-badge" :class="source === 'fixture' ? 'source-badge--fixture' : ''">
          <span class="source-badge__dot" aria-hidden="true"></span>
          {{ source === 'fixture' ? '离线快照' : 'LIVE API' }}
        </span>
        <code v-if="runCode" class="app-header__code" translate="no">{{ runCode }}</code>
        <a class="btn btn--small" href="/">
          <Icon name="plus" :size="13" />新建预演
        </a>
      </div>
    </div>
  </header>
</template>
