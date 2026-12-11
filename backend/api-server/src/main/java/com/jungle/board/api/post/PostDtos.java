package com.jungle.board.api.post;

import com.jungle.board.core.post.Comment;
import com.jungle.board.core.post.Post;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** 게시판 REST API의 요청·응답 형식. 프론트엔드 타입(frontend/src/lib/types.ts)과 짝을 이룬다. */
public final class PostDtos {

	private PostDtos() {
	}

	public record PostSummary(long id, String title, String author, List<String> tags, Instant createdAt) {

		static PostSummary from(Post post) {
			return new PostSummary(post.getId(), post.getTitle(), post.getAuthor(), post.getTags(),
					post.getCreatedAt());
		}
	}

	public record PostDetail(long id, String title, String body, String author, List<String> tags,
			Instant createdAt, List<CommentView> comments) {

		static PostDetail from(Post post, List<Comment> comments) {
			return new PostDetail(post.getId(), post.getTitle(), post.getBody(), post.getAuthor(), post.getTags(),
					post.getCreatedAt(), comments.stream().map(CommentView::from).toList());
		}
	}

	public record CommentView(long id, String author, String body, Instant createdAt) {

		static CommentView from(Comment comment) {
			return new CommentView(comment.getId(), comment.getAuthor(), comment.getBody(), comment.getCreatedAt());
		}
	}

	public record CreatePostRequest(
			@NotBlank(message = "제목을 입력해 주세요.") @Size(max = 200, message = "제목은 200자 이하로 입력해 주세요.") String title,
			@NotBlank(message = "본문을 입력해 주세요.") @Size(max = 10000, message = "본문은 10000자 이하로 입력해 주세요.") String body,
			@NotBlank(message = "작성자를 입력해 주세요.") @Size(max = 50, message = "작성자는 50자 이하로 입력해 주세요.") String author,
			@Size(max = 10, message = "태그는 10개까지 달 수 있어요.")
			List<@Size(max = 30, message = "태그는 30자 이하로 입력해 주세요.") String> tags) {
	}

	public record CreateCommentRequest(
			@NotBlank(message = "작성자를 입력해 주세요.") @Size(max = 50, message = "작성자는 50자 이하로 입력해 주세요.") String author,
			@NotBlank(message = "댓글 내용을 입력해 주세요.") @Size(max = 2000, message = "댓글은 2000자 이하로 입력해 주세요.") String body) {
	}
}
