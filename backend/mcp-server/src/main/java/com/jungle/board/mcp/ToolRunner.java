package com.jungle.board.mcp;

import com.jungle.board.core.post.PostNotFoundException;
import com.jungle.board.rag.GeminiUnavailableException;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 모든 도구가 거치는 공통 실행기: 결과를 JSON 글자로 바꾸고, 예외를 "[코드] 안내문" + isError로 바꾸고, 호출 로그를 남긴다.
 * 오류를 JSON-RPC 오류가 아니라 도구 결과(isError)로 돌려줘야 모델이 읽고 다시 시도할 수 있다.
 */
@Component
class ToolRunner {

	private static final Logger log = LoggerFactory.getLogger(ToolRunner.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final JdbcClient jdbc;
	private final int aiPerMinute;
	private final AtomicInteger aiCalls = new AtomicInteger();
	private volatile long minute;

	ToolRunner(JdbcClient jdbc, @Value("${app.rate-limit.ai-per-minute}") int aiPerMinute) {
		this.jdbc = jdbc;
		this.aiPerMinute = aiPerMinute;
	}

	/**
	 * usesAi: Gemini를 부르는 도구면 true. /mcp는 /api/** rate limit(RateLimitInterceptor)을 안 거치고, 요청 경로로는 어느 도구인지
	 * 알 수 없어서 여기서 센다. Gemini 한도는 키 하나에 걸리므로 접속 주소별이 아니라 서버 전체로 센다.
	 */
	CallToolResult run(String tool, Map<String, Object> args, boolean usesAi, Supplier<Object> body) {
		long start = System.nanoTime();
		String code = null;
		String message;
		try {
			if (usesAi && overAiLimit()) {
				throw new RateLimitedException();
			}
			message = JSON.writeValueAsString(body.get());
		}
		catch (RateLimitedException ex) {
			code = "RATE_LIMITED";
			message = "AI 도구 요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.";
		}
		catch (IllegalArgumentException ex) {
			code = "INVALID_INPUT";
			message = ex.getMessage();
		}
		catch (PostNotFoundException ex) {
			code = "NOT_FOUND";
			message = ex.getMessage();
		}
		catch (GeminiUnavailableException ex) {
			log.warn("MCP {}: Gemini 사용 불가: {}", tool, ex.getMessage());
			code = "AI_UNAVAILABLE";
			message = "AI 기능을 잠시 사용할 수 없어요. 잠시 후 다시 시도해 주세요.";
		}
		catch (RuntimeException ex) {
			log.error("MCP {} 실패", tool, ex);
			code = "INTERNAL";
			message = "도구 실행 중 문제가 생겼어요. 잠시 후 다시 시도해 주세요.";
		}
		String text = code == null ? message : "[" + code + "] " + message;
		record(tool, args, code, code == null ? null : message, (System.nanoTime() - start) / 1_000_000, text.length());
		return CallToolResult.builder().addTextContent(text).isError(code != null).build();
	}

	private boolean overAiLimit() {
		long now = System.currentTimeMillis() / 60_000;
		if (now != minute) { // RateLimitInterceptor와 같은 1분 단위 고정 창
			minute = now;
			aiCalls.set(0);
		}
		return aiCalls.incrementAndGet() > aiPerMinute;
	}

	private static class RateLimitedException extends RuntimeException {
	}

	private void record(String tool, Map<String, Object> args, String code, String error, long ms, int chars) {
		try {
			String json = JSON.writeValueAsString(args);
			jdbc.sql("""
					INSERT INTO mcp_tool_calls (tool, arguments, error_code, error_message, duration_ms, result_chars)
					VALUES (?, ?, ?, ?, ?, ?)
					""")
					.params(tool, json.length() > 1000 ? json.substring(0, 1000) : json, code, error, (int) ms, chars)
					.update();
		}
		catch (RuntimeException ex) {
			log.warn("MCP 호출 로그 저장 실패: {}", ex.getMessage()); // 로그 때문에 도구 결과를 잃지 않는다
		}
	}
}
