<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import Icon from './Icon.vue'
import BrandMark from './BrandMark.vue'

defineProps<{ runCode?: string; source?: 'api' | 'fixture' }>()

const route = useRoute()
// 入口页本身就是「新建预演」，头部不再重复展示该按钮。
const isEntry = computed(() => route.name === 'entry' || route.path === '/')
</script>

<template>
  <header class="app-header">
    <div class="shell app-header__inner">
      <RouterLink class="brand" to="/" aria-label="朴数 Purdat，返回新建预演页">
        <BrandMark :size="32" class="brand__mark" />
        <span class="brand__name">
          <span class="brand__zh">朴数</span>
          <span class="brand__sep" aria-hidden="true"></span>
          <span class="brand__en" translate="no">Purdat</span>
        </span>
        <span class="brand__tag">变更预演 · 证据报告</span>
      </RouterLink>
      <div class="app-header__meta">
        <span v-if="source" class="source-badge" :class="source === 'fixture' ? 'source-badge--fixture' : ''">
          <span class="source-badge__dot" aria-hidden="true"></span>
          {{ source === 'fixture' ? '离线快照' : 'LIVE API' }}
        </span>
        <code v-if="runCode" class="app-header__code" translate="no">{{ runCode }}</code>
        <RouterLink v-if="!isEntry" class="btn btn--small" to="/">
          <Icon name="plus" :size="13" />新建预演
        </RouterLink>
      </div>
    </div>
  </header>
</template>
