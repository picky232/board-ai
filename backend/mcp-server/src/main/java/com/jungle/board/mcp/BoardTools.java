package com.jungle.board.mcp;

import com.jungle.board.core.post.Comment;
import com.jungle.board.core.post.Post;
import com.jungle.board.core.post.PostService;
import com.jungle.board.core.post.PostService.PostThread;
import com.jungle.board.rag.PostSummaryService;
import com.jungle.board.rag.RagAnswerService;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpTool.McpAnnotations;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/**
 * 에이전트용 MCP 도구. REST 컨트롤러처럼 입력 검증과 응답 모양만 맡고, 규칙은 core 서비스에 둔다.
 * 전부 읽기 전용이다: 글 본문은 누구나 쓸 수 있어서, 쓰기 도구가 있으면 글 속 문장이 에이전트를 조종할 수 있다.
 */
@Component
class BoardTools {

	private static final int MAX_BODY = 4000;
	private static final int MAX_COMMENTS = 20;
	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	private final ToolRunner runner;
	private final PostService posts;
	private final PostSummaryService summaries;
	private final RagAnswerService answers;

	BoardTools(ToolRunner runner, PostService posts, PostSummaryService summaries, RagAnswerService answers) {
		this.runner = runner;
		this.posts = posts;
		this.summaries = summaries;
		this.answers = answers;
	}

	record PostHit(long id, String title, String author, List<String> tags, Instant createdAt, String snippet) {
	}

	record CommentView(String author, String body, Instant createdAt) {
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

	@McpTool(name = "search_posts", description = "키워드(제목·본문 부분 일치), 태그(모두 포함), 기간으로 글을 최신순으로 찾는다. "
			+ "조건 없이 부르면 최신 글 목록이다. 뜻이 비슷한 글은 detect_duplicate, 내용 질문은 ask_board를 쓴다.",
			annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	CallToolResult searchPosts(
			@McpToolParam(required = false, description = "제목·본문에서 찾을 글자 (100자 이하)") String keyword,
			@McpToolParam(required = false, description = "모두 달려 있어야 하는 태그 (최대 5개, 대소문자 무시)") List<String> tags,
			@McpToolParam(required = false, description = "시작 날짜 yyyy-MM-dd (한국 시간, 포함)") String from,
			@McpToolParam(required = false, description = "끝 날짜 yyyy-MM-dd (한국 시간, 포함)") String to,
			@McpToolParam(required = false, description = "최대 개수 1~20, 기본 10") Integer limit) {
		return runner.run("search_posts", args("keyword", keyword, "tags", tags, "from", from, "to", to, "limit", limit),
				false, () -> {
					if (keyword != null && keyword.strip().length() > 100) {
						throw new IllegalArgumentException("keyword는 100자 이하여야 해요.");
					}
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
					return posts.search(keyword, tags,
							start == null ? null : start.atStartOfDay(SEOUL).toInstant(),
							end == null ? null : end.plusDays(1).atStartOfDay(SEOUL).toInstant(), size)
							.stream()
							.map(p -> new PostHit(p.getId(), p.getTitle(), p.getAuthor(), p.getTags(), p.getCreatedAt(),
									snippet(p.getBody(), keyword)))
							.toList();
				});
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
				: body.toLowerCase(Locale.ROOT).indexOf(keyword.strip().toLowerCase(Locale.ROOT));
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
