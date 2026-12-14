package com.jungle.board.core.post;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 게시판 유스케이스. 웹(REST)과 에이전트(MCP)가 같은 규칙을 쓰도록 여기에만 둔다.
 */
@Service
@Transactional(readOnly = true)
public class PostService {

	/* 한번 넣으면 못바꿈 */
	private final PostRepository posts;
	private final CommentRepository comments;
	private final ApplicationEventPublisher events;

	/* 생성자는 Spring이 직접 부름 */
	public PostService(PostRepository posts, CommentRepository comments, ApplicationEventPublisher events) {
		this.posts = posts;
		this.comments = comments;
		this.events = events;
	}

	/* 전체 글을 조건에 맞춰 가져오는 메서드 */
	public Page<Post> list(int page, int size) {
		return posts.findAll(PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
	}

	/* 결과가 있을 수도, 없을 수도 있어서 Optional이라는 상자에 담겨옴. 없다면 예외 던짐 */
	public PostThread get(long postId) {
		Post post = posts.findById(postId).orElseThrow(() -> new PostNotFoundException(postId));
		return new PostThread(post, comments.findByPostIdOrderByCreatedAtAsc(postId));
	}

	/* 새로운 post 객체를 만들고 save로 저장한다 그리고 각 항목이 채워진 Post를 돌려줌 */
	@Transactional
	public Post create(String title, String body, String author, List<String> tags) {
		Post post = posts.save(new Post(title.strip(), body.strip(), author.strip(), normalizeTags(tags), Instant.now()));
		events.publishEvent(new PostChangedEvent(post.getId()));
		return post;
	}

	/* 글이 있는지 먼저 확인하고 있으면 댓글을 만들어 저장, 없으면 404용으로 제외 */
	@Transactional
	public Comment addComment(long postId, String author, String body) {
		if (!posts.existsById(postId)) {
			throw new PostNotFoundException(postId);
		}
		Comment comment = comments.save(new Comment(postId, author.strip(), body.strip(), Instant.now()));
		events.publishEvent(new PostChangedEvent(postId)); // 댓글도 검색 대상이라 글을 다시 색인한다
		return comment;
	}

	/** 앞뒤 공백 제거, 빈 값 제거, 중복 제거(입력 순서 유지). */
	static List<String> normalizeTags(List<String> tags) {
		if (tags == null) {
			return List.of();
		}
		LinkedHashSet<String> result = new LinkedHashSet<>();
		for (String tag : tags) {
			if (tag != null && !tag.isBlank()) {
				result.add(tag.strip());
			}
		}
		return List.copyOf(result);
	}

	public record PostThread(Post post, List<Comment> comments) {
	}
}
