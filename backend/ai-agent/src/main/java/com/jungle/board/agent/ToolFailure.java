package com.jungle.board.agent;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 도구 실패를 두 방향으로 알린다.
 * 사용자: "[AI_UNAVAILABLE] …" 같은 코드 대신 "무엇을 못 했고, 왜, 무엇을 하면 되는지"를 미리 정해 둔 문장 틀로 답한다.
 * 개발자: 우리가 고쳐야 하는 실패(연결 끊김, 서버 예외, 모르는 코드)는 ERROR와 "[수정 필요]" 표시로 남겨 바로 찾게 한다.
 * 사용자 입력 문제(없는 글, 잘못된 입력, 횟수 초과)는 정상 흐름이라 INFO, 외부 AI 장애는 잦으면 봐야 해서 WARN.
 */
final class ToolFailure {

	private static final Logger log = LoggerFactory.getLogger(ToolFailure.class);
	private static final Pattern CODE = Pattern.compile("^\\[([A-Z_]+)]");

	/** 도구 이름 → 사용자에게 보이는 기능 이름(조사 포함). 새 도구를 추가하면 여기에도 넣는다(없으면 "요청한 기능을"). */
	private static final Map<String, String> FEATURE = Map.of(
			"search_posts", "글 찾기를",
			"search_comments", "댓글 찾기를",
			"get_post", "글 불러오기를",
			"summarize_thread", "글 요약을",
			"ask_board", "질문 답변을",
			"detect_duplicate", "비슷한 글 찾기를",
			"suggest_tags", "태그 추천을",
			"create_post_draft", "제목·초안 만들기를");

	private ToolFailure() {
	}

	/** "[코드] 안내문"에서 코드를 꺼낸다. 코드가 없으면 UNKNOWN(우리가 예상하지 못한 모양이라 고쳐야 한다). */
	static String code(String errorText) {
		Matcher matcher = CODE.matcher(errorText == null ? "" : errorText);
		return matcher.find() ? matcher.group(1) : "UNKNOWN";
	}

	/** 사용자에게 보여 줄 문장: "{기능} 하지 못했어요. {이유와 할 일}" */
	static String message(String tool, String errorText) {
		String reason = switch (code(errorText)) {
			case "AI_UNAVAILABLE" -> "AI 서비스가 지금 응답하지 않아요. 잠시 후 다시 시도해 주세요.";
			case "RATE_LIMITED" -> "요청이 한꺼번에 몰렸어요. 1분 뒤에 다시 시도해 주세요.";
			case "NOT_FOUND" -> "해당 글이 없어요. 글 번호를 확인해 주세요.";
			case "INVALID_INPUT" -> "요청 내용을 이해하지 못했어요. 조금 더 구체적으로 말해 주세요.";
			case "MCP_UNAVAILABLE" -> "내부 연결에 문제가 생겼어요. 확인해서 고칠게요.";
			default -> "예상하지 못한 문제가 생겼어요. 확인해서 고칠게요.";
		};
		return FEATURE.getOrDefault(tool, "요청한 기능을") + " 하지 못했어요. " + reason;
	}

	/** 우리 쪽 버그·장애라 사람이 봐야 하는 실패인가 */
	static boolean needsFix(String code) {
		return switch (code) {
			case "INVALID_INPUT", "NOT_FOUND", "RATE_LIMITED", "AI_UNAVAILABLE" -> false;
			default -> true; // MCP_UNAVAILABLE, INTERNAL, UNKNOWN
		};
	}

	/** 실행 로그(agent_runs) 번호와 함께 남긴다. 그 번호로 요청·단계 전체를 다시 볼 수 있다. */
	static void report(Long runId, AgentStep step) {
		String code = code(step.error());
		if (needsFix(code)) {
			log.error("[수정 필요] 에이전트 도구 실패 runId={} tool={} code={} 원문={}", runId, step.tool(), code, step.error());
		}
		else if ("AI_UNAVAILABLE".equals(code)) {
			log.warn("에이전트 도구 실패(외부 AI) runId={} tool={} 원문={}", runId, step.tool(), step.error());
		}
		else {
			log.info("에이전트 도구 실패(사용자 입력·한도) runId={} tool={} code={}", runId, step.tool(), code);
		}
	}
}
