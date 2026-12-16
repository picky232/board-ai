package com.jungle.board.core.post;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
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
	private final JdbcClient jdbc;

	/* 생성자는 Spring이 직접 부름 */
	public PostService(PostRepository posts, CommentRepository comments, ApplicationEventPublisher events,
			JdbcClient jdbc) {
		this.posts = posts;
		this.comments = comments;
		this.events = events;
		this.jdbc = jdbc;
	}

	/* 전체 글을 조건에 맞춰 가져오는 메서드 */
	public Page<Post> list(int page, int size) {
		return posts.findAll(PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
	}

	/**
	 * 키워드(띄어 쓴 단어마다 제목·본문 부분 일치, 모든 단어 포함 — "스레드 동기화"가 "스레드 간 동기화" 글도 찾게), 글쓴이(닉네임 일치, 대소문자 무시),
	 * 태그(전부 포함, 대소문자 무시), 기간 [from, until)으로 최신순 검색. 조건이 없으면 최신 글 목록.
	 * null 조건은 WHERE에서 빼고 조립한다. "? IS NULL OR ..."로 null을 넘기면 Postgres가 타입을 못 정한다.
	 * shortcut: ILIKE와 unnest는 인덱스를 못 탄다. 글이 수만 개가 되면 pg_trgm·GIN 인덱스를 붙인다.
	 */
	public List<Post> search(String keyword, String author, List<String> tags, Instant from, Instant until, int limit) {
		StringBuilder sql = new StringBuilder("SELECT id FROM posts WHERE TRUE");
		List<Object> params = new ArrayList<>();
		for (String pattern : likePatterns(keyword)) {
			sql.append(" AND (title ILIKE ? ESCAPE '\\' OR body ILIKE ? ESCAPE '\\')");
			params.add(pattern);
			params.add(pattern);
		}
		if (author != null && !author.isBlank()) {
			sql.append(" AND lower(author) = lower(?)");
			params.add(author.strip());
		}
		List<String> wanted = normalizeTags(tags).stream().map(t -> t.toLowerCase(Locale.ROOT)).toList();
		if (!wanted.isEmpty()) {
			sql.append(" AND ARRAY(SELECT lower(t) FROM unnest(tags) t) @> ?::text[]");
			params.add(wanted.toArray(String[]::new));
		}
		if (from != null) {
			sql.append(" AND created_at >= ?");
			params.add(from.atOffset(ZoneOffset.UTC));
		}
		if (until != null) {
			sql.append(" AND created_at < ?");
			params.add(until.atOffset(ZoneOffset.UTC));
		}
		sql.append(" ORDER BY created_at DESC, id DESC LIMIT ?");
		params.add(limit);
		List<Long> ids = jdbc.sql(sql.toString()).params(params).query(Long.class).list();
		return posts.findAllById(ids).stream()
				.sorted(Comparator.comparing((Post p) -> ids.indexOf(p.getId())))
				.toList();
	}

	/**
	 * 댓글을 작성자(닉네임 일치, 대소문자 무시)·키워드(띄어 쓴 단어마다 댓글 본문 부분 일치)로 최신순 검색. 댓글이 달린 글을 함께 준다.
	 * shortcut: comments.author·body에 인덱스가 없어 전체를 훑는다. 댓글이 수만 개가 되면 author 인덱스와 pg_trgm·GIN 인덱스를 붙인다.
	 */
	public List<CommentHit> searchComments(String author, String keyword, int limit) {
		StringBuilder sql = new StringBuilder("SELECT id FROM comments WHERE TRUE");
		List<Object> params = new ArrayList<>();
		for (String pattern : likePatterns(keyword)) {
			sql.append(" AND body ILIKE ? ESCAPE '\\'");
			params.add(pattern);
		}
		if (author != null && !author.isBlank()) {
			sql.append(" AND lower(author) = lower(?)");
			params.add(author.strip());
		}
		sql.append(" ORDER BY created_at DESC, id DESC LIMIT ?");
		params.add(limit);
		List<Long> ids = jdbc.sql(sql.toString()).params(params).query(Long.class).list();
		Map<Long, Comment> found = comments.findAllById(ids).stream()
				.collect(Collectors.toMap(Comment::getId, Function.identity()));
		Map<Long, Post> parents = posts.findAllById(found.values().stream().map(Comment::getPostId).distinct().toList())
				.stream()
				.collect(Collectors.toMap(Post::getId, Function.identity()));
		return ids.stream().map(found::get).map(c -> new CommentHit(parents.get(c.getPostId()), c)).toList();
	}

	/** 띄어 쓴 단어마다 ILIKE 패턴 하나. 사용자가 쓴 %·_·\\는 글자 그대로 찾게 이스케이프한다. */
	private static List<String> likePatterns(String keyword) {
		List<String> patterns = new ArrayList<>();
		for (String word : keyword == null ? new String[0] : keyword.strip().split("\\s+")) {
			if (!word.isEmpty()) {
				patterns.add("%" + word.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%");
			}
		}
		return patterns;
	}

	/** 게시판에 쓰인 태그를 많이 쓰인 순으로. AI 태그 추천이 기존 태그를 고르게 할 때 쓴다. */
	public List<String> existingTags() {
		return jdbc.sql("SELECT t FROM posts, unnest(tags) t GROUP BY t ORDER BY count(*) DESC, t")
				.query(String.class)
				.list();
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

	public record CommentHit(Post post, Comment comment) {
	}
}
