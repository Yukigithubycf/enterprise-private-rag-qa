package com.yuki.enterprise_private_rag_qa.controller;

import com.yuki.enterprise_private_rag_qa.utils.JwtUtils;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 游客登录控制器
 * 提供无需注册的匿名访问入口，仅允许使用对话功能。
 */
@RestController
@RequestMapping("/api/v1/guest")
public class GuestController {

    @Autowired
    private JwtUtils jwtUtils;

    /**
     * 游客登录
     * 返回一个具有 GUEST 角色的 JWT Token，仅可用于对话问答。
     */
    @PostMapping("/login")
    public ResponseEntity<?> guestLogin() {
        String token = jwtUtils.generateGuestToken();
        return ResponseEntity.ok(Map.of(
            "code", 200,
            "message", "Guest login successful",
            "data", Map.of("token", token)
        ));
    }
}
