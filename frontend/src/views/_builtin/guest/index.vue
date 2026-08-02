<script setup lang="ts">
import { useRouter } from 'vue-router';
import { useAuthStore } from '@/store/modules/auth';

const authStore = useAuthStore();
const router = useRouter();

onMounted(async () => {
  await authStore.guestLogin();
  router.replace('/chat');
});
</script>

<template>
  <div class="flex-center size-full text-14px color-[rgb(var(--base-text-color)/0.56)]">正在进入问答工作台...</div>
</template>
