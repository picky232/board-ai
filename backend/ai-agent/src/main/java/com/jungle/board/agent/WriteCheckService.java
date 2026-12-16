package com.jungle.board.agent;

import com.jungle.board.agent.BoardMcpClient.ToolCall;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 작성 화면 "AI로 점검". 할 일이 정해져 있어서 모델에게 순서를 고르게 하지 않고 코드가 정한 순서로 MCP 도구를 부른다.
 * detect_duplicate → (비슷한 글이 있으면) 가장 가까운 글 get_post. 이와 별개로 suggest_tags, create_post_draft(제목 개선안)를 동시에 부른다.
 * 둘 다 reasoning 모델이라 순서대로 부르면 기다리는 시간이 두 배가 된다.
 * 도구 하나가 실패해도 나머지 결과는 돌려주고 실패는 steps에 남긴다. 아무것도 저장하지 않는다.
 * Gemini 호출: 임베딩 1(detect_duplicate) + 채팅 2(suggest_tags, create_post_draft). 채팅은 실패하면 fast 모델로 한 번 더.
 */
@Service
public class WriteCheckService {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final int IDEA_MAX = 10000; // create_post_draft의 입력 한도
	private static final ExecutorService PARALLEL = Executors.newVirtualThreadPerTaskExecutor();

	/** 도구가 돌려준 JSON을 그대로 담는다. 실패한 도구 칸은 null. */
	public record Report(String verdict, JsonNode candidates, JsonNode closestPost, String suggestedTitle,
			JsonNode outline, JsonNode tags) {
	}

	private final BoardMcpClient mcp;

	WriteCheckService(BoardMcpClient mcp) {
		this.mcp = mcp;
	}

	/** steps에 도구 기록을 정해진 순서로 덧붙인다. */
	public Report check(String title, String body, List<AgentStep> steps) {
		String idea = "제목: " + title + "\n\n" + body;
		CompletableFuture<ToolCall> tagsCall = async("suggest_tags", Map.of("title", title, "body", body));
		CompletableFuture<ToolCall> draftCall = async("create_post_draft",
				Map.of("idea", idea.length() > IDEA_MAX ? idea.substring(0, IDEA_MAX) : idea));

		ToolCall duplicateCall = mcp.call("detect_duplicate", Map.of("title", title, "body", body));
		JsonNode duplicate = json(duplicateCall);
		JsonNode candidates = duplicate == null ? null : duplicate.path("candidates");
		ToolCall closestCall = candidates == null || candidates.isEmpty() ? null
				: mcp.call("get_post", Map.of("postId", candidates.get(0).path("postId").asLong()));
		JsonNode tags = json(tagsCall.join());
		JsonNode draft = json(draftCall.join());

		Stream.of(duplicateCall, closestCall, tagsCall.join(), draftCall.join())
				.filter(call -> call != null)
				.map(AgentStep::of)
				.forEach(steps::add);
		return new Report(duplicate == null ? null : duplicate.path("verdict").asString(null), candidates,
				json(closestCall), draft == null ? null : draft.path("title").asString(null),
				draft == null ? null : draft.path("outline"), tags == null ? null : tags.path("tags"));
	}

	private CompletableFuture<ToolCall> async(String tool, Map<String, Object> args) {
		return CompletableFuture.supplyAsync(() -> mcp.call(tool, args), PARALLEL);
	}

	/** 성공한 도구의 결과 JSON. 실패했거나 부르지 않았으면 null. */
	private static JsonNode json(ToolCall call) {
		if (call == null || !call.ok()) {
			return null;
		}
		try {
			return JSON.readTree(call.text());
		}
		catch (JacksonException ex) {
			return null; // 서버는 성공 결과를 항상 JSON으로 준다. 깨졌으면 그 칸만 비운다.
		}
	}
}
