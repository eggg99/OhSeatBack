package com.ohseat.ohseatback.domain.cinesquare.service;

import com.ohseat.ohseatback.domain.cinesquare.entity.CommentDomain;
import com.ohseat.ohseatback.domain.cinesquare.mapper.CineSquareMapper;
import com.ohseat.ohseatback.domain.cinesquare.mapper.CineSquareRepository;
import com.ohseat.ohseatback.domain.common.policy.PostDeletePolicy;
import com.ohseat.ohseatback.domain.common.service.ViewCountService;
import com.ohseat.ohseatback.domain.file.service.FileService;
import com.ohseat.ohseatback.exception.business.PostNotFoundException;
import com.ohseat.ohseatback.exception.business.UnauthorizedException;
import com.ohseat.ohseatback.support.TestAuth;
import com.ohseat.ohseatback.utils.LocationUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/**
 * 씨네광장 댓글 삭제 권한 테스트
 */
class CineSquareCommentAuthTest {

    private CineSquareRepository repository;
    private CineSquareService service;

    @BeforeEach
    void setUp() {
        repository = mock(CineSquareRepository.class);
        service = new CineSquareService(
                repository,
                mock(CineSquareMapper.class),
                mock(LocationUtils.class),
                mock(FileService.class),
                new PostDeletePolicy(),
                mock(ViewCountService.class));

        CommentDomain comment = new CommentDomain();
        comment.setCommentId(30);
        comment.setCommenterId(1);
        when(repository.getCommentById(30)).thenReturn(comment);
    }

    @AfterEach
    void tearDown() {
        TestAuth.logout();
    }

    @Test
    @DisplayName("다른 사용자는 댓글을 삭제할 수 없다")
    void otherUser() {
        TestAuth.loginAs(2, "user");

        assertThatThrownBy(() -> service.deleteComment(30)).isInstanceOf(UnauthorizedException.class);
        verify(repository, never()).deleteComment(anyInt());
    }

    @Test
    @DisplayName("작성자 본인과 관리자는 댓글을 삭제할 수 있다")
    void ownerAndAdmin() {
        TestAuth.loginAs(1, "user");
        service.deleteComment(30);

        TestAuth.loginAs(99, "admin");
        service.deleteComment(30);

        verify(repository, times(2)).deleteComment(30);
    }

    @Test
    @DisplayName("로그인하지 않으면 거부되고, 없는 댓글이면 PostNotFoundException")
    void notLoggedInAndNotFound() {
        assertThatThrownBy(() -> service.deleteComment(30)).isInstanceOf(UnauthorizedException.class);

        TestAuth.loginAs(1, "user");
        assertThatThrownBy(() -> service.deleteComment(404)).isInstanceOf(PostNotFoundException.class);
    }
}
