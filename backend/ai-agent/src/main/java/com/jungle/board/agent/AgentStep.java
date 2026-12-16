package com.jungle.board.agent;

import com.jungle.board.agent.BoardMcpClient.ToolCall;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 에이전트가 도구를 한 번 쓴 기록. 응답의 "사용한 도구"와 실행 로그(agent_runs.steps)에 그대로 들어간다.
 * 점검 인자에는 본문이 10000자까지 오므로 글자 인자는 값마다 잘라 둔다(통째로 자르면 JSON이 깨진다).
 * 실패했을 때만: error는 도구가 준 원문 "[코드] 안내문"(개발자용), message는 사용자에게 보여 줄 문장(ToolFailure의 틀).
 */
public record AgentStep(String tool, Map<String, Object> args, boolean ok, String error, String message, long millis) {

	private static final int ARG_MAX = 200;

	static AgentStep of(ToolCall call) {
		Map<String, Object> shortArgs = new LinkedHashMap<>();
		call.args().forEach((key, value) -> shortArgs.put(key,
				value instanceof String s && s.length() > ARG_MAX ? s.substring(0, ARG_MAX) + "…" : value));
		return new AgentStep(call.tool(), shortArgs, call.ok(), call.ok() ? null : call.text(),
				call.ok() ? null : ToolFailure.message(call.tool(), call.text()), call.millis());
	}
}
