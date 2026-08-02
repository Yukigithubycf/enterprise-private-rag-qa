<script setup lang="ts">
import { useAuthStore } from '@/store/modules/auth';
import ChatList from './modules/chat-list.vue';
import InputBox from './modules/input-box.vue';
import ConversationSidebar from './modules/conversation-sidebar.vue';

const authStore = useAuthStore();
const chatStore = useChatStore();
const { activeConversationId, conversations } = storeToRefs(chatStore);

const sidebarCollapsed = ref(false);

function toggleSidebar() {
  sidebarCollapsed.value = !sidebarCollapsed.value;
}

const showWelcome = computed(() => conversations.value.length === 0 && !activeConversationId.value);
</script>

<template>
  <div class="paper-page h-full flex flex-col gap-4">
    <div v-if="authStore.isGuest" class="flex items-center gap-2 px-4 py-2 rounded-6px bg-#f0f9ff border border-#bae6fd text-13px color-#0369a1">
      <icon-mdi:information-outline class="text-16px shrink-0" />
      <span>您当前以游客身份访问，仅可使用对话功能。<span class="font-medium">管理员登录</span>后可管理文件和组织标签。</span>
    </div>
    <div class="chat-workspace min-h-0 flex flex-1 gap-0 card-wrapper">
      <ConversationSidebar v-show="!sidebarCollapsed" class="sidebar-panel shrink-0" />
      <div v-show="!sidebarCollapsed" class="sidebar-divider shrink-0" />
      <div class="paper-stage min-h-0 flex flex-col flex-1 min-w-0 relative">
        <NButton quaternary circle size="small" class="sidebar-toggle-btn z-10" @click="toggleSidebar">
          <template #icon>
            <icon-line-md:menu-fold-right v-if="sidebarCollapsed" class="text-18px" />
            <icon-line-md:menu-fold-left v-else class="text-18px" />
          </template>
        </NButton>
        <!-- 欢迎页：未选中对话时显示 -->
        <div v-if="showWelcome" class="flex-col-center flex-1 gap-4 py-12">
          <div class="welcome-icon flex-center">
            <icon-solar:chat-square-like-bold-duotone class="text-48px text-primary" />
          </div>
          <h2 class="m-0 text-22px font-700">欢迎使用知识库问答</h2>
          <p class="m-0 max-w-480px text-center text-14px color-[rgb(var(--base-text-color)/0.52)]">
            点击左侧「新对话」开始提问，或选择一个已有的对话继续交流。
            系统会在授权范围内检索企业私有文档，为您提供可追溯来源的答案。
          </p>
        </div>
        <ChatList v-else />
      </div>
    </div>
    <InputBox />
  </div>
</template>

<style scoped>
.sidebar-panel {
  width: 280px;
}
.sidebar-divider {
  width: 1px;
  background: rgb(var(--base-text-color) / 0.06);
}
.chat-workspace {
  overflow: hidden;
}
.welcome-icon {
  width: 96px;
  height: 96px;
  border-radius: 16px;
  background: rgb(var(--primary-color) / 0.06);
  border: 1px solid rgb(var(--primary-color) / 0.1);
}
.sidebar-toggle-btn {
  position: absolute;
  top: 0px;
  left: 4px;
}
html.dark .sidebar-toggle-btn {
  color: rgb(var(--base-text-color) / 0.6);
}
</style>
