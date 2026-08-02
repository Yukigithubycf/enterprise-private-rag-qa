<script setup lang="ts">
defineOptions({ name: 'ConversationItem' });

const props = defineProps<{
  conversation: Api.Chat.ConversationListItem;
  active: boolean;
}>();

const emit = defineEmits(['click', 'delete', 'rename']);

const showDelete = ref(false);
const isRenaming = ref(false);
const editTitle = ref('');
const editInputRef = ref<HTMLInputElement>();

function startRename() {
  editTitle.value = props.conversation.title || '';
  isRenaming.value = true;
  nextTick(() => editInputRef.value?.focus());
}

function confirmRename() {
  const title = editTitle.value.trim();
  if (title && title !== props.conversation.title) {
    emit('rename', title);
  }
  isRenaming.value = false;
}

function cancelRename() {
  isRenaming.value = false;
}

function formatTime(isoString: string): string {
  if (!isoString) return '';
  const d = dayjs(isoString);
  const now = dayjs();
  const diffMinutes = now.diff(d, 'minute');
  if (diffMinutes < 1) return '刚刚';
  if (diffMinutes < 60) return `${diffMinutes}分钟前`;
  const diffHours = now.diff(d, 'hour');
  if (diffHours < 24) return `${diffHours}小时前`;
  const diffDays = now.diff(d, 'day');
  if (diffDays < 7) return `${diffDays}天前`;
  return d.format('MM-DD');
}
</script>

<template>
  <div
    class="conversation-item relative cursor-pointer px-4 py-3 transition-colors"
    :class="{ 'bg-[rgb(var(--primary-color)/0.08)] border-r-3 border-r-[rgb(var(--primary-color))]': active }"
    @click="emit('click')"
    @mouseenter="showDelete = true"
    @mouseleave="showDelete = false"
  >
    <div v-if="isRenaming" class="item-title flex gap-1">
      <input
        ref="editInputRef"
        v-model="editTitle"
        class="w-full b-none bg-transparent text-14px outline-none"
        @keydown.enter="confirmRename"
        @keydown.escape="cancelRename"
        @blur="confirmRename"
      />
    </div>
    <div
      v-else
      class="item-title truncate text-14px font-500"
      :class="{ 'text-primary': active }"
      @dblclick.stop="startRename"
    >
      {{ conversation.title || '新对话' }}
    </div>
    <div class="item-preview mt-1 truncate text-12px color-[rgb(var(--base-text-color)/0.48)]">
      {{ conversation.lastMessagePreview || '暂无消息' }}
    </div>
    <div class="item-time mt-1 text-11px color-[rgb(var(--base-text-color)/0.36)]">
      {{ formatTime(conversation.lastActiveAt || conversation.createdAt) }}
    </div>
    <NButton
      v-if="showDelete"
      class="!absolute right-2 top-1/2 -translate-y-1/2"
      quaternary
      size="tiny"
      type="error"
      @click.stop="emit('delete')"
    >
      <template #icon>
        <icon-mdi:delete-outline class="text-14px" />
      </template>
    </NButton>
  </div>
</template>
