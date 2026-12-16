package com.jungle.board.mcp;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * /mcp 접근 제한. Spring AI 기본 설정은 Origin·Host를 검사하지 않아서(2026-12-14 확인) 두 가지를 막는다.
 * 1) 브라우저 경유 공격(DNS rebinding 등): Origin 헤더가 있으면 localhost 출처만 받는다. MCP 스펙이 서버에
 * 요구하는 검사다.
 * 2) 외부 호출: MCP_TOKEN이 있으면 "Authorization: Bearer 토큰"을 요구하고, 없으면 같은
 * 컴퓨터(loopback)에서 온 요청만 받는다.
 */
@Component
class McpAccessFilter extends OncePerRequestFilter {

	private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "::1");

	private final byte[] token;

	McpAccessFilter(@Value("${app.mcp.token:}") String token) {
		this.token = token.getBytes(StandardCharsets.UTF_8);
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = request.getRequestURI();
		return !(path.equals("/mcp") || path.startsWith("/mcp/"));
	}

	/* 브라우저 경유 공격 차단 (DNS rebinding으로 공격자 도메인이 나중에 화이트리스트에 들어오는 것을 막는다) */
	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String origin = request.getHeader("Origin");
		if (origin != null && !isLocalOrigin(origin)) {
			response.sendError(HttpServletResponse.SC_FORBIDDEN, "허용되지 않은 Origin입니다.");
			return;
		}
		if (token.length > 0) {
			String auth = request.getHeader("Authorization");
			byte[] given = auth == null || !auth.startsWith("Bearer ") ? new byte[0]
					: auth.substring(7).strip().getBytes(StandardCharsets.UTF_8);
			if (!MessageDigest.isEqual(token, given)) { // 글자 수가 같아도 비교 시간이 일정해야 토큰을 한 글자씩 못 알아낸다
				response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "MCP 토큰이 필요합니다.");
				return;
			}
		} else if (!InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress()) { // IP 글자라 DNS 조회는 없다
			response.sendError(HttpServletResponse.SC_FORBIDDEN, "MCP_TOKEN이 없으면 같은 컴퓨터에서만 /mcp를 쓸 수 있습니다.");
			return;
		}
		chain.doFilter(request, response);
	}

	private static boolean isLocalOrigin(String origin) {
		try {
			String host = URI.create(origin).getHost();
			return host != null && LOCAL_HOSTS.contains(host);
		} catch (IllegalArgumentException ex) {
			return false;
		}
	}
}
