package com.ohseat.ohseatback.domain.recommend.service;

import com.ohseat.ohseatback.domain.common.policy.PostDeletePolicy;
import com.ohseat.ohseatback.domain.common.service.ViewCountService;
import com.ohseat.ohseatback.domain.recommend.entity.CommentDomain;
import com.ohseat.ohseatback.domain.recommend.entity.PostDomain;
import com.ohseat.ohseatback.domain.recommend.mapper.RecommendMapper;
import com.ohseat.ohseatback.exception.business.PostNotFoundException;
import com.ohseat.ohseatback.exception.business.UnauthorizedException;
import com.ohseat.ohseatback.support.TestAuth;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 좌석추천 서비스의 작성자/권한 검증 테스트 (DB 없이 Mapper 를 Mock 으로 대체)
 */
class RecommendServiceAuthTest {

    private static final int OWNER = 1;
    private static final int OTHER = 2;
    private static final int ADMIN = 99;

    private RecommendMapper mapper;
    private RecommendService service;

    @BeforeEach
    void setUp() {
        mapper = mock(RecommendMapper.class);
        service = new RecommendService(mapper, new PostDeletePolicy(), mock(ViewCountService.class));

        PostDomain post = new PostDomain();
        post.setPostId(10);
        post.setAuthorId(OWNER);
        when(mapper.getPostDetail(10)).thenReturn(post);

        CommentDomain comment = new CommentDomain();
        comment.setCommentId(20);
        comment.setCommenterId(OWNER);
        when(mapper.getCommentById(20)).thenReturn(comment);
    }

    @AfterEach
    void tearDown() {
        TestAuth.logout();
    }

    @Test
    @DisplayName("글 작성: 작성자는 토큰의 로그인 사용자로 저장된다")
    void putPost_usesLoginUser() {
        TestAuth.loginAs(OWNER, "user");

        service.putPost(1, 11, "CG11001", "CG11001001", "title", "content");

        ArgumentCaptor<PostDomain> captor = ArgumentCaptor.forClass(PostDomain.class);
        verify(mapper).putPost(captor.capture());
        assertThat(captor.getValue().getAuthorId()).isEqualTo(OWNER);
    }

    @Test
    @DisplayName("글 작성: 로그인하지 않으면 거부된다")
    void putPost_requiresLogin() {
        assertThatThrownBy(() -> service.putPost(1, 11, "CG11001", "CG11001001", "t", "c"))
                .isInstanceOf(UnauthorizedException.class);
        verify(mapper, never()).putPost(any());
    }

    @Test
    @DisplayName("댓글 작성: 작성자는 토큰의 로그인 사용자로 저장된다")
    void putComment_usesLoginUser() {
        TestAuth.loginAs(OWNER, "user");

        service.putComment(10, "comment");

        verify(mapper).putComment(OWNER, 10, "comment");
    }

    @Test
    @DisplayName("글 수정: 작성자 본인은 수정할 수 있다")
    void updatePost_owner() {
        TestAuth.loginAs(OWNER, "user");

        service.updatePost(1, 11, "CG11001", "CG11001001", "t", "c", 10);

        verify(mapper).updatePost(1, 11, "CG11001", "CG11001001", "t", "c", 10);
    }

    @Test
    @DisplayName("글 수정: 다른 사용자는 수정할 수 없다")
    void updatePost_otherUser() {
        TestAuth.loginAs(OTHER, "user");

        assertThatThrownBy(() -> service.updatePost(1, 11, "CG11001", "CG11001001", "t", "c", 10))
                .isInstanceOf(UnauthorizedException.class);
        verify(mapper, never()).updatePost(anyInt(), anyInt(), anyString(), anyString(), anyString(), anyString(), anyInt());
    }

    @Test
    @DisplayName("글 수정: 없는 글이면 PostNotFoundException")
    void updatePost_notFound() {
        TestAuth.loginAs(OWNER, "user");

        assertThatThrownBy(() -> service.updatePost(1, 11, "CG11001", "CG11001001", "t", "c", 404))
                .isInstanceOf(PostNotFoundException.class);
    }

    @Test
    @DisplayName("글 삭제: 다른 사용자는 삭제할 수 없고, 관리자는 삭제할 수 있다")
    void deletePost_otherUserAndAdmin() {
        TestAuth.loginAs(OTHER, "user");
        assertThatThrownBy(() -> service.deletePost(10)).isInstanceOf(UnauthorizedException.class);
        verify(mapper, never()).deletePost(anyInt());

        TestAuth.loginAs(ADMIN, "admin");
        service.deletePost(10);
        verify(mapper).deletePost(10);
    }

    @Test
    @DisplayName("댓글 수정: 다른 사용자는 수정할 수 없다")
    void updateComment_otherUser() {
        TestAuth.loginAs(OTHER, "user");

        assertThatThrownBy(() -> service.updateComment("changed", 20))
                .isInstanceOf(UnauthorizedException.class);
        verify(mapper, never()).updateComment(anyString(), anyInt());
    }

    @Test
    @DisplayName("댓글 수정: 작성자 본인은 수정할 수 있다")
    void updateComment_owner() {
        TestAuth.loginAs(OWNER, "user");

        service.updateComment("changed", 20);

        verify(mapper).updateComment("changed", 20);
    }

    @Test
    @DisplayName("댓글 삭제: 다른 사용자는 삭제할 수 없다")
    void deleteComment_otherUser() {
        TestAuth.loginAs(OTHER, "user");

        assertThatThrownBy(() -> service.deleteComment(20)).isInstanceOf(UnauthorizedException.class);
        verify(mapper, never()).deleteComment(anyInt());
    }

    @Test
    @DisplayName("댓글 삭제: 작성자 본인과 관리자는 삭제할 수 있다")
    void deleteComment_ownerAndAdmin() {
        TestAuth.loginAs(OWNER, "user");
        service.deleteComment(20);

        TestAuth.loginAs(ADMIN, "admin");
        service.deleteComment(20);

        verify(mapper, times(2)).deleteComment(20);
    }

    @Test
    @DisplayName("댓글 삭제: 없는 댓글이면 PostNotFoundException")
    void deleteComment_notFound() {
        TestAuth.loginAs(OWNER, "user");

        assertThatThrownBy(() -> service.deleteComment(404)).isInstanceOf(PostNotFoundException.class);
    }
}
