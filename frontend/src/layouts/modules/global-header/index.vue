<script setup lang="ts">
import { useAppStore } from '@/store/modules/app';

defineOptions({
  name: 'GlobalHeader'
});

interface Props {
  /** Whether to show the menu toggler */
  showMenuToggler?: App.Global.HeaderProps['showMenuToggler'];
}

defineProps<Props>();

const appStore = useAppStore();
</script>

<template>
  <DarkModeContainer class="ml-12 h-full flex-y-center bg-transparent">
    <div id="header-extra" class="h-full"></div>
    <MenuToggler
      v-if="showMenuToggler && appStore.isMobile"
      :collapsed="appStore.siderCollapse"
      @click="appStore.toggleSiderCollapse"
    />
  </DarkModeContainer>
</template>

<style scoped></style>
