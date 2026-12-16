package com.jungle.board.mcp;

import com.jungle.board.rag.DuplicateDetector;
import com.jungle.board.rag.WritingAssistService;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.util.Map;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpTool.McpAnnotations;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** 글쓰기를 돕는 MCP 도구. 셋 다 Gemini를 부르고, 결과는 돌려주기만 하고 저장하지 않는다. */
@Component
class WritingTools {

	private static final int BODY_MAX = 10000; // 글 작성 API의 본문 한도와 같다. 작성 화면의 초안을 그대로 넘길 수 있게.

	private final ToolRunner runner;
	private final DuplicateDetector duplicates;
	private final WritingAssistService assist;

	WritingTools(ToolRunner runner, DuplicateDetector duplicates, WritingAssistService assist) {
		this.runner = runner;
		this.duplicates = duplicates;
		this.assist = assist;
	}

	@McpTool(name = "detect_duplicate", description = "작성 중인 제목·본문과 뜻이 비슷한 기존 글을 찾아 DUPLICATE(중복 의심)/SIMILAR(비슷함)로 판정한다. "
			+ "키워드가 정확히 맞는 글은 search_posts를 쓴다.",
			annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	CallToolResult detectDuplicate(@McpToolParam(description = "작성 중인 글 제목 (1~200자)") String title,
			@McpToolParam(description = "작성 중인 글 본문 (1~10000자)") String body) {
		return runner.run("detect_duplicate", BoardTools.args("title", title, "body", body), true,
				() -> duplicates.detect(requireText("title", title, 200), requireText("body", body, BODY_MAX)));
	}

	@McpTool(name = "suggest_tags", description = "제목·본문에 맞는 태그를 기존 태그 위주로 최대 5개 추천한다. existing=false는 새 태그다.",
			annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	CallToolResult suggestTags(@McpToolParam(description = "글 제목 (1~200자)") String title,
			@McpToolParam(description = "글 본문 (1~10000자)") String body) {
		return runner.run("suggest_tags", BoardTools.args("title", title, "body", body), true,
				() -> Map.of("tags", assist.suggestTags(requireText("title", title, 200), requireText("body", body, BODY_MAX))));
	}

	@McpTool(name = "create_post_draft", description = "메모나 대충 쓴 초안으로 제목, 소제목 구성, 태그 초안을 만든다. 저장하지 않는다. "
			+ "기존 초안을 넣으면 제목 개선안으로도 쓸 수 있다.",
			annotations = @McpAnnotations(readOnlyHint = true, destructiveHint = false, openWorldHint = false))
	CallToolResult createPostDraft(@McpToolParam(description = "쓰고 싶은 내용 메모나 초안 (1~10000자)") String idea) {
		return runner.run("create_post_draft", BoardTools.args("idea", idea), true,
				() -> assist.createDraft(requireText("idea", idea, BODY_MAX)));
	}

	private static String requireText(String name, String value, int max) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(name + "을(를) 입력해 주세요.");
		}
		String text = value.strip();
		if (text.length() > max) {
			throw new IllegalArgumentException(name + "은(는) " + max + "자 이하로 입력해 주세요.");
		}
		return text;
	}
}
