<script setup lang="ts">
defineOptions({ name: 'ConversationSidebar' });

import ConversationItem from './conversation-item.vue';

const chatStore = useChatStore();
const authStore = useAuthStore();
const { conversations, activeConversationId, loadingConversations, showAllConversations } = storeToRefs(chatStore);

const searchText = ref('');

/** 时间分组 */
interface TimeGroup {
  label: string;
  items: Api.Chat.ConversationListItem[];
}

const groupedConversations = computed<TimeGroup[]>(() => {
  const now = dayjs();
  const today: Api.Chat.ConversationListItem[] = [];
  const yesterday: Api.Chat.ConversationListItem[] = [];
  const thisWeek: Api.Chat.ConversationListItem[] = [];
  const earlier: Api.Chat.ConversationListItem[] = [];

  let list = conversations.value;
  // 搜索过滤
  if (searchText.value.trim()) {
    const kw = searchText.value.trim().toLowerCase();
    list = list.filter(c => (c.title || '新对话').toLowerCase().includes(kw));
  }

  for (const c of list) {
    const d = dayjs(c.lastActiveAt || c.createdAt);
    const diffDays = now.diff(d, 'day');
    if (diffDays === 0) {
      today.push(c);
    } else if (diffDays === 1) {
      yesterday.push(c);
    } else if (diffDays < 7) {
      thisWeek.push(c);
    } else {
      earlier.push(c);
    }
  }

  const groups: TimeGroup[] = [];
  if (today.length) groups.push({ label: '今天', items: today });
  if (yesterday.length) groups.push({ label: '昨天', items: yesterday });
  if (thisWeek.length) groups.push({ label: '本周', items: thisWeek });
  if (earlier.length) groups.push({ label: '更早', items: earlier });
  return groups;
});

/** 切换查看模式时重新加载 */
watch(showAllConversations, () => {
  chatStore.refreshConversations();
});

onMounted(async () => {
  await chatStore.refreshConversations();
  if (conversations.value.length > 0 && !activeConversationId.value) {
    // 优先选中最近有消息的对话，跳过空对话
    const recent = conversations.value.find(c => c.messageCount > 0) || conversations.value[0];
    if (recent) {
      activeConversationId.value = recent.conversationId;
      await chatStore.loadConversationMessages(recent.conversationId);
    }
  }
});

async function handleNewConversation() {
  const newId = await chatStore.createConversation();
  if (newId) {
    await chatStore.switchConversation(newId);
  }
}

function handleToggleAll(val: boolean) {
  showAllConversations.value = val;
}

function handleRename(conversationId: string, title: string) {
  chatStore.renameConversation(conversationId, title);
}

async function handleDelete(conversationId: string) {
  window.$dialog?.warning({
    title: '删除对话',
    content: '确定要删除这个对话吗？删除后无法恢复。',
    positiveText: '确定',
    negativeText: '取消',
    onPositiveClick: async () => {
      await chatStore.deleteConversation(conversationId);
    }
  });
}
</script>

<template>
  <div class="conversation-sidebar flex h-full flex-col border-r border-[rgb(var(--base-text-color)/0.08)] bg-[rgb(var(--container-bg-color))]">
    <div class="sidebar-header shrink-0 p-3">
      <NInput
        :value="searchText"
        placeholder="搜索对话..."
        clearable
        size="small"
        class="mb-3"
        @update:value="searchText = $event"
      >
        <template #prefix>
          <icon-mdi:magnify class="text-16px" />
        </template>
      </NInput>
      <NButton block secondary @click="handleNewConversation">
        <template #icon>
          <icon-mdi:plus class="text-18px" />
        </template>
        新对话
      </NButton>
      <div v-if="authStore.isAdmin" class="mt-2 flex items-center gap-2 text-11px color-[rgb(var(--base-text-color)/0.48)]">
        <NSwitch
          :value="showAllConversations"
          size="small"
          @update:value="handleToggleAll"
        />
        <span>查看所有用户</span>
      </div>
    </div>
    <NScrollbar class="flex-1">
      <NSpin :show="loadingConversations">
        <div v-if="groupedConversations.length === 0 && !loadingConversations" class="flex-col-center py-12 text-13px color-[rgb(var(--base-text-color)/0.4)]">
          <icon-solar:chat-square-like-bold-duotone class="mb-3 text-32px text-primary" />
          <template v-if="searchText">无匹配对话</template>
          <template v-else>暂无对话记录</template>
        </div>
        <div v-for="group in groupedConversations" :key="group.label">
          <div class="px-4 pt-3 pb-1 text-11px font-600 color-[rgb(var(--base-text-color)/0.36)] uppercase tracking-wider">
            {{ group.label }}
          </div>
          <ConversationItem
            v-for="conv in group.items"
            :key="conv.conversationId"
            :conversation="conv"
            :active="conv.conversationId === activeConversationId"
            @click="chatStore.switchConversation(conv.conversationId)"
            @delete="handleDelete(conv.conversationId)"
            @rename="handleRename(conv.conversationId, $event)"
          />
        </div>
      </NSpin>
    </NScrollbar>
  </div>
</template>
