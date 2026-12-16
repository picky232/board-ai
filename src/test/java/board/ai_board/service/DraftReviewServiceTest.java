package board.ai_board.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import board.ai_board.agent.AgentToolExecutor;
import board.ai_board.dto.AgentRequest;
import board.ai_board.entity.AgentLog;
import io.modelcontextprotocol.spec.McpSchema;
import tools.jackson.databind.ObjectMapper;

class DraftReviewServiceTest {
    private McpSchema.CallToolResult result(String text, boolean error) {
        return new McpSchema.CallToolResult(List.of(McpSchema.TextContent.builder(text).build()), error, null, null);
    }

    @org.junit.jupiter.api.Test
    void capsTitlesWithoutSplittingEmoji() {
        assertThat(AiService.limitTitle("가".repeat(50))).hasSize(50);
        assertThat(AiService.limitTitle("가".repeat(51))).isEqualTo("가".repeat(49) + "…");
        assertThat(AiService.limitTitle("가".repeat(48) + "😀!")).isEqualTo("가".repeat(48) + "…");
    }

    @ParameterizedTest
    @ValueSource(doubles = {0.4529, 0.4999, 0.5, 0.61})
    void filtersBeforeDetailLookupAndDisplay(double score) {
        var executor = mock(AgentToolExecutor.class);
        var ai = mock(AiService.class);
        var service = new DraftReviewService(executor, mock(AgentLogService.class), new ObjectMapper(), ai);
        String duplicate = """
                {"possibleDuplicate":false,"maxScore":%s,"relatedPosts":[
                  {"postId":26,"title":"TCP","score":%s,"chunkIndex":0,"chunkText":"본문"}]}
                """.formatted(score, score);
        when(executor.execute(eq("detect_duplicate"), anyMap())).thenReturn(result(duplicate, false));
        when(executor.execute("get_post", Map.of("postId", 26L))).thenReturn(result("{\"id\":26}", false));
        when(executor.execute(eq("suggest_tags"), anyMap())).thenReturn(result("[]", false));
        when(ai.adviseDraft(anyMap())).thenReturn(new AiService.DraftAdvice("새 글 작성", "TCP 질문"));

        var review = service.review(new AgentRequest(null, null, null, "TCP 질문"));
        int expected = score >= 0.5 ? 1 : 0;
        verify(executor, times(expected)).execute(eq("get_post"), anyMap());
        assertThat(review.references()).hasSize(expected);
        assertThat(review.possibleDuplicate()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"match", "empty", "failed"})
    void reviewsBodyOnlyDraft(String scenario) {
        var executor = mock(AgentToolExecutor.class);
        var ai = mock(AiService.class);
        var logs = mock(AgentLogService.class);
        var service = new DraftReviewService(executor, logs, new ObjectMapper(), ai);
        boolean match = scenario.equals("match");
        boolean failed = scenario.equals("failed");
        String hit = """
                {"postId":13,"title":"문맥 교환","score":0.81,"chunkIndex":0,"chunkText":"본문"}
                """;
        String hits = match ? "[" + hit + "," + hit + "]" : "[]";
        String duplicate = """
                {"possibleDuplicate":%s,"maxScore":%s,"relatedPosts":%s}
                """.formatted(match, match ? 0.81 : 0, hits);
        when(executor.execute(eq("detect_duplicate"), anyMap()))
                .thenReturn(result(failed ? "검색 실패\n검색 실패" : duplicate, failed));
        when(executor.execute("get_post", Map.of("postId", 13L)))
                .thenReturn(result("{\"id\":13,\"comments\":[\"추가 설명\"]}", false));
        when(executor.execute(eq("suggest_tags"), anyMap())).thenReturn(result("[\"OS\"]", false));
        when(ai.adviseDraft(anyMap())).thenAnswer(call -> {
            Map<String, Object> evidence = call.getArgument(0);
            assertThat(evidence.get("details").toString().contains("추가 설명")).isEqualTo(match);
            return new AiService.DraftAdvice(match ? "댓글 작성" : "새 글 작성", "추천 제목");
        });

        var review = service.review(new AgentRequest(null, null, null, "문맥 교환 비용"));
        assertThat(review.suggestedTag()).containsExactly("OS");
        assertThat(review.suggestedTitle()).isEqualTo("추천 제목");
        assertThat(review.possibleDuplicate()).isEqualTo(failed ? null : Boolean.valueOf(match));
        if (failed) assertThat(review.answer()).containsOnlyOnce("검색 실패").contains("판단할 수 없어요").doesNotContain("새 글 작성");
        if (match) {
            assertThat(review.references()).hasSize(1);
            assertThat(review.references().getFirst().score()).isEqualTo(0.81);
            assertThat(review.usedTools()).containsExactly("detect_duplicate", "get_post", "suggest_tags");
        } else {
            assertThat(review.references()).isEmpty();
            assertThat(review.usedTools()).containsExactly("detect_duplicate", "suggest_tags");
        }
        verify(logs, times(review.usedTools().size())).save(any(AgentLog.class));
    }
}
