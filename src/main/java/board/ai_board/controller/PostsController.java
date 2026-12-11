package board.ai_board.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import board.ai_board.dto.*;
import board.ai_board.service.PostService;

@RestController
@RequestMapping("/api")
public class PostsController {
    PostService postService;

    public PostsController(PostService postService) {
        this.postService = postService;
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
        return postService.createPost(request);
    }

    /* 댓글 작성 */
    @PostMapping("/posts/{id}/comments")
    public CreatedResponse createPost(
        @RequestBody CreateCommentRequest request,
        @PathVariable("id") Long id
    ) {
        return postService.createComment(request, id);
    }
}
