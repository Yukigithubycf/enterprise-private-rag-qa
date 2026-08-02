package com.yuki.enterprise_private_rag_qa.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yuki.enterprise_private_rag_qa.exception.CustomException;
import com.yuki.enterprise_private_rag_qa.model.User;
import com.yuki.enterprise_private_rag_qa.repository.UserRepository;
import com.yuki.enterprise_private_rag_qa.utils.JwtUtils;
import com.yuki.enterprise_private_rag_qa.utils.LogUtils;
import com.fasterxml.jackson.core.type.TypeReference;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

@RestController
@RequestMapping("/api/v1/users/conversation")
public class ConversationController {

    @Autowired
    private RedisTemplate<String, String> redisTemplate;
    
    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtUtils jwtUtils;
    
    @Autowired
    private ObjectMapper objectMapper;

    /**
     * 查询对话历史，从Redis中获取
     */
    @GetMapping
    public ResponseEntity<?> getConversations(
            @RequestHeader("Authorization") String token,
            @RequestParam(required = false) String start_date,
            @RequestParam(required = false) String end_date) {
        
        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("GET_CONVERSATIONS");
        String username = null;
        try {
            // 从token中提取用户名
            username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
            if (username == null || username.isEmpty()) {
                LogUtils.logUserOperation("anonymous", "GET_CONVERSATIONS", "token_validation", "FAILED_INVALID_TOKEN");
                monitor.end("获取对话历史失败：无效token");
                throw new CustomException("无效的token", HttpStatus.UNAUTHORIZED);
            }
            
            LogUtils.logBusiness("GET_CONVERSATIONS", username, "开始查询用户对话历史");
            
            // 游客用户直接返回空对话列表
            if ("guest".equals(username)) {
                LogUtils.logBusiness("GET_CONVERSATIONS", username, "游客用户，返回空对话历史");
                LogUtils.logUserOperation(username, "GET_CONVERSATIONS", "conversation_history", "SUCCESS_EMPTY_GUEST");
                monitor.end("获取对话历史成功（游客模式）");

                Map<String, Object> response = new HashMap<>();
                response.put("code", 200);
                response.put("message", "获取对话历史成功");
                response.put("data", new ArrayList<>());
                return ResponseEntity.ok().body(response);
            }

            // 获取用户信息
            User user = userRepository.findByUsername(username)
                    .orElseThrow(() -> new CustomException("用户不存在", HttpStatus.NOT_FOUND));
            
            // 尝试不同格式的用户ID来查询Redis
            List<String> possibleUserIds = new ArrayList<>();
            possibleUserIds.add(user.getId().toString());    // 数据库ID（Long转String）
            possibleUserIds.add(username);                 // 用户名
            possibleUserIds.add(String.valueOf(user.getId())); // 另一种数据库ID格式
            
            // 检查所有Redis键，尝试找到与用户相关的会话ID
            List<String> matchingKeys = new ArrayList<>();
            for (String uId : possibleUserIds) {
                String key = "user:" + uId + ":current_conversation";
                String conversationId = redisTemplate.opsForValue().get(key);
                if (conversationId != null) {
                    matchingKeys.add(key);
                    LogUtils.logBusiness("GET_CONVERSATIONS", username, "找到对话会话ID: %s", conversationId);
                    return getConversationsFromRedis(conversationId, username, start_date, end_date, monitor);
                }
                
                LogUtils.logBusiness("GET_CONVERSATIONS", username, "尝试查找Redis键: %s, 结果: 未找到", key);
            }
            
            // 无法找到任何对话记录
            LogUtils.logBusiness("GET_CONVERSATIONS", username, "没有找到对话历史，尝试过的用户ID: %s", possibleUserIds);
            LogUtils.logUserOperation(username, "GET_CONVERSATIONS", "conversation_history", "SUCCESS_EMPTY");
            monitor.end("获取对话历史成功（空结果）");
            
            // 构建统一响应格式
            Map<String, Object> response = new HashMap<>();
            response.put("code", 200);
            response.put("message", "获取对话历史成功");
            response.put("data", new ArrayList<>());
            return ResponseEntity.ok().body(response);
            
        } catch (CustomException e) {
            LogUtils.logBusinessError("GET_CONVERSATIONS", username, "获取对话历史失败: %s", e, e.getMessage());
            monitor.end("获取对话历史失败: " + e.getMessage());
            return ResponseEntity.status(e.getStatus()).body(Map.of("code", e.getStatus().value(), "message", e.getMessage()));
        } catch (Exception e) {
            LogUtils.logBusinessError("GET_CONVERSATIONS", username, "获取对话历史异常: %s", e, e.getMessage());
            monitor.end("获取对话历史异常: " + e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("code", 500, "message", "服务器内部错误: " + e.getMessage()));
        }
    }

