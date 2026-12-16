package com.jungle.board.mcp;

import com.jungle.board.core.post.Comment;
import com.jungle.board.core.post.Post;
import com.jungle.board.core.post.PostService;
import com.jungle.board.core.post.PostService.PostThread;
import com.jungle.board.rag.GeminiUnavailableException;
import com.jungle.board.rag.PostChunkStore.ChunkHit;
import com.jungle.board.rag.PostSummaryService;
import com.jungle.board.rag.RagAnswerService;
import com.jungle.board.rag.RagSearchService;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpTool.McpAnnotations;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 에이전트용 MCP 도구. REST 컨트롤러처럼 입력 검증과 응답 모양만 맡고, 규칙은 core 서비스에 둔다.
 * 전부 읽기 전용이다: 글 본문은 누구나 쓸 수 있어서, 쓰기 도구가 있으면 글 속 문장이 에이전트를 조종할 수 있다.
 */
@Component
class BoardTools {

	private static final Logger log = LoggerFactory.getLogger(BoardTools.class);

	private static final int MAX_BODY = 4000;
	private static final int MAX_COMMENTS = 20;
	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	private final ToolRunner runner;
	private final PostService posts;
	private final PostSummaryService summaries;
	private final RagAnswerService answers;
	private final RagSearchService rag;
	private final double maxDistance;

	BoardTools(ToolRunner runner, PostService posts, PostSummaryService summaries, RagAnswerService answers,
			RagSearchService rag, @Value("${app.rag.max-distance:0.38}") double maxDistance) {
		this.runner = runner;
		this.posts = posts;
		this.summaries = summaries;
		this.answers = answers;
		this.rag = rag;
		this.maxDistance = maxDistance;
	}

	/** match: KEYWORD(글자가 그대로 있음) 또는 MEANING(글자는 없지만 뜻이 가까움, 임베딩 검색) */
	record PostHit(long id, String title, String author, List<String> tags, Instant createdAt, String snippet,
			String match) {
	}

	record CommentView(String author, String body, Instant createdAt) {
	}

	/** 찾은 댓글 하나. postId·postTitle은 댓글이 달린 글, author·body·createdAt은 댓글의 것이다. */
	record CommentHit(long postId, String postTitle, String author, String body, Instant createdAt) {
	}

	record PostView(long id, String title, String body, boolean truncated, String author, List<String> tags,
			Instant createdAt, int commentCount, List<CommentView> comments) {
	}

