import { useWebSocket } from '@vueuse/core';
import { localStg } from '@/utils/storage';

export const useChatStore = defineStore(SetupStoreId.Chat, () => {
  const activeConversationId = ref<string>('');
  const conversations = ref<Api.Chat.ConversationListItem[]>([]);
  const input = ref<Api.Chat.Input>({ message: '' });
  const list = ref<Api.Chat.Message[]>([]);
  const loadingConversations = ref(false);

  const store = useAuthStore();

  /** 游客会话 ID —— 用于隔离不同游客浏览器会话的对话 */
  function getGuestSessionId(): string {
    let sid = sessionStorage.getItem('guestSessionId');
    if (!sid) {
      sid = crypto.randomUUID ? crypto.randomUUID() : `${Date.now()}-${Math.random().toString(36).slice(2)}`;
      sessionStorage.setItem('guestSessionId', sid);
    }
    return sid;
  }

  function guestParams(): Record<string, string> {
    // 使用 localStg 直接判断，避免 userInfo.role 异步加载导致的竞态
    const isGuestUser = store.isGuest || Boolean(localStg.get('isGuest'));
    if (isGuestUser) {
      return { guestSessionId: getGuestSessionId() };
    }
    return {};
  }

  const {
    status: wsStatus,
    data: wsData,
    send: wsSend,
    open: wsOpen,
    close: wsClose
  } = useWebSocket(`/proxy-ws/chat/${store.token}`, {
    autoReconnect: true
  });

  const scrollToBottom = ref<null | (() => void)>(null);

  /** 获取对话列表 */
  async function fetchConversations() {
    loadingConversations.value = true;
    const { error, data } = await request<Api.Chat.ConversationListItem[]>({
      url: 'users/conversation/list',
      params: guestParams()
    });
    if (!error && data) {
      conversations.value = data;
    }
    loadingConversations.value = false;
  }

  /** 创建新对话 */
  async function createConversation(): Promise<string> {
    const { error, data } = await request<Api.Chat.CreateConversationResponse>({
      url: 'users/conversation/create',
      method: 'POST',
      params: guestParams()
    });
    if (!error && data) {
      await fetchConversations();
      return data.conversationId;
    }
    return '';
  }

  /** 删除对话 */
  async function deleteConversation(conversationId: string) {
    const { error } = await request({
      url: `users/conversation/${conversationId}`,
      method: 'DELETE',
      params: guestParams()
    });
    if (!error) {
      if (activeConversationId.value === conversationId) {
        activeConversationId.value = '';
        list.value = [];
      }
      await fetchConversations();
    }
  }

  /** 加载指定对话的消息 */
  async function loadConversationMessages(conversationId: string) {
    const { error, data } = await request<Api.Chat.Message[]>({
      url: `users/conversation/${conversationId}/messages`,
      params: guestParams()
    });
    if (!error && data) {
      list.value = data;
    }
  }

  const showAllConversations = ref(false);

  /** 管理员获取所有用户的对话 */
  async function fetchAllConversations() {
    loadingConversations.value = true;
    const { error, data } = await request<Api.Chat.ConversationListItem[]>({
      url: 'users/conversation/admin-list'
    });
    if (!error && data) {
      conversations.value = data;
    }
    loadingConversations.value = false;
  }

  /** 被 fetchConversations 覆盖的包装方法：根据 showAll 切换数据源 */
  async function refreshConversations() {
    if (store.isAdmin && showAllConversations.value) {
      await fetchAllConversations();
    } else {
      await fetchConversations();
    }
  }

  /** 重命名对话 */
  async function renameConversation(conversationId: string, title: string) {
    const { error } = await request({
      url: `users/conversation/${conversationId}/rename`,
      method: 'PUT',
      data: { title },
      params: guestParams()
    });
    if (!error) {
      await fetchConversations();
    }
  }

  /** 切换对话 */
  async function switchConversation(conversationId: string) {
    if (activeConversationId.value === conversationId) return;
    activeConversationId.value = conversationId;
    list.value = [];
    await loadConversationMessages(conversationId);
  }

  /** 发送消息（JSON 格式，包含 conversationId） */
  async function sendMessage(message: string) {
    if (!message.trim()) return;

    // 无活跃对话时自动创建
    if (!activeConversationId.value) {
      const newId = await createConversation();
      if (!newId) return;
      activeConversationId.value = newId;
    }

    const payload: Api.Chat.WsChatMessage & { guestSessionId?: string } = {
      type: 'chat',
      conversationId: activeConversationId.value,
      message,
      ...guestParams()
    };
    wsSend(JSON.stringify(payload));
  }

  return {
    activeConversationId,
    conversations,
    input,
    list,
    wsStatus,
    wsData,
    wsSend,
    wsOpen,
    wsClose,
    scrollToBottom,
    loadingConversations,
    fetchConversations,
    createConversation,
    deleteConversation,
    loadConversationMessages,
    switchConversation,
    showAllConversations,
    fetchAllConversations,
    refreshConversations,
    renameConversation,
    sendMessage
  };
});
