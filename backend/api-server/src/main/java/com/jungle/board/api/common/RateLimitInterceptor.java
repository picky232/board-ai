package com.jungle.board.api.common;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Gemini를 부르는 요청(/api/rag/*, /api/agent/*)과 글·댓글 쓰기를 접속 주소별로 1분에 N번까지만 받는다. 넘으면 429.
 * 글·댓글 하나마다 임베딩과 요약 호출이 나가므로 쓰기도 센다. 추천 질문 목록은 Gemini를 안 부르므로 세지 않는다.
 * shortcut: 바로 앞 접속 주소(getRemoteAddr) 기준이라 Next 프록시·ALB 뒤에서는 모든 사용자가 한 주소로 묶여
 * 전체 한도처럼 동작한다. AWS 배포 때 X-Forwarded-For를 믿도록 설정(server.forward-headers-strategy)을 붙인다.
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor, WebMvcConfigurer {

	private final int aiPerMinute;
	private final int writePerMinute;
	private final Map<String, Integer> counts = new ConcurrentHashMap<>();
	private volatile long minute;

	public RateLimitInterceptor(@Value("${app.rate-limit.ai-per-minute}") int aiPerMinute,
			@Value("${app.rate-limit.write-per-minute}") int writePerMinute) {
		this.aiPerMinute = aiPerMinute;
		this.writePerMinute = writePerMinute;
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(this).addPathPatterns("/api/**");
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		String uri = request.getRequestURI();
		String bucket;
		int limit;
		if (uri.startsWith("/api/agent/") || uri.startsWith("/api/rag/") && !uri.equals("/api/rag/suggestions")) {
			bucket = "ai";
			limit = aiPerMinute;
		}
		else if ("POST".equals(request.getMethod()) && uri.startsWith("/api/posts")) {
			bucket = "write";
			limit = writePerMinute;
		}
		else {
			return true;
		}
		long now = System.currentTimeMillis() / 60_000;
		if (now != minute) { // 분이 바뀌면 새로 센다. 경계에서 몇 건 더 들어올 수 있지만 한도 보호에는 충분하다.
			minute = now;
			counts.clear();
		}
		if (counts.merge(bucket + "|" + request.getRemoteAddr(), 1, Integer::sum) > limit) {
			throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많아요. 1분 뒤에 다시 시도해 주세요.");
		}
		return true;
	}
}