    /**
     * 获取用户的所有对话列表
     */
    @GetMapping("/list")
    public ResponseEntity<?> listConversations(@RequestHeader("Authorization") String token,
                                               @RequestParam(required = false) String guestSessionId) {
        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("LIST_CONVERSATIONS");
        String username = null;
        try {
            username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
            if (username == null || username.isEmpty()) {
                throw new CustomException("无效的token", HttpStatus.UNAUTHORIZED);
            }

            String resolvedUserId = resolveUserId(username, guestSessionId);
            List<Map<String, Object>> conversationList = new ArrayList<>();
            String userKey = "user:" + resolvedUserId + ":conversations";

            // 按 score 倒序获取所有对话 ID
            Set<String> convIds = redisTemplate.opsForZSet().reverseRange(userKey, 0, -1);
            if (convIds != null) {
                for (String convId : convIds) {
                    String metaKey = "conversation:" + convId + ":meta";
                    Map<Object, Object> meta = redisTemplate.opsForHash().entries(metaKey);
                    if (meta == null || meta.isEmpty()) {
                        // 清理过期条目
                        redisTemplate.opsForZSet().remove(userKey, convId);
                        continue;
                    }
                    Map<String, Object> item = new HashMap<>();
                    item.put("conversationId", convId);
                    item.put("title", getMetaString(meta, "title"));
                    item.put("createdAt", getMetaString(meta, "createdAt"));
                    item.put("lastActiveAt", getMetaString(meta, "lastActiveAt"));
                    item.put("messageCount", Integer.parseInt(getMetaString(meta, "messageCount", "0")));
                    item.put("lastMessagePreview", getMetaString(meta, "lastMessagePreview"));
                    conversationList.add(item);
                }
            }

            // 排序：空对话（未发消息）在最上面，其余按 ZSET 顺序（最近活跃在前）
            conversationList.sort((a, b) -> {
                int countA = (int) a.getOrDefault("messageCount", 0);
                int countB = (int) b.getOrDefault("messageCount", 0);
                if (countA == 0 && countB != 0) return -1;
                if (countB == 0 && countA != 0) return 1;
                return 0;
            });

            Map<String, Object> response = new HashMap<>();
            response.put("code", 200);
            response.put("message", "获取会话列表成功");
            response.put("data", conversationList);
            monitor.end("获取会话列表成功");
            return ResponseEntity.ok(response);
        } catch (CustomException e) {
            monitor.end("获取会话列表失败");
            return ResponseEntity.status(e.getStatus()).body(Map.of("code", e.getStatus().value(), "message", e.getMessage()));
        } catch (Exception e) {
            monitor.end("获取会话列表异常");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("code", 500, "message", e.getMessage()));
        }
    }

    /**
     * 创建新对话
     */
    @PostMapping("/create")
    public ResponseEntity<?> createConversation(@RequestHeader("Authorization") String token,
                                                @RequestParam(required = false) String guestSessionId) {
        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("CREATE_CONVERSATION");
        String username = null;
        try {
            username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
            if (username == null || username.isEmpty()) {
                throw new CustomException("无效的token", HttpStatus.UNAUTHORIZED);
            }

            String resolvedUserId = resolveUserId(username, guestSessionId);
            String conversationId = UUID.randomUUID().toString();
            long now = System.currentTimeMillis();
            String nowStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));

            // 加入用户的对话 ZSET
            String userKey = "user:" + resolvedUserId + ":conversations";
            redisTemplate.opsForZSet().add(userKey, conversationId, now);
            redisTemplate.expire(userKey, java.time.Duration.ofDays(7));

            // 初始化 meta 哈希
            String metaKey = "conversation:" + conversationId + ":meta";
            Map<String, String> meta = new HashMap<>();
            meta.put("title", "");
            meta.put("createdAt", nowStr);
            meta.put("lastActiveAt", nowStr);
            meta.put("messageCount", "0");
            meta.put("lastMessagePreview", "");
            redisTemplate.opsForHash().putAll(metaKey, meta);
            redisTemplate.expire(metaKey, java.time.Duration.ofDays(7));

            // 设为当前活跃对话
            redisTemplate.opsForValue().set("user:" + resolvedUserId + ":current_conversation", conversationId, java.time.Duration.ofDays(7));

            Map<String, Object> response = new HashMap<>();
            response.put("code", 200);
            response.put("message", "创建会话成功");
            response.put("data", Map.of("conversationId", conversationId));
            monitor.end("创建会话成功");
            return ResponseEntity.ok(response);
        } catch (CustomException e) {
            monitor.end("创建会话失败");
            return ResponseEntity.status(e.getStatus()).body(Map.of("code", e.getStatus().value(), "message", e.getMessage()));
        } catch (Exception e) {
            monitor.end("创建会话异常");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("code", 500, "message", e.getMessage()));
        }
    }

    /**
     * 获取指定对话的消息
     */
    @GetMapping("/{conversationId}/messages")
    public ResponseEntity<?> getConversationMessages(
            @RequestHeader("Authorization") String token,
            @PathVariable String conversationId,
            @RequestParam(required = false) String start_date,
            @RequestParam(required = false) String end_date,
            @RequestParam(required = false) String guestSessionId) {
        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("GET_CONV_MESSAGES");
        String username = null;
        try {
            username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
            if (username == null || username.isEmpty()) {
                throw new CustomException("无效的token", HttpStatus.UNAUTHORIZED);
            }

            String resolvedUserId = resolveUserId(username, guestSessionId);

            // 验证对话归属
            String userKey = "user:" + resolvedUserId + ":conversations";
            Double score = redisTemplate.opsForZSet().score(userKey, conversationId);
            if (score == null) {
                // 也检查 current_conversation 兼容旧数据
                String currentConvId = redisTemplate.opsForValue().get("user:" + resolvedUserId + ":current_conversation");
                if (!conversationId.equals(currentConvId)) {
                    return ResponseEntity.status(HttpStatus.NOT_FOUND)
                            .body(Map.of("code", 404, "message", "对话不存在"));
                }
            }

            return getConversationsFromRedis(conversationId, username, start_date, end_date, monitor);
        } catch (CustomException e) {
            monitor.end("获取对话消息失败");
            return ResponseEntity.status(e.getStatus()).body(Map.of("code", e.getStatus().value(), "message", e.getMessage()));
        } catch (Exception e) {
            monitor.end("获取对话消息异常");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("code", 500, "message", e.getMessage()));
        }
    }

    /**
     * 删除对话
     */
    @DeleteMapping("/{conversationId}")
    public ResponseEntity<?> deleteConversation(
            @RequestHeader("Authorization") String token,
            @PathVariable String conversationId,
            @RequestParam(required = false) String guestSessionId) {
        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("DELETE_CONVERSATION");
        String username = null;
        try {
            username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
            if (username == null || username.isEmpty()) {
                throw new CustomException("无效的token", HttpStatus.UNAUTHORIZED);
            }

            String resolvedUserId = resolveUserId(username, guestSessionId);
            String userKey = "user:" + resolvedUserId + ":conversations";
            redisTemplate.opsForZSet().remove(userKey, conversationId);
            redisTemplate.delete("conversation:" + conversationId);
            redisTemplate.delete("conversation:" + conversationId + ":meta");

            // 如果当前活跃对话是被删除的，清除指针
            String currentKey = "user:" + resolvedUserId + ":current_conversation";
            String currentConvId = redisTemplate.opsForValue().get(currentKey);
            if (conversationId.equals(currentConvId)) {
                redisTemplate.delete(currentKey);
            }

            Map<String, Object> response = new HashMap<>();
            response.put("code", 200);
            response.put("message", "删除会话成功");
            monitor.end("删除会话成功");
            return ResponseEntity.ok(response);
        } catch (CustomException e) {
            monitor.end("删除会话失败");
            return ResponseEntity.status(e.getStatus()).body(Map.of("code", e.getStatus().value(), "message", e.getMessage()));
        } catch (Exception e) {
            monitor.end("删除会话异常");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("code", 500, "message", e.getMessage()));
        }
    }

    /**
     * 设置活跃对话
     */
    @PutMapping("/active")
    public ResponseEntity<?> setActiveConversation(
            @RequestHeader("Authorization") String token,
            @RequestBody Map<String, String> body,
            @RequestParam(required = false) String guestSessionId) {
        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("SET_ACTIVE_CONVERSATION");
        String username = null;
        try {
            username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
            if (username == null || username.isEmpty()) {
                throw new CustomException("无效的token", HttpStatus.UNAUTHORIZED);
            }

            String resolvedUserId = resolveUserId(username, guestSessionId);
            String conversationId = body.get("conversationId");
            if (conversationId == null || conversationId.isEmpty()) {
                throw new CustomException("conversationId不能为空", HttpStatus.BAD_REQUEST);
            }

            redisTemplate.opsForValue().set("user:" + resolvedUserId + ":current_conversation", conversationId, java.time.Duration.ofDays(7));

            Map<String, Object> response = new HashMap<>();
            response.put("code", 200);
            response.put("message", "切换会话成功");
            monitor.end("切换会话成功");
            return ResponseEntity.ok(response);
        } catch (CustomException e) {
            monitor.end("切换会话失败");
            return ResponseEntity.status(e.getStatus()).body(Map.of("code", e.getStatus().value(), "message", e.getMessage()));
        } catch (Exception e) {
            monitor.end("切换会话异常");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("code", 500, "message", e.getMessage()));
        }
    }

    /**
     * 解析用户标识，游客使用 guestSessionId 隔离不同浏览器会话
     */
    /**
     * 重命名对话
     */
    @PutMapping("/{conversationId}/rename")
    public ResponseEntity<?> renameConversation(
            @RequestHeader("Authorization") String token,
            @PathVariable String conversationId,
            @RequestBody Map<String, String> body,
            @RequestParam(required = false) String guestSessionId) {
        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("RENAME_CONVERSATION");
        String username = null;
        try {
            username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
            if (username == null || username.isEmpty()) {
                throw new CustomException("无效的token", HttpStatus.UNAUTHORIZED);
            }

            String newTitle = body.get("title");
            if (newTitle == null || newTitle.trim().isEmpty()) {
                throw new CustomException("标题不能为空", HttpStatus.BAD_REQUEST);
            }

            String resolvedUserId = resolveUserId(username, guestSessionId);
            String userKey = "user:" + resolvedUserId + ":conversations";
            Double score = redisTemplate.opsForZSet().score(userKey, conversationId);
            if (score == null) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("code", 404, "message", "对话不存在"));
            }

            String metaKey = "conversation:" + conversationId + ":meta";
            redisTemplate.opsForHash().put(metaKey, "title", newTitle.trim());

            Map<String, Object> response = new HashMap<>();
            response.put("code", 200);
            response.put("message", "重命名成功");
            monitor.end("重命名成功");
            return ResponseEntity.ok(response);
        } catch (CustomException e) {
            monitor.end("重命名失败");
            return ResponseEntity.status(e.getStatus()).body(Map.of("code", e.getStatus().value(), "message", e.getMessage()));
        } catch (Exception e) {
            monitor.end("重命名异常");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("code", 500, "message", e.getMessage()));
        }
    }

    /**
     * 管理员查看所有用户的对话列表
     */
    @GetMapping("/admin-list")
    public ResponseEntity<?> adminListConversations(@RequestHeader("Authorization") String token) {
        LogUtils.PerformanceMonitor monitor = LogUtils.startPerformanceMonitor("ADMIN_LIST_CONVERSATIONS");
        String username = null;
        try {
            username = jwtUtils.extractUsernameFromToken(token.replace("Bearer ", ""));
            if (username == null || username.isEmpty()) {
                throw new CustomException("无效的token", HttpStatus.UNAUTHORIZED);
            }

            // 验证管理员权限
            String role = jwtUtils.extractRoleFromToken(token.replace("Bearer ", ""));
            if (!"ADMIN".equals(role)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(Map.of("code", 403, "message", "仅管理员可查看所有对话"));
            }

            List<Map<String, Object>> allConversations = new ArrayList<>();
            Set<String> userKeys = redisTemplate.keys("user:*:conversations");
            if (userKeys != null) {
                for (String userKey : userKeys) {
                    String ownerId = userKey.replace("user:", "").replace(":conversations", "");
                    Set<String> convIds = redisTemplate.opsForZSet().reverseRange(userKey, 0, -1);
                    if (convIds != null) {
                        for (String convId : convIds) {
                            String metaKey = "conversation:" + convId + ":meta";
                            Map<Object, Object> meta = redisTemplate.opsForHash().entries(metaKey);
                            if (meta == null || meta.isEmpty()) continue;
                            Map<String, Object> item = new HashMap<>();
                            item.put("conversationId", convId);
                            item.put("title", getMetaString(meta, "title"));
                            item.put("createdAt", getMetaString(meta, "createdAt"));
                            item.put("lastActiveAt", getMetaString(meta, "lastActiveAt"));
                            item.put("messageCount", Integer.parseInt(getMetaString(meta, "messageCount", "0")));
                            item.put("lastMessagePreview", getMetaString(meta, "lastMessagePreview"));
                            item.put("owner", ownerId.startsWith("guest_") ? "游客" : ownerId);
                            allConversations.add(item);
                        }
                    }
                }
            }

            // 排序：空对话在前，其余按最后活跃时间倒序
            allConversations.sort((a, b) -> {
                int countA = (int) a.getOrDefault("messageCount", 0);
                int countB = (int) b.getOrDefault("messageCount", 0);
                if (countA == 0 && countB != 0) return -1;
                if (countB == 0 && countA != 0) return 1;
                return 0;
            });

            Map<String, Object> response = new HashMap<>();
            response.put("code", 200);
            response.put("message", "获取所有对话成功");
            response.put("data", allConversations);
            monitor.end("获取所有对话成功");
            return ResponseEntity.ok(response);
        } catch (CustomException e) {
            monitor.end("获取所有对话失败");
            return ResponseEntity.status(e.getStatus()).body(Map.of("code", e.getStatus().value(), "message", e.getMessage()));
        } catch (Exception e) {
            monitor.end("获取所有对话异常");
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("code", 500, "message", e.getMessage()));
        }
    }

    private String resolveUserId(String username, String guestSessionId) {
        if ("guest".equals(username) && guestSessionId != null && !guestSessionId.isEmpty()) {
            return "guest_" + guestSessionId;
        }
        return username;
    }

    private String getMetaString(Map<Object, Object> meta, String key) {
        return getMetaString(meta, key, "");
    }

    private String getMetaString(Map<Object, Object> meta, String key, String defaultValue) {
        Object val = meta.get(key);
        return val != null ? val.toString() : defaultValue;
    }

    /**
     * 从Redis获取对话历史
     */
    private ResponseEntity<?> getConversationsFromRedis(String conversationId, String username, String start_date, String end_date, LogUtils.PerformanceMonitor monitor) {
        // 从Redis获取对话历史
        String key = "conversation:" + conversationId;
        String json = redisTemplate.opsForValue().get(key);
        
        List<Map<String, Object>> formattedConversations = new ArrayList<>();
        if (json != null) {
            try {
                // 将原始Redis数据转换为前端可用的格式
                List<Map<String, String>> history = objectMapper.readValue(json, 
                        new TypeReference<List<Map<String, String>>>() {});
                
                // 解析时间范围
                LocalDateTime startDateTime = null;
                LocalDateTime endDateTime = null;
                
                if (start_date != null && !start_date.trim().isEmpty()) {
                    try {
                        startDateTime = parseDateTime(start_date);
                        LogUtils.logBusiness("GET_CONVERSATIONS", username, "解析起始时间: %s -> %s", start_date, startDateTime);
                    } catch (Exception e) {
                        LogUtils.logBusinessError("GET_CONVERSATIONS", username, "起始时间解析失败: %s", e, start_date);
                        throw new CustomException("起始时间格式错误: " + start_date, HttpStatus.BAD_REQUEST);
                    }
                }
                
                if (end_date != null && !end_date.trim().isEmpty()) {
                    try {
                        endDateTime = parseDateTime(end_date);
                        LogUtils.logBusiness("GET_CONVERSATIONS", username, "解析结束时间: %s -> %s", end_date, endDateTime);
                    } catch (Exception e) {
                        LogUtils.logBusinessError("GET_CONVERSATIONS", username, "结束时间解析失败: %s", e, end_date);
                        throw new CustomException("结束时间格式错误: " + end_date, HttpStatus.BAD_REQUEST);
                    }
                }
                
                // 将对话转换为前端需要的格式，使用存储的时间戳并进行时间过滤
                for (Map<String, String> message : history) {
                    String messageTimestamp = message.getOrDefault("timestamp", "未知时间");
                    
                    // 时间过滤
                    if (startDateTime != null || endDateTime != null) {
                        if (!"未知时间".equals(messageTimestamp)) {
                            try {
                                LocalDateTime messageDateTime = LocalDateTime.parse(messageTimestamp, 
                                    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));
                                
                                // 检查是否在时间范围内
                                if (startDateTime != null && messageDateTime.isBefore(startDateTime)) {
                                    continue; // 跳过早于起始时间的消息
                                }
                                if (endDateTime != null && messageDateTime.isAfter(endDateTime)) {
                                    continue; // 跳过晚于结束时间的消息
                                }
                            } catch (Exception e) {
                                // 时间戳格式不正确，跳过过滤（包含所有消息）
                                LogUtils.logBusinessError("GET_CONVERSATIONS", username, "消息时间戳格式错误: %s", e, messageTimestamp);
                            }
                        }
                        // 如果是"未知时间"且设置了时间过滤，跳过该消息
                        else if (startDateTime != null || endDateTime != null) {
                            continue;
                        }
                    }
                    
                    Map<String, Object> messageWithTimestamp = new HashMap<>();
                    messageWithTimestamp.put("role", message.get("role"));
                    messageWithTimestamp.put("content", message.get("content"));
                    messageWithTimestamp.put("timestamp", messageTimestamp);
                    formattedConversations.add(messageWithTimestamp);
                }
                
                LogUtils.logBusiness("GET_CONVERSATIONS", username, "从Redis中获取到 %d 条对话记录，过滤后剩余 %d 条，会话ID: %s", 
                        history.size(), formattedConversations.size(), conversationId);
                LogUtils.logUserOperation(username, "GET_CONVERSATIONS", "conversation_history", "SUCCESS");
                monitor.end("获取对话历史成功");
            } catch (JsonProcessingException e) {
                LogUtils.logBusinessError("GET_CONVERSATIONS", username, "解析对话历史出错", e);
                monitor.end("解析对话历史失败");
                throw new CustomException("解析对话历史失败", HttpStatus.INTERNAL_SERVER_ERROR);
            }
        } else {
            LogUtils.logBusiness("GET_CONVERSATIONS", username, "会话ID %s 在Redis中找不到对应的历史记录", conversationId);
            LogUtils.logUserOperation(username, "GET_CONVERSATIONS", "conversation_history", "SUCCESS_EMPTY");
            monitor.end("获取对话历史成功（空结果）");
        }
        
        // 构建统一响应格式
        Map<String, Object> response = new HashMap<>();
        response.put("code", 200);
        response.put("message", "获取对话历史成功");
        response.put("data", formattedConversations);
        return ResponseEntity.ok().body(response);
    }
    
    /**
     * 解析日期时间字符串，支持多种格式
     */
    private LocalDateTime parseDateTime(String dateTimeStr) {
        if (dateTimeStr == null || dateTimeStr.trim().isEmpty()) {
            return null;
        }
        
        try {
            // 尝试标准格式解析 (2023-01-01T12:00:00)
            return LocalDateTime.parse(dateTimeStr);
        } catch (DateTimeParseException e1) {
            try {
                // 尝试解析不带秒的格式 (2023-01-01T12:00)
                if (dateTimeStr.length() == 16) {
                    return LocalDateTime.parse(dateTimeStr + ":00");
                }
                
                // 尝试解析不带分钟和秒的格式 (2023-01-01T12)
                if (dateTimeStr.length() == 13) {
                    return LocalDateTime.parse(dateTimeStr + ":00:00");
                }
                
                // 尝试解析日期格式 (2023-01-01)
                if (dateTimeStr.length() == 10) {
                    return LocalDateTime.parse(dateTimeStr + "T00:00:00");
                }
                
                // 如果以上都失败，尝试使用自定义格式解析
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
                return LocalDateTime.parse(dateTimeStr, formatter);
            } catch (Exception e2) {
                LogUtils.logBusinessError("PARSE_DATETIME", "system", "无法解析日期时间: %s", e2, dateTimeStr);
                throw new CustomException("无效的日期格式: " + dateTimeStr, HttpStatus.BAD_REQUEST);
            }
        }
    }


}