# 多对话系统 - 技术路线

## 目标

参考豆包（字节跳动 AI 助手）实现完整的对话管理功能：
1. 用户可新建对话，旧对话保留在侧边栏
2. 点击历史对话可切换进入，继续聊天
3. 对话自动以第一条消息为标题
4. 支持删除对话
5. 支持游客和管理员

---

## 当前状态（已完成的基础设施）

### 后端
- [x] Redis ZSET `user:{userId}:conversations` — 对话列表，按活跃时间排序
- [x] Redis HASH `conversation:{id}:meta` — 对话元数据（标题、创建时间、最后活跃时间、消息数、最后消息预览）
- [x] Redis String `conversation:{id}` — 消息 JSON 数组（最多 20 条，7 天 TTL）
- [x] `GET /list` — 获取对话列表（从 ZSET + meta 读取）
- [x] `POST /create` — 创建新对话（UUID + ZSET + meta 初始化）
- [x] `GET /{id}/messages` — 获取指定对话消息（含归属验证）
- [x] `DELETE /{id}` — 删除对话（清理 ZSET、meta、消息）
- [x] `PUT /active` — 切换活跃对话
- [x] `ChatHandler.processMessage` 支持 `conversationId` 参数（含懒注册）
- [x] `ChatWebSocketHandler` 解析 `type: "chat"` JSON 消息
- [x] `updateConversationMeta` — 首次消息自动设标题，实时更新预览等

### 前端
- [x] TypeScript 类型定义（`ConversationListItem`, `WsChatMessage`, `CreateConversationResponse`）
- [x] `chatStore` — `fetchConversations`, `createConversation`, `deleteConversation`, `loadConversationMessages`, `switchConversation`, `sendMessage`
- [x] `conversation-sidebar.vue` — 左侧 280px 侧边栏，新对话按钮 + 列表
- [x] `conversation-item.vue` — 对话项（标题/预览/时间/悬停删除）
- [x] 聊天页面两栏布局
- [x] `input-box.vue` 通过 `sendMessage()` 发送 JSON 格式消息
- [x] `chat-list.vue` 移除直接 API 调用，消息由 store 驱动

---

## 已知问题 & 待修复 (Phase 0 — 快速修复)

### P0-1: 对话列表在发送消息后不自动刷新
**现象**: 新对话创建后，发送第一条消息，侧边栏列表项仍显示"新对话"（title 为空），最后消息预览也不更新。
**原因**: 后端的 `updateConversationMeta` 已在消息完成后更新 Redis meta，但前端没有在消息完成后重新拉取对话列表。
**修复**: 在 `input-box.vue` 的 WebSocket `completion` / `stop` 事件处理中，`await chatStore.fetchConversations()`。

### P0-2: 首次发送消息需要选中对话
**现象**: 页面加载后没有活跃对话，需要在侧边栏先点击"新对话"才能聊天。
**原因**: 自动创建逻辑在 `sendMessage()` 中，但如果用户想先看到已有对话列表再操作，流程不够流畅。
**修复**: 页面加载时如果没有任何对话，自动调用 `createConversation()` 并设为活跃。或者保留当前"发送即创建"逻辑，确保发送时自动创建。

### P0-3: 对话删除后列表刷新
**现象**: 删除对话后侧边栏不更新。
**原因**: `deleteConversation` 方法已调用 `fetchConversations()`，需确认调用正常。
**验证**: 检查 `conversation-sidebar.vue` 的 `handleDelete` 是否正确触发 `chatStore.deleteConversation()`。

### P0-4: 游客对话隔离
**现象**: 所有游客共享同一个 `user:guest:conversations` ZSET。
**修复**: 后续优化，见 Phase 3。

---

## Phase 1 — 核心功能完善

### 1.1 对话标题智能生成
**当前**: 标题为第一条消息截断 40 字。
**增强**: 可考虑：
- 如果第一条消息过长但未截到完整语义，使用 LLM 生成简短标题
- 优先方案：保持现有截断方案，确保前端显示良好

### 1.2 对话列表排序逻辑优化
**当前**: 按 `lastActiveAt` 倒序（最近活跃的在最上面）。
**增强**: 
- 新对话（无消息）排在最上面
- 支持置顶功能（后续）

### 1.3 空状态引导
**当前**: 无对话时显示"暂无对话记录"。
**增强**:
- 首次使用时显示引导文字："点击「新对话」开始"
- 或直接自动创建一个对话并选中