	@McpTool(name = "get_post", description = "글 id로 본문과 댓글을 가져온다. id는 search_posts, detect_duplicate, ask_board 결과에서 얻는다. "
			+ "본문은 4000자, 댓글은 최근 20개까지 준다.",
			annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	CallToolResult getPost(@McpToolParam(description = "글 id (1 이상)") Long postId) {
		return runner.run("get_post", args("postId", postId), false, () -> {
			PostThread thread = posts.get(requirePostId(postId));
			Post post = thread.post();
			List<Comment> all = thread.comments();
			List<CommentView> recent = all.subList(Math.max(0, all.size() - MAX_COMMENTS), all.size()).stream()
					.map(c -> new CommentView(c.getAuthor(), c.getBody(), c.getCreatedAt()))
					.toList();
			String body = post.getBody();
			boolean truncated = body.length() > MAX_BODY;
			return new PostView(post.getId(), post.getTitle(), truncated ? body.substring(0, MAX_BODY) : body, truncated,
					post.getAuthor(), post.getTags(), post.getCreatedAt(), all.size(), recent);
		});
	}

	@McpTool(name = "search_posts", description = "키워드(제목·본문 부분 일치), 글쓴이, 태그(모두 포함), 기간으로 글을 최신순으로 찾는다. "
			+ "키워드 일치가 limit보다 적으면 키워드와 뜻이 가까운 글(match=MEANING)을 뒤에 채운다. "
			+ "조건 없이 부르면 최신 글 목록이다. 댓글은 search_comments, 뜻이 비슷한 글은 detect_duplicate, 내용 질문은 ask_board를 쓴다.",
			annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	CallToolResult searchPosts(
			@McpToolParam(required = false, description = "제목·본문에서 찾을 글자 (100자 이하). 띄어 쓴 단어는 모두 들어 있는 글을 찾는다") String keyword,
			@McpToolParam(required = false, description = "글쓴이 닉네임 (정확히 일치, 50자 이하). '님' 같은 호칭은 뺀다") String author,
			@McpToolParam(required = false, description = "모두 달려 있어야 하는 태그 (최대 5개, 대소문자 무시)") List<String> tags,
			@McpToolParam(required = false, description = "시작 날짜 yyyy-MM-dd (한국 시간, 포함)") String from,
			@McpToolParam(required = false, description = "끝 날짜 yyyy-MM-dd (한국 시간, 포함)") String to,
			@McpToolParam(required = false, description = "최대 개수 1~20, 기본 10") Integer limit) {
		return runner.run("search_posts",
				args("keyword", keyword, "author", author, "tags", tags, "from", from, "to", to, "limit", limit), false, () -> {
					if (keyword != null && keyword.strip().length() > 100) {
						throw new IllegalArgumentException("keyword는 100자 이하여야 해요.");
					}
					requireAuthorLength(author);
					if (tags != null && tags.size() > 5) {
						throw new IllegalArgumentException("tags는 5개까지 넣을 수 있어요.");
					}
					int size = limit == null ? 10 : limit;
					if (size < 1 || size > 20) {
						throw new IllegalArgumentException("limit은 1~20이어야 해요.");
					}
					LocalDate start = date("from", from);
					LocalDate end = date("to", to);
					if (start != null && end != null && start.isAfter(end)) {
						throw new IllegalArgumentException("from이 to보다 늦어요.");
					}
					Instant since = start == null ? null : start.atStartOfDay(SEOUL).toInstant();
					Instant until = end == null ? null : end.plusDays(1).atStartOfDay(SEOUL).toInstant();
					List<PostHit> hits = new ArrayList<>(posts.search(keyword, author, tags, since, until, size).stream()
							.map(p -> new PostHit(p.getId(), p.getTitle(), p.getAuthor(), p.getTags(), p.getCreatedAt(),
									snippet(p.getBody(), keyword), "KEYWORD"))
							.toList());
					if (keyword != null && !keyword.isBlank() && hits.size() < size) {
						hits.addAll(byMeaning(keyword.strip(), author, tags, since, until, size - hits.size(), hits));
					}
					return hits;
				});
	}

	@McpTool(name = "search_comments", description = "댓글을 작성자(닉네임 일치)와 키워드(댓글 본문 부분 일치)로 최신순으로 찾는다. "
			+ "결과마다 댓글이 달린 글 id와 제목을 준다. 글을 쓴 사람으로 찾을 때는 search_posts의 author를 쓴다.",
			annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	CallToolResult searchComments(
			@McpToolParam(required = false, description = "댓글 작성자 닉네임 (정확히 일치, 50자 이하). '님' 같은 호칭은 뺀다") String author,
			@McpToolParam(required = false, description = "댓글 본문에서 찾을 글자 (100자 이하). 띄어 쓴 단어는 모두 들어 있는 댓글을 찾는다") String keyword,
			@McpToolParam(required = false, description = "최대 개수 1~20, 기본 10") Integer limit) {
		return runner.run("search_comments", args("author", author, "keyword", keyword, "limit", limit), false, () -> {
			requireAuthorLength(author);
			if (keyword != null && keyword.strip().length() > 100) {
				throw new IllegalArgumentException("keyword는 100자 이하여야 해요.");
			}
			int size = limit == null ? 10 : limit;
			if (size < 1 || size > 20) {
				throw new IllegalArgumentException("limit은 1~20이어야 해요.");
			}
			return posts.searchComments(author, keyword, size).stream()
					.map(hit -> new CommentHit(hit.post().getId(), hit.post().getTitle(), hit.comment().getAuthor(),
							hit.comment().getBody(), hit.comment().getCreatedAt()))
					.toList();
		});
	}

	private static void requireAuthorLength(String author) {
		if (author != null && author.strip().length() > 50) {
			throw new IllegalArgumentException("author는 50자 이하여야 해요.");
		}
	}

	@McpTool(name = "summarize_thread", description = "글과 댓글을 3줄 이내로 요약한다. 질문 글이면 질문과 댓글의 결론을 함께 준다. "
			+ "본문 전체가 필요 없을 때 get_post 대신 쓴다.",
			annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	CallToolResult summarizeThread(@McpToolParam(description = "글 id (1 이상)") Long postId) {
		return runner.run("summarize_thread", args("postId", postId), true,
				() -> summaries.summarize(requirePostId(postId)));
	}

	@McpTool(name = "ask_board", description = "게시판 글을 근거로 개발 공부 질문에 답하고 근거 글 id(citedPostIds)를 준다. "
			+ "grounded=false면 게시판에 근거가 없어 일반 지식으로 답했거나 답하지 않은 것이다.",
			annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	CallToolResult askBoard(@McpToolParam(description = "질문 (500자 이하)") String question) {
		return runner.run("ask_board", args("question", question), true, () -> {
			if (question == null || question.isBlank() || question.strip().length() > 500) {
				throw new IllegalArgumentException("question은 1~500자여야 해요.");
			}
			return answers.ask(question.strip(), RagAnswerService.Listener.NONE);
		});
	}

	/**
	 * 키워드와 뜻이 가까운 글(임베딩 거리 maxDistance 이하)을 가까운 순으로. 글쓴이·태그·기간 조건은 키워드 검색과 똑같이 건다.
	 * 임베딩 호출이 실패하면(키 없음·한도) 키워드 결과만 주도록 빈 목록을 돌려준다.
	 */
	private List<PostHit> byMeaning(String keyword, String author, List<String> tags, Instant since, Instant until, int room,
			List<PostHit> already) {
		List<ChunkHit> chunks;
		try {
			chunks = rag.search(keyword, 30);
		}
		catch (GeminiUnavailableException ex) {
			log.warn("뜻 검색 건너뜀(키워드 결과만): {}", ex.getMessage());
			return List.of();
		}
		Set<Long> seen = new LinkedHashSet<>(already.stream().map(PostHit::id).toList());
		Map<Long, String> snippets = new HashMap<>();
		List<Long> ids = new ArrayList<>();
		for (ChunkHit chunk : chunks) { // 거리 순이라 글마다 처음 나온 조각이 가장 가깝다
			if (chunk.distance() <= maxDistance && seen.add(chunk.postId())) {
				ids.add(chunk.postId());
				snippets.put(chunk.postId(), chunk.content());
			}
		}
		Set<String> wanted = new LinkedHashSet<>(
				tags == null ? List.of() : tags.stream().map(t -> t.strip().toLowerCase(Locale.ROOT)).toList());
		List<PostHit> hits = new ArrayList<>();
		for (long id : ids) {
			if (hits.size() >= room) {
				break;
			}
			Post p = posts.get(id).post();
			boolean tagsOk = p.getTags().stream().map(t -> t.toLowerCase(Locale.ROOT)).toList().containsAll(wanted);
			boolean authorOk = author == null || author.isBlank() || p.getAuthor().equalsIgnoreCase(author.strip());
			boolean timeOk = (since == null || !p.getCreatedAt().isBefore(since))
					&& (until == null || p.getCreatedAt().isBefore(until));
			if (tagsOk && authorOk && timeOk) {
				String text = snippets.get(id);
				hits.add(new PostHit(p.getId(), p.getTitle(), p.getAuthor(), p.getTags(), p.getCreatedAt(),
						text.length() > 120 ? text.substring(0, 120) + "…" : text, "MEANING"));
			}
		}
		return hits;
	}

	private static LocalDate date(String name, String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return LocalDate.parse(value.strip());
		}
		catch (DateTimeParseException ex) {
			throw new IllegalArgumentException(name + "는 yyyy-MM-dd 형식이어야 해요: " + value);
		}
	}

	/** 키워드가 처음 나온 곳 앞뒤 150자. 키워드가 없거나 제목에만 있으면 본문 앞 150자. */
	private static String snippet(String body, String keyword) {
		int at = keyword == null || keyword.isBlank() ? -1
				: body.toLowerCase(Locale.ROOT).indexOf(keyword.strip().split("\\s+")[0].toLowerCase(Locale.ROOT)); // 첫 단어 근처를 보여 준다
		int start = Math.max(0, at - 40);
		int end = Math.min(body.length(), start + 150);
		return (start > 0 ? "…" : "") + body.substring(start, end) + (end < body.length() ? "…" : "");
	}

	static long requirePostId(Long postId) {
		if (postId == null || postId < 1) {
			throw new IllegalArgumentException("postId는 1 이상의 정수여야 해요.");
		}
		return postId;
	}

	/** 로그용 인자 묶음. Map.of는 null 값을 못 받는다. */
	static Map<String, Object> args(Object... keyValues) {
		Map<String, Object> map = new HashMap<>();
		for (int i = 0; i < keyValues.length; i += 2) {
			map.put((String) keyValues[i], keyValues[i + 1]);
		}
		return map;
	}
}
