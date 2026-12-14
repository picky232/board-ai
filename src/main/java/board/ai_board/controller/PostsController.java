package board.ai_board.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import board.ai_board.dto.*;
import board.ai_board.service.PostIndexService;
import board.ai_board.service.PostSearchService;
import board.ai_board.service.PostSearchService.AskResponse;
import board.ai_board.service.PostService;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestController
@RequestMapping("/api")
public class PostsController {
    private final PostService postService;
    private final PostIndexService postIndexService;
    private final PostSearchService postSearchService;

    public PostsController(PostService postService, PostIndexService postIndexService, PostSearchService postSearchService) {
        this.postService = postService;
        this.postIndexService = postIndexService;
        this.postSearchService = postSearchService;
    }

    /* 게시글 목록 조회 */
    @GetMapping("/posts")
    public List<PostsViewResponse> postView() {
        return postService.postView();
    }

    /* 게시글 상세 조회 */
    @GetMapping("posts/{id}")
    public PostDetailResponse postDetailView(@PathVariable("id") Long id) {
        return postService.postDetail(id);
    }

    /* 게시글 작성 */
    @PostMapping("/posts")
    public CreatedResponse createPost(@RequestBody CreatePostRequest request) {
        CreatedResponse created = postService.createPost(request);
        indexSafely(created.id());
        return created;
    }

    /* 댓글 작성 */
    @PostMapping("/posts/{id}/comments")
    public CreatedResponse createPost(
        @RequestBody CreateCommentRequest request,
        @PathVariable("id") Long id
    ) {
        CreatedResponse created = postService.createComment(request, id);
        indexSafely(id);
        return created;
    }

    private void indexSafely(Long postId) {
        try {
            postIndexService.indexPost(postId);
        } catch (RuntimeException e) {
            log.warn("게시글 색인 실패");
        }
    }

    @PostMapping("/rag/ask")
    public AskResponse ragAsk(@RequestParam("question") String question) {
        return postSearchService.ask(question);
    }
}
