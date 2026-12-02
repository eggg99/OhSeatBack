package com.ohseat.ohseatback.support;

import com.ohseat.ohseatback.domain.user.entity.User;
import com.ohseat.ohseatback.security.CustomUserDetails;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 테스트에서 SecurityContext 에 로그인 사용자를 넣는 헬퍼
 */
public final class TestAuth {

    private TestAuth() {
    }

    public static CustomUserDetails userDetails(Integer userId, String role) {
        User user = new User();
        user.setUserId(userId);
        user.setEmail("user" + userId + "@test.local");
        user.setRole(role);
        return new CustomUserDetails(user);
    }

    public static void loginAs(Integer userId, String role) {
        CustomUserDetails details = userDetails(userId, role);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
    }

    public static void logout() {
        SecurityContextHolder.clearContext();
    }
}
