<script setup lang="ts">
import AppHeader from './components/AppHeader.vue'
</script>

<template>
  <a class="skip-link" href="#main">跳到报告正文</a>
  <AppHeader />
  <RouterView v-slot="{ Component }">
    <component :is="Component" />
  </RouterView>
</template>
