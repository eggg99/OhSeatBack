package com.ohseat.ohseatback.security;

import com.ohseat.ohseatback.config.SecurityConfig;
import com.ohseat.ohseatback.domain.recommend.controller.RecommendContoller;
import com.ohseat.ohseatback.domain.recommend.service.RecommendService;
import com.ohseat.ohseatback.domain.user.controller.UserController;
import com.ohseat.ohseatback.domain.user.entity.User;
import com.ohseat.ohseatback.domain.user.service.RecaptchaService;
import com.ohseat.ohseatback.domain.user.service.UserService;
import com.ohseat.ohseatback.jwt.JwtTokenProvider;
import com.ohseat.ohseatback.support.TestAuth;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SecurityConfig + JwtAuthenticationFilter + 컨트롤러의 인증/인가 동작 테스트.
 * 토큰 검증(JwtTokenProvider)과 서비스는 Mock 으로 대체하므로 DB·환경변수 없이 실행된다.
 */
@WebMvcTest(controllers = {UserController.class, RecommendContoller.class})
@Import(SecurityConfig.class)
class ApiSecurityTest {

    private static final String USER1_TOKEN = "user1-token";
    private static final String CHANGE_PW_TOKEN = "change-pw-token";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;
    @MockitoBean
    private CustomUserDetailsService userDetailsService;
    @MockitoBean
    private UserService userService;
    @MockitoBean
    private RecaptchaService recaptchaService;
    @MockitoBean
    private RecommendService recommendService;

    @BeforeEach
    void setUp() {
        // 일반 로그인 토큰: userId 1, 일반 사용자
        when(jwtTokenProvider.validateToken(USER1_TOKEN)).thenReturn(true);
        when(jwtTokenProvider.getTokenType(USER1_TOKEN)).thenReturn("access");
        when(jwtTokenProvider.getUserIdFromToken(USER1_TOKEN)).thenReturn(1);
        when(userDetailsService.loadUserById(1)).thenReturn(TestAuth.userDetails(1, "user"));

        // 비밀번호 찾기로 발급되는 changePw 토큰: userId 7
        when(jwtTokenProvider.validateToken(CHANGE_PW_TOKEN)).thenReturn(true);
        when(jwtTokenProvider.getTokenType(CHANGE_PW_TOKEN)).thenReturn("changePw");
        when(jwtTokenProvider.getUserIdFromToken(CHANGE_PW_TOKEN)).thenReturn(7);

        when(recommendService.getTrendingCinema()).thenReturn(List.of());
        when(recommendService.updatePostLike(anyInt())).thenReturn(Map.of("Liked", false));

        User user = new User();
        user.setUserId(1);
        when(userService.getUserById(1)).thenReturn(user);
    }

    // ===== 좌석추천 공개 범위 =====

    @Test
    @DisplayName("좌석추천 조회(GET)는 비로그인도 가능")
    void recommendGet_public() throws Exception {
        mockMvc.perform(get("/api/rcmd/trendingCinema"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("좌석추천 글 작성은 비로그인이면 거부")
    void recommendWrite_requiresLogin() throws Exception {
        mockMvc.perform(post("/api/rcmd/post/reg")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"authorId\":1,\"title\":\"t\",\"content\":\"c\"}"))
                .andExpect(status().isForbidden());
        verify(recommendService, never()).putPost(any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("좌석추천 댓글 삭제는 비로그인이면 거부")
    void recommendCommentDelete_requiresLogin() throws Exception {
        mockMvc.perform(delete("/api/rcmd/comment/1"))
                .andExpect(status().isForbidden());
        verify(recommendService, never()).deleteComment(anyInt());
    }

    @Test
    @DisplayName("조회수 증가·좋아요는 비로그인도 호출 가능 (기존 동작 유지)")
    void recommendViewsAndLike_public() throws Exception {
        mockMvc.perform(post("/api/rcmd/incrementViews/1")).andExpect(status().isOk());
        mockMvc.perform(post("/api/rcmd/post/like/1")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("로그인 사용자는 좌석추천 글을 작성할 수 있다")
    void recommendWrite_loggedIn() throws Exception {
        mockMvc.perform(post("/api/rcmd/post/reg")
                        .header("Authorization", "Bearer " + USER1_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"authorId\":99,\"multiplexId\":1,\"title\":\"t\",\"content\":\"c\"}"))
                .andExpect(status().isOk());
        verify(recommendService).putPost(eq(1), any(), any(), any(), eq("t"), eq("c"));
    }

    // ===== 회원 =====

    @Test
    @DisplayName("다른 회원의 계정은 탈퇴시킬 수 없다")
    void deleteOtherUser_rejected() throws Exception {
        mockMvc.perform(delete("/api/user/mypage/2")
                        .header("Authorization", "Bearer " + USER1_TOKEN))
                .andExpect(status().isUnauthorized());
        verify(userService, never()).deleteMyPage(anyInt());
    }

    @Test
    @DisplayName("본인 계정은 탈퇴할 수 있다")
    void deleteSelf_allowed() throws Exception {
        mockMvc.perform(delete("/api/user/mypage/1")
                        .header("Authorization", "Bearer " + USER1_TOKEN))
                .andExpect(status().isOk());
        verify(userService).deleteMyPage(1);
    }

    @Test
    @DisplayName("마이페이지 조회는 userId 파라미터와 상관없이 본인 정보만 반환")
    void mypage_alwaysSelf() throws Exception {
        mockMvc.perform(get("/api/user/mypage").param("userId", "2")
                        .header("Authorization", "Bearer " + USER1_TOKEN))
                .andExpect(status().isOk());
        verify(userService).getUserById(1);
        verify(userService, never()).getUserById(2);
    }

    // ===== 비밀번호 변경 토큰 =====

    @Test
    @DisplayName("changePw 토큰으로 다른 API(마이페이지, 탈퇴)는 호출할 수 없다")
    void changePwToken_cannotAccessOtherApis() throws Exception {
        mockMvc.perform(get("/api/user/mypage")
                        .header("Authorization", "Bearer " + CHANGE_PW_TOKEN))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/user/mypage/7")
                        .header("Authorization", "Bearer " + CHANGE_PW_TOKEN))
                .andExpect(status().isForbidden());
        verify(userService, never()).getUserById(anyInt());
        verify(userService, never()).deleteMyPage(anyInt());
    }

    @Test
    @DisplayName("changePw 토큰으로 비밀번호 변경은 가능하다")
    void changePwToken_canChangePassword() throws Exception {
        mockMvc.perform(post("/api/user/changePw")
                        .header("Authorization", "Bearer " + CHANGE_PW_TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk());
        verify(userService).changePassword(eq(7), any());
    }
}
