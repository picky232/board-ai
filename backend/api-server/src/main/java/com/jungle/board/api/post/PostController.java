package com.jungle.board.api.post;

import com.jungle.board.api.common.PageResponse;
import com.jungle.board.api.post.PostDtos.CommentView;
import com.jungle.board.api.post.PostDtos.CreateCommentRequest;
import com.jungle.board.api.post.PostDtos.CreatePostRequest;
import com.jungle.board.api.post.PostDtos.PostDetail;
import com.jungle.board.api.post.PostDtos.PostSummary;
import com.jungle.board.core.post.Comment;
import com.jungle.board.core.post.Post;
import com.jungle.board.core.post.PostService;
import com.jungle.board.core.post.PostService.PostThread;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 게시글 API의 입구. "어떤 URL로 오면 어떤 메서드를 실행할지" 정하는 곳.
 * Flask의 @app.route("/api/posts") 함수들을 클래스 하나에 모아 둔 것과 같다.
 *
 * 하는 일은 딱 3가지이고, 게시판 규칙은 PostService에 맡긴다.
 *  1. 요청에서 값을 꺼낸다 (URL 경로, ?쿼리, JSON 본문)
 *  2. PostService를 호출한다
 *  3. 결과(엔티티)를 응답용 DTO로 바꿔 돌려준다 → Spring이 JSON으로 변환
 *
 * @RestController : 이 클래스는 HTTP 요청을 받고, 반환값을 JSON으로 응답한다.
 * @RequestMapping("/api/posts") : 아래 모든 메서드 URL 앞에 /api/posts가 붙는다.
 */
@RestController
@RequestMapping("/api/posts")
public class PostController {

	private final PostService postService;

	// Spring이 서버 시작 때 만들어 둔 PostService 객체를 넣어 준다(의존성 주입). 직접 new 하지 않는다.
	public PostController(PostService postService) {
		this.postService = postService;
	}

	/**
	 * GET /api/posts?page=0&size=20 → 글 목록(최신순, 페이지 단위)
	 *
	 * @RequestParam : URL의 ?page=, ?size= 값을 매개변수로 받는다. 없으면 defaultValue 사용.
	 * @Min, @Max    : 범위 검사. size=500처럼 벗어나면 400 오류.
	 * PostSummary::from : 각 Post 엔티티를 목록용 응답(PostSummary)으로 바꾸는 함수.
	 */
	@GetMapping
	public PageResponse<PostSummary> list(@RequestParam(defaultValue = "0") @Min(0) int page,
			@RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
		return PageResponse.of(postService.list(page, size), PostSummary::from);
	}

	/**
	 * GET /api/posts/{id} → 글 하나 + 댓글
	 *
	 * @PathVariable : URL의 {id} 자리 값을 받는다. /api/posts/12 → id = 12
	 * 글이 없으면 postService.get()이 PostNotFoundException을 던지고, ApiExceptionHandler가 404로 바꾼다.
	 */
	@GetMapping("/{id}")
	public PostDetail get(@PathVariable long id) {
		PostThread thread = postService.get(id);
		return PostDetail.from(thread.post(), thread.comments());
	}

	/**
	 * POST /api/posts → 새 글 작성
	 *
	 * @RequestBody : 요청 본문의 JSON을 CreatePostRequest 객체로 바꿔 받는다.
	 * @Valid       : CreatePostRequest에 붙은 @NotBlank, @Size 검사 실행. 실패하면 400.
	 * 응답: 201 Created + Location 헤더(새 글 주소) + 저장된 글.
	 *       새 글이라 댓글은 없으므로 List.of()(빈 목록)를 넘긴다.
	 */
	@PostMapping
	public ResponseEntity<PostDetail> create(@Valid @RequestBody CreatePostRequest request) {
		Post post = postService.create(request.title(), request.body(), request.author(), request.tags());
		return ResponseEntity.created(URI.create("/api/posts/" + post.getId()))
				.body(PostDetail.from(post, List.of()));
	}

	/**
	 * POST /api/posts/{id}/comments → id번 글에 댓글 작성
	 *
	 * 글이 없으면 404, 입력이 잘못되면 400.
	 * 응답: 201 Created + Location(댓글이 달린 글 주소) + 저장된 댓글.
	 */
	@PostMapping("/{id}/comments")
	public ResponseEntity<CommentView> addComment(@PathVariable long id,
			@Valid @RequestBody CreateCommentRequest request) {
		Comment comment = postService.addComment(id, request.author(), request.body());
		return ResponseEntity.created(URI.create("/api/posts/" + id)).body(CommentView.from(comment));
	}
}
