package board.ai_board.mcp;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import board.ai_board.dto.PostDetailResponse;
import board.ai_board.dto.PostsViewResponse;
import board.ai_board.entity.Tags;
import board.ai_board.mcp.ToolExecution.InputError;
import board.ai_board.service.PostSearchService;
import board.ai_board.service.PostService;
import board.ai_board.service.AiService;
import board.ai_board.service.PostSearchService.SearchHit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class PostTool {
    private final PostService postService;
    private final AiService aiService;
    private final PostSearchService postSearchService;

    @McpTool(name = "get_post", description = "게시글 ID로 제목, 본문, 작성자, 태그, 댓글을 조회합니다.")
    public PostDetailResponse getPost(
            @McpToolParam(description = "조회할 게시글 ID", required = true) Long postId) {
        return ToolExecution.run("get_post", () -> {
            log.info("[MCP] get_post | postId={}", postId);
            if (postId == null || postId < 1) {
                throw new InputError("게시글 ID는 1 이상이어야 합니다.");
            }
            return postService.postDetail(postId);
        });
    }

    @McpTool(name = "search_posts", description = "키워드, 태그, 작성 기간 중 하나 이상으로 게시글을 검색합니다.")
    public List<PostsViewResponse> searchPosts(
            @McpToolParam(description = "제목 또는 본문 검색어", required = false) String keyword,

            @McpToolParam(description = "검색할 태그", required = false) String tag,

            @McpToolParam(description = "검색 시작일 (yyyy-MM-dd)", required = false) String startDate,

            @McpToolParam(description = "검색 종료일 (yyyy-MM-dd)", required = false) String endDate) {
        return ToolExecution.run("search_posts", () -> {
            String query = normalize(keyword);
            String tagName = normalize(tag);
            LocalDate start = parseDate(startDate);
            LocalDate end = parseDate(endDate);
            if (query == null && tagName == null && start == null && end == null) {
                throw new InputError("검색 조건을 하나 이상 입력하세요.");
            }
            if (tagName != null && tagName.codePointCount(0, tagName.length()) > Tags.MAX_NAME_LENGTH) {
                throw new InputError("태그는 " + Tags.MAX_NAME_LENGTH + "자 이하여야 합니다.");
            }
            if (start != null && end != null && start.isAfter(end)) {
                throw new InputError("시작일은 종료일보다 늦을 수 없습니다.");
            }
            log.info("[MCP] search_posts | 키워드 여부={} | 태그 여부={} | 기간={}~{}",
                    query != null, tagName != null, start, end);
            return postService.searchPosts(query, tagName, start, end);
        });
    }

    @McpTool(name = "suggest_tags", description = "게시글 제목과 본문을 분석하여 관련 태그를 3~5개 추천합니다.")
    public List<String> suggestTags(
            @McpToolParam(description = "게시글 제목", required = true) String title,
            @McpToolParam(description = "게시글 본문", required = true) String body) {
        return ToolExecution.run("suggest_tags", () -> {

            if (title == null || title.isBlank()) {
                throw new InputError("제목을 입력하세요.");
            }

            if (body == null || body.isBlank()) {
                throw new InputError("본문을 입력하세요.");
            }

            return aiService.suggestTags(
                    title.strip(),
                    body.strip());
        });
    }

    public record DuplicateResult(boolean possibleDuplicate, double maxScore, List<SearchHit> relatedPosts) {
    }

    @McpTool(name = "detect_duplicate", description = "새 게시글의 제목과 본문을 기존 게시글과 비교하여 중복 가능성을 확인합니다.")
    public DuplicateResult detectDuplicate(
            @McpToolParam(description = "게시글 제목", required = true) String title,

            @McpToolParam(description = "게시글 본문", required = true) String body) {
        return ToolExecution.run("detect_duplicate", () -> {
            if (title == null || title.isBlank()) {
                throw new InputError("제목을 입력하세요.");
            }

            if (body == null || body.isBlank()) {
                throw new InputError("본문을 입력하세요.");
            }

            String text = title + "\n" + body;

            List<SearchHit> hits = postSearchService.search(text);

            double maxScore = hits.isEmpty() ? 0.0 : hits.getFirst().score();

            boolean possibleDuplicate = maxScore >= 0.65;

            return new DuplicateResult(possibleDuplicate, maxScore, hits);
        });
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private LocalDate parseDate(String date) {
        String value = normalize(date);
        if (value == null) {
            return null;
        }

        try {
            if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw new InputError("날짜는 yyyy-MM-dd 형식으로 입력하세요.");
            }
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new InputError("유효한 날짜를 입력하세요.");
        }
    }

    @McpTool(name = "summarize_thread", description = "게시글 ID를 받아 본문과 댓글의 논의 흐름, 핵심 내용, 미해결 질문을 요약합니다.")
    public AiService.SummaryResponse summarizeThread(
            @McpToolParam(description = "요약할 게시글 ID", required = true) Long postId) {
        return ToolExecution.run("summarize_thread", () -> {

            if (postId == null || postId < 1) {
                throw new InputError("게시글 ID는 1 이상이어야 합니다.");
            }

            log.info("[MCP] summarize_thread | postId={}", postId);

            return aiService.summarizeThread(postId);
        });
    }
}
