<script setup lang="ts">
import { NScrollbar } from 'naive-ui';
import { VueMarkdownItProvider } from 'vue-markdown-shiki';
import ChatMessage from './chat-message.vue';

defineOptions({
  name: 'ChatList'
});

const chatStore = useChatStore();
const { list, activeConversationId } = storeToRefs(chatStore);

const suggestedQuestions = [
  '查询最新报销制度中的审批流程',
  '总结项目交付文档中的风险项',
  '检索某个客户方案的关键结论'
];

const scrollbarRef = ref<InstanceType<typeof NScrollbar>>();

watch(() => [...list.value], scrollToBottom);

function scrollToBottom() {
  setTimeout(() => {
    scrollbarRef.value?.scrollBy({
      top: 999999999999999,
      behavior: 'auto'
    });
  }, 100);
}

onMounted(() => {
  chatStore.scrollToBottom = scrollToBottom;
});

function fillQuestion(question: string) {
  chatStore.input.message = question;
}
</script>

<template>
  <Suspense>
    <NScrollbar ref="scrollbarRef" class="h-0 flex-auto pt-8px">
      <VueMarkdownItProvider>
        <ChatMessage v-for="(item, index) in list" :key="index" :msg="item" />
      </VueMarkdownItProvider>
      <div v-if="!list.length" class="empty-workbench flex-col items-center justify-center py-22">
          <div class="empty-mark flex-center">
            <icon-solar:chat-square-like-bold-duotone class="text-30px text-primary" />
          </div>
          <h2 class="mb-2 mt-5 text-20px font-600">开始一次知识库问答</h2>
          <p class="m-0 max-w-560px text-center text-14px color-[rgb(var(--base-text-color)/0.58)]">
            系统会在授权范围内检索企业私有文档，并在回答中保留可追溯来源。
          </p>
          <div class="mt-6 flex flex-wrap justify-center gap-3">
            <NButton v-for="question in suggestedQuestions" :key="question" secondary @click="fillQuestion(question)">
              {{ question }}
            </NButton>
          </div>
        </div>
    </NScrollbar>
  </Suspense>
</template>

<style scoped lang="scss">
.empty-workbench {
  min-height: 420px;
}

.empty-mark {
  width: 64px;
  height: 64px;
  border: 1px solid rgb(var(--primary-color) / 0.12);
  border-radius: 8px;
  background: rgb(var(--primary-color) / 0.08);
}

:deep(.n-button) {
  border-radius: 6px;
}
</style>