### 1.4 对话重命名
**后续**: 支持用户手动修改对话标题

---

## Phase 2 — 聊天记录 & 聊天助手整合

### 2.1 合并 `chat-history` 页面到聊天助手
**当前**: 存在独立的 `/chat-history` 路由（仅管理员可见），展示所有对话。
**目标**: 
- 删除 `/chat-history` 路由
- 管理员在聊天助手侧边栏可查看所有用户的对话（管理员特权）
- 普通用户只看自己的对话

### 2.2 对话搜索
**目标**: 在侧边栏顶部添加搜索框，支持按标题搜索对话

### 2.3 对话导出
**目标**: 支持导出整个对话为 Markdown/文本

### 2.4 对话时间线
**目标**: 侧边栏对话按时间分组（今天、昨天、本周、更早）

---

## Phase 3 — 权限 & 隔离优化

### 3.1 游客对话隔离
**当前**: 所有游客共享 `user:guest:conversations`
**目标**: 
- 前端生成 `guestSessionId`（存储在 `sessionStorage`）
- Redis key 改为 `user:guest:{sessionId}:conversations`
- 每个浏览器会话独立的对话列表

### 3.2 管理员查看所有对话
**当前**: `AdminController` 有 `getAllConversations` 但扫描 `user:*:current_conversation`
**目标**: 
- 管理员在侧边栏可切换查看"我的对话" / "所有用户对话"
- 使用 `KEYS user:*:conversations` 扫描所有用户

---

## Phase 4 — 性能 & 持久化

### 4.1 对话消息懒加载
**当前**: 切换对话时一次加载所有消息
**目标**: 消息超过一定数量时分页加载

### 4.2 MySQL 持久化备份
**当前**: 对话仅存在 Redis（7 天 TTL），过期后丢失
**目标**: 
- 在 `ChatHandler.updateConversationHistory` 中异步写入 MySQL
- `ConversationService` 已有 JPA 实体，可直接复用
- 增加 Redis → MySQL 的定期同步任务

### 4.3 对话列表缓存策略
**当前**: 每次打开侧边栏都从 Redis ZSET 拉取
**目标**: 前端缓存对话列表，仅在发送消息/删除对话后刷新

---

## Phase 5 — UI/UX 优化

### 5.1 侧边栏折叠/展开
**目标**: 移动端或小屏幕时可折叠侧边栏

### 5.2 对话项长按菜单
**目标**: 长按对话项弹出操作菜单（重命名、置顶、导出、删除）

### 5.3 新对话欢迎页
**目标**: 选中空白对话时，聊天区显示欢迎引导（类似豆包的欢迎页）

---

## 数据流图

```
用户点击发送
  │
  ├─ 无活跃对话 → createConversation() → POST /create → 获得 conversationId
  │
  └─ sendMessage(text)
       │
       └─ WebSocket → JSON { type:"chat", conversationId, message }
            │
            └─ ChatWebSocketHandler.handleTextMessage
                 │ type="chat" → chatHandler.processMessage(userId, text, convId, session)
                 │
                 ├─ conversationId 为空? → getOrCreateConversationId (旧逻辑)
                 ├─ conversationId 非空? → 验证 ZSET 归属 → 懒注册
                 │
                 ├─ getConversationHistory(convId) → Redis conversation:{id}
                 ├─ RAG Pipeline → DeepSeek 流式响应
                 │
                 └─ completeResponse
                      └─ updateConversationHistory → 追加消息
                           ├─ 截断到 20 条
                           └─ updateConversationMeta → 更新标题/预览/时间
                                ├─ Redis HASH conversation:{id}:meta
                                └─ Redis ZSET user:{userId}:conversations (更新 score)
```

---

## 实现优先级

| 优先级 | 阶段 | 内容 | 工作量 |
|--------|------|------|--------|
| P0 | 快速修复 | 修复对话列表刷新、自动创建等已知问题 | 1-2h |
| P1 | Phase 1 | 空状态引导、标题优化 | 1-2h |
| P2 | Phase 2 | 合并聊天记录页面、搜索、时间分组 | 3-4h |
| P3 | Phase 3 | 游客隔离、管理员全量查看 | 2-3h |
| P4 | Phase 4 | 消息分页、MySQL 备份 | 3-4h |
| P5 | Phase 5 | UI 优化（折叠、长按菜单、欢迎页） | 2-3h |
