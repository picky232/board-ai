package board.ai_board.service;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.springframework.stereotype.Service;

import board.ai_board.agent.AgentToolExecutor;
import board.ai_board.dto.AgentRequest;
import board.ai_board.dto.DraftReviewResponse;
import board.ai_board.dto.DraftReviewResponse.Reference;
import board.ai_board.entity.AgentLog;
import board.ai_board.entity.AgentLog.Status;
import board.ai_board.mcp.PostTool.DuplicateResult;
import io.modelcontextprotocol.spec.McpSchema;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@Slf4j
public class DraftReviewService {
    private static final double MIN_REFERENCE_SCORE = 0.5;

    private final AgentToolExecutor executor;
    private final AgentLogService logs;
    private final ObjectMapper mapper;
    private final AiService ai;

    public DraftReviewResponse review(AgentRequest draft) {
        return review(draft, UUID.randomUUID());
    }

    public DraftReviewResponse review(AgentRequest draft, UUID executionId) {
        var run = new ReviewRun(executionId.toString());
        String body = draft.body().strip();
        String title = draft.title() == null || draft.title().isBlank()
                ? AiService.limitTitle(body) : draft.title().strip();
        var input = Map.<String, Object>of("title", title, "body", body);
        var duplicate = run.call("detect_duplicate", input,
                node -> mapper.treeToValue(node, DuplicateResult.class));

        // 같은 글에서 여러 청크가 검색돼도 상세 조회는 한 번만 한다.
        var refs = new LinkedHashMap<Long, Reference>();
        var details = new ArrayList<JsonNode>();
        if (duplicate != null) {
            for (var hit : duplicate.relatedPosts()) {
                if (hit.score() < MIN_REFERENCE_SCORE || refs.containsKey(hit.postId())) continue;
                refs.put(hit.postId(), new Reference(hit.postId(), hit.title(), hit.score()));
                var detail = run.call("get_post", Map.of("postId", hit.postId()), node -> {
                    if (node.path("id").asLong(-1) != hit.postId()) {
                        throw new IllegalArgumentException("게시글 ID 불일치");
                    }
                    return node;
                });
                if (detail != null) details.add(detail);
                if (refs.size() == 3) break;
            }
        }
        var tags = run.call("suggest_tags", input, node -> List.of(mapper.treeToValue(node, String[].class)));
        Boolean possible = duplicate == null ? null : duplicate.possibleDuplicate();
        String answer;
        String suggestion = null;
        try {
            var advice = ai.adviseDraft(Map.of("draft", input, "details", details,
                    "possibleDuplicate", Optional.ofNullable(possible), "failedTools", run.failedTools));
            answer = advice.answer();
            suggestion = AiService.limitTitle(advice.suggestedTitle());
        } catch (RuntimeException e) {
            log.warn("[Agent] 작성 제안 실패 runId={}", run.id, e);
            answer = "작성 방향과 제목을 추천하지 못했어요.";
        }
        if (duplicate == null) {
            answer = "중복 검사를 완료하지 못해 새 글과 댓글 중 어느 쪽이 적절한지 판단할 수 없어요. 다시 점검해 주세요.";
        } else if (refs.isEmpty()) {
            answer = "관련 게시글을 찾지 못했어요.\n" + answer;
        }
        if (!run.failures.isEmpty()) answer += "\n" + String.join("\n", run.failures);
        return new DraftReviewResponse(answer, possible, suggestion, tags == null ? List.of() : tags,
                List.copyOf(refs.values()), List.copyOf(run.tools));
    }

    // 요청별로 호출 순서와 실패 이유를 관리한다.
    private class ReviewRun {
        final String id;

        ReviewRun(String id) { this.id = id; }
        final List<String> tools = new ArrayList<>();
        final List<String> failedTools = new ArrayList<>();
        final List<String> failures = new ArrayList<>();

        <T> T call(String name, Map<String, Object> args, Function<JsonNode, T> decode) {
            tools.add(name);
            long start = System.nanoTime();
            String error = null;
            try {
                var result = executor.execute(name, args);
                var texts = result.content().stream().filter(McpSchema.TextContent.class::isInstance)
                        .map(McpSchema.TextContent.class::cast).map(McpSchema.TextContent::text).toList();
                if (Boolean.TRUE.equals(result.isError())) {
                    error = texts.isEmpty() ? "도구 실행 실패" : texts.getFirst().lines()
                            .map(String::strip).distinct().collect(java.util.stream.Collectors.joining("\n"));
                    return null;
                }
                // MCP의 구조화 응답과 JSON 텍스트 응답을 모두 처리한다.
                if (result.structuredContent() != null) {
                    JsonNode data = mapper.valueToTree(result.structuredContent());
                    return decode.apply(data.has("result") ? data.get("result") : data);
                }
                if ("suggest_tags".equals(name) && (texts.size() > 1 ||
                        texts.size() == 1 && !texts.getFirst().strip().startsWith("["))) {
                    return decode.apply(mapper.valueToTree(texts));
                }
                return decode.apply(mapper.readTree(texts.getFirst()));
            } catch (RuntimeException e) {
                log.warn("[Agent] 점검 실패 runId={} tool={}", id, name, e);
                error = "도구 호출 또는 응답 처리 실패";
                return null;
            } finally {
                if (error != null) {
                    failedTools.add(name);
                    failures.add(name + " - " + error);
                }
                long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                try {
                    logs.save(new AgentLog(id, tools.size(), name,
                            error == null ? Status.SUCCESS : Status.FAILED, error, ms));
                } catch (RuntimeException e) {
                    log.warn("[Agent] 로그 저장 실패 runId={}", id, e);
                }
            }
        }
    }
}
