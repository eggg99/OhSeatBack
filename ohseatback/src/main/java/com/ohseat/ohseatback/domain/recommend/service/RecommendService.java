package com.ohseat.ohseatback.domain.recommend.service;

import com.ohseat.ohseatback.domain.common.policy.PostDeletePolicy;
import com.ohseat.ohseatback.domain.common.service.ViewCountService;
import com.ohseat.ohseatback.domain.recommend.entity.CinemaEntity;
import com.ohseat.ohseatback.domain.recommend.entity.CommentDomain;
import com.ohseat.ohseatback.domain.recommend.entity.PostDomain;
import com.ohseat.ohseatback.domain.user.entity.User;
import com.ohseat.ohseatback.domain.recommend.dto.CinemaDTO;
import com.ohseat.ohseatback.domain.recommend.dto.CommentDTO;
import com.ohseat.ohseatback.domain.recommend.dto.PostDTO;
import com.ohseat.ohseatback.domain.recommend.dto.ScreenDTO;
import com.ohseat.ohseatback.domain.recommend.mapper.RecommendMapper;
import com.ohseat.ohseatback.exception.business.PostNotFoundException;
import com.ohseat.ohseatback.exception.business.UnauthorizedException;
import com.ohseat.ohseatback.security.SecurityUtil;
import com.ohseat.ohseatback.utils.CustomPageUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RecommendService {
    private final RecommendMapper recommendMapper;
    private final PostDeletePolicy postDeletePolicy;
    private final ViewCountService viewCountService;

    public List<CinemaDTO> getTrendingCinema() {

        // 1. 최근 7일 영화관 조회
        List<CinemaDTO> weeklyList =  recommendMapper.getTrendingCinemaWeekly();

        // 2. 결과 Map (중복 제거)
        Map<String, CinemaDTO> cinemaMap = new LinkedHashMap<>();

        // 3. 최근 영화관 먼저 추가
        for (CinemaDTO cinema : weeklyList) {
            cinemaMap.put(cinema.getCinemaId(), cinema);
            if (cinemaMap.size() == 5) {
                return new ArrayList<>(cinemaMap.values());
            }
        }

        // 4. 부족하면 전체 데이터 조회
        List<CinemaDTO> allList = recommendMapper.getTrendingCinemaAll();

        for (CinemaDTO cinema : allList) {
            if (cinemaMap.size() == 5) {
                break;
            }

            cinemaMap.putIfAbsent(cinema.getCinemaId(), cinema);
        }

        return new ArrayList<>(cinemaMap.values());
    }

    // 영화관 리스트 조회
    public List<CinemaDTO> getCinemaList(Integer multiplexId, Integer areaId) {
        List<CinemaEntity> list = recommendMapper.getCinemaList(multiplexId, areaId);
        if (list == null || list.isEmpty()) {
            return Collections.emptyList();
        }

        // Domain → DTO 변환
        List<CinemaDTO> dtoList = list.stream()
                .map(CinemaDTO::of)
                .toList();

        return dtoList;
    }

    // 상영관 리스트 조회
    public List<ScreenDTO> getScreenList(Integer multiplexId, String cinemaId) {
        return recommendMapper.getScreenList(multiplexId, cinemaId);
    }

    // 게시글 리스트 조회 (페이징)
    public Page<PostDTO> getPostList(Integer multiplexId, String areaId, String cinemaId, String screenId, String orderType, int page, int size) {
        Pageable pageable = CustomPageUtils.getPageable(page, size);
        int offset = (int) pageable.getOffset();
        long totalCount = recommendMapper.countPosts(multiplexId, areaId, cinemaId, screenId);

        List<PostDomain> postList = recommendMapper.getPostList(
                multiplexId,
                areaId,
                cinemaId,
                screenId,
                orderType,
                offset,
                size
        );

        if (postList.isEmpty()) {
            return new PageImpl<>(Collections.emptyList(), pageable, totalCount);
        }

        Set<Integer> userIds = postList.stream()
                .map(PostDomain::getAuthorId)
                .collect(Collectors.toSet());

        List<User> users = userIds.isEmpty()
                ? Collections.emptyList()
                : recommendMapper.getUserList(new ArrayList<>(userIds));

        Map<Integer, User> userMap = users.stream()
                .collect(Collectors.toMap(User::getUserId, u -> u));

        // 4. Comment count 매핑
        List<Integer> postIds = postList.stream()
                .map(PostDomain::getPostId)
                .collect(Collectors.toList());

        List<Map<String, Object>> commentCountList = postIds.isEmpty()
                ? Collections.emptyList()
                : recommendMapper.getCommentCountMap(postIds);

        Map<Integer, Integer> commentCountMap = commentCountList.stream()
                .collect(Collectors.toMap(
                        map -> ((Long) map.get("post_id")).intValue(),
                        map -> ((Long) map.get("commentCount")).intValue()
                ));

        List<PostDTO> dtoList = postList.stream()
                .map(post -> {
                    PostDTO dto = new PostDTO();
                    dto.setMultiplexId(post.getMultiplexId());
                    dto.setCinemaId(post.getCinemaId());
                    dto.setScreenId(post.getScreenId());
                    dto.setPostId(post.getPostId());
                    dto.setTitle(post.getTitle());
                    dto.setContent(post.getContent());
                    dto.setViews(post.getViews());
                    dto.setCreatedAt(post.getCreatedAt());
                    dto.setAuthorNickname(
                            Optional.ofNullable(userMap.get(post.getAuthorId()))
                                    .map(User::getNickname)
                                    .orElse(null)
                    );
                    dto.setCommentCount(Long.valueOf(commentCountMap.getOrDefault(post.getPostId(), 0)));
                    dto.setLikeCount(post.getLikeCount());
                    dto.setMultiplexName(post.getMultiplexName());
                    dto.setCinemaName(post.getCinemaName());
                    return dto;
                })
                .collect(Collectors.toList());

        return new PageImpl<>(dtoList, pageable, totalCount);
    }

    public PostDTO getPostDetail(Integer postId) {
        // 1. 게시글 1개 조회
        PostDomain post = recommendMapper.getPostDetail(postId);
        if (post == null) {
            throw new RuntimeException("게시글 없음");
        }

        // 2. 작성자 1명 조회
        User author = recommendMapper.getUser(post.getAuthorId());

        // 3. 댓글 수 조회 (이미 commentCountMap 같은 걸 사용한다면)
        Long commentCount = recommendMapper.getCommentCount(post.getPostId());

        // 4. 현재 로그인 유저 좋아요 여부
        int isLikeYn = 0;
        Integer userId = SecurityUtil.getCurrentUserId();
        if(userId != null){
            isLikeYn = recommendMapper.isPostLike(post.getPostId(), userId);
        }

        // 4. DTO 생성
        PostDTO dto = new PostDTO();
        dto.setPostId(post.getPostId());
        dto.setTitle(post.getTitle());
        dto.setContent(post.getContent());
        dto.setViews(post.getViews());
        dto.setCreatedAt(post.getCreatedAt());
        dto.setAuthorNickname(author != null ? author.getNickname() : null);
        dto.setCommentCount(commentCount);
        dto.setMultiplexId(post.getMultiplexId());
        dto.setAreaId(post.getAreaId());
        dto.setCinemaId(post.getCinemaId());
        dto.setScreenId(post.getScreenId());
        dto.setAuthorId((post.getAuthorId()));
        dto.setLikeCount(post.getLikeCount());
        dto.setLiked(isLikeYn == 1);
        dto.setPrevId(post.getPrevId());
        dto.setNextId(post.getNextId());
        dto.setCinemaName(post.getCinemaName());
        dto.setCinemaAddr(post.getCinemaAddr());
        return dto;
    }

    public List<CommentDTO> getCommentList(Integer postId) {
        List<CommentDomain> commentDomain = recommendMapper.getCommentList(postId);

        if(commentDomain.isEmpty()) {
            return new ArrayList<>(); // 댓글 없으면 빈 리스트 반환
        }

        // 1. 모든 댓글 작성자 ID 수집
        List<Integer> commenterIds = commentDomain.stream()
                .map(CommentDomain::getCommenterId)
                .distinct() // 중복 제거
                .collect(Collectors.toList());

        // 2. 한 번에 유저 조회 (IN 절 사용)
        List<User> users = recommendMapper.getUserList(commenterIds);
        Map<Integer, User> userMap = users.stream()
                .collect(Collectors.toMap(User::getUserId, user -> user));

        List<CommentDTO> dtoList = commentDomain.stream()
                .map(comment -> {
                    CommentDTO dto = new CommentDTO();
                    dto.setCommentId(comment.getCommentId());
                    dto.setPostId(comment.getPostId());
                    dto.setCommenterId(comment.getCommenterId());
                    dto.setContent(comment.getContent());
                    dto.setCreatedAt(comment.getCreatedAt());
                    dto.setUpdatedAt(comment.getUpdatedAt());

                    User user = userMap.get(comment.getCommenterId());
                    if (user != null) {
                        dto.setAuthorNickname(user.getNickname());
                    }

                    return dto;
                })
                .collect(Collectors.toList());
        return dtoList;
    }

    public void putComment(Integer postId, String content) {
        Integer userId = requireLoginUserId();
        recommendMapper.putComment(userId, postId, content);
    }

    public void updateComment(String content, Integer commentId) {
        Integer userId = requireLoginUserId();
        CommentDomain comment = getCommentOrThrow(commentId);

        // 댓글 수정은 작성자 본인만
        if (!Objects.equals(comment.getCommenterId(), userId)) {
            throw new UnauthorizedException("댓글 수정 권한이 없습니다.");
        }
        recommendMapper.updateComment(content, commentId);
    }

    public Integer putPost(Integer multiplexId, Integer areaId, String cinemaId, String screenId, String title, String content) {
        Integer userId = requireLoginUserId();
        PostDomain domain = new PostDomain();
        domain.setAuthorId(userId);
        domain.setMultiplexId(multiplexId);
        domain.setAreaId(areaId);
        domain.setCinemaId(cinemaId);
        domain.setScreenId(screenId);
        domain.setTitle(title);
        domain.setContent(content);

        recommendMapper.putPost(domain);
        return domain.getPostId(); // insert 후 MyBatis가 채워줌
    }

    public void updatePost(Integer multiplexId, Integer areaId, String cinemaId, String screenId, String title, String content, Integer postId) {
        Integer userId = requireLoginUserId();
        PostDomain post = getPostOrThrow(postId);

        // 게시글 수정은 작성자 본인만
        if (!Objects.equals(post.getAuthorId(), userId)) {
            throw new UnauthorizedException("게시글 수정 권한이 없습니다.");
        }
        recommendMapper.updatePost(multiplexId, areaId, cinemaId, screenId, title, content, postId);
    }

    public void deletePost(Integer postId) {
        Integer currentUserId = requireLoginUserId();
        String role = SecurityUtil.getCurrentUserRole();

        PostDomain post = getPostOrThrow(postId);

        // 관리자 / 사용자 체크
        postDeletePolicy.check(post.getAuthorId(), currentUserId, role);

        recommendMapper.deletePost(postId);
    }

    public void deleteComment(Integer commentId) {
        Integer currentUserId = requireLoginUserId();
        CommentDomain comment = getCommentOrThrow(commentId);

        // 댓글 삭제는 작성자 본인 또는 관리자
        if (!"admin".equals(SecurityUtil.getCurrentUserRole())
                && !Objects.equals(comment.getCommenterId(), currentUserId)) {
            throw new UnauthorizedException("댓글 삭제 권한이 없습니다.");
        }
        recommendMapper.deleteComment(commentId);
    }

    private Integer requireLoginUserId() {
        Integer userId = SecurityUtil.getCurrentUserId();
        if (userId == null) {
            throw new UnauthorizedException("로그인이 필요합니다.");
        }
        return userId;
    }

    private PostDomain getPostOrThrow(Integer postId) {
        PostDomain post = recommendMapper.getPostDetail(postId);
        if (post == null) {
            throw new PostNotFoundException("게시글이 존재하지 않습니다.");
        }
        return post;
    }

    private CommentDomain getCommentOrThrow(Integer commentId) {
        CommentDomain comment = recommendMapper.getCommentById(commentId);
        if (comment == null) {
            throw new PostNotFoundException("댓글이 존재하지 않습니다.");
        }
        return comment;
    }

    // 조회수 증가
    public void incrementViewCount(Integer postId, HttpServletRequest request, HttpServletResponse response) {
        Integer userId = SecurityUtil.getCurrentUserId();
        PostDomain post = recommendMapper.getPostDetail(postId);

        if (post == null) return;

        if (viewCountService.canIncrease("recommend", postId, userId, post.getAuthorId(), request, response)) {
            recommendMapper.incrementViewCount(postId);
        }

    }

    // 좋아요 업데이트
    public Map<String, Boolean> updatePostLike (Integer postId) {
        Boolean Liked = false;
        Map<String, Boolean> result = new HashMap<>();
        Integer userId = SecurityUtil.getCurrentUserId();
        if (userId == null) {
            result.put("Liked", false);
            return result; // 로그인 안 되어 있으면 그냥 리턴
        }
        int isLikeYn = recommendMapper.isPostLike(postId, userId);

        boolean liked;

        if (isLikeYn == 0) {    // 좋아요를 누른 적이 없을때 -> 좋아요를 추가
            recommendMapper.insertPostLike(postId, userId);
            recommendMapper.insertPostLikeCount(postId);
            liked = true;
        } else {                // 좋아요를 눌렀을 때 -> 좋아요를 취소
            recommendMapper.deletePostLike(postId, userId);
            recommendMapper.deletePostLikeCount(postId);
            liked = false;
        }

        result.put("Liked", liked);
        return result;

    }

    public List<PostDTO> getPostListRecentTop3() {
        List<PostDomain> domainList = recommendMapper.getPostListRecentTop3();
        List<PostDTO> top3List = domainList.stream().map(post -> {
            PostDTO dto = new PostDTO();
            dto.setPostId(post.getPostId());
            dto.setMultiplexName(post.getMultiplexName());
            dto.setCinemaName(post.getCinemaName());
            dto.setScreenName(post.getScreenName());
            dto.setCinemaId(post.getCinemaId());
            dto.setScreenId(post.getScreenId());
            dto.setAuthorId(post.getAuthorId());
            dto.setContent(post.getContent());
            dto.setCreatedAt(post.getCreatedAt());
                    return dto;
        }).collect(Collectors.toList());
        return top3List;
    }



}
