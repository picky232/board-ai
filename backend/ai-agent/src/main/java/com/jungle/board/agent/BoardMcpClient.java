package com.jungle.board.agent;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Implementation;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * 에이전트가 게시판 도구를 부르는 MCP 클라이언트. 같은 서버의 /mcp에 Claude Desktop 같은 외부 에이전트와 똑같이 HTTP로 붙는다.
 * 서버가 다 뜨기 전에는 /mcp가 없으므로 처음 도구를 부를 때 연결한다. 연결에 실패하면 다음 호출에서 다시 연결한다.
 */
@Component
public class BoardMcpClient implements DisposableBean {

	private static final Logger log = LoggerFactory.getLogger(BoardMcpClient.class);
	// 도구 안에서 Gemini가 reasoning(30초) 실패 후 fast로 대체되는 경우까지 기다린다.
	private static final Duration TOOL_TIMEOUT = Duration.ofSeconds(90);

	/** 도구 한 번 호출의 결과. ok=false면 text는 "[코드] 안내문"이다. */
	public record ToolCall(String tool, Map<String, Object> args, boolean ok, String text, long millis) {
	}

	private final Environment env;
	private final String token;
	private McpSyncClient client; // client()에서만 만들고 바꾼다(synchronized)
	private volatile List<Tool> tools; // 서버의 도구 목록. 서버와 같은 프로세스라 재시작 전에는 안 바뀐다.

	BoardMcpClient(Environment env, @Value("${app.mcp.token:}") String token) {
		this.env = env;
		this.token = token;
	}

	/** tools/list: 서버가 내놓은 도구 이름·설명·입력 스키마. 에이전트는 이걸 보고 모델에게 도구를 소개한다. */
	public List<Tool> tools() {
		if (tools == null) {
			tools = client().listTools().tools();
		}
		return tools;
	}

	public ToolCall call(String tool, Map<String, Object> args) {
		long start = System.nanoTime();
		try {
			CallToolResult result = client().callTool(CallToolRequest.builder(tool).arguments(args).build());
			String text = result.content().stream()
					.filter(TextContent.class::isInstance)
					.map(c -> ((TextContent) c).text())
					.collect(Collectors.joining("\n"));
			return new ToolCall(tool, args, !Boolean.TRUE.equals(result.isError()), text, millisSince(start));
		}
		catch (RuntimeException ex) {
			log.warn("MCP {} 호출 실패: {}", tool, ex.getMessage());
			return new ToolCall(tool, args, false, "[MCP_UNAVAILABLE] 도구 서버에 연결하지 못했어요.", millisSince(start));
		}
	}

	private synchronized McpSyncClient client() {
		if (client == null) {
			// local.server.port는 서버가 뜬 뒤에 생긴다. --server.port로 바꿔 띄워도 자기 포트로 붙는다.
			String port = env.getProperty("local.server.port", env.getProperty("server.port", "8080"));
			HttpRequest.Builder request = HttpRequest.newBuilder();
			if (!token.isBlank()) {
				request.header("Authorization", "Bearer " + token);
			}
			McpSyncClient created = McpClient
					.sync(HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
							.endpoint("/mcp")
							.requestBuilder(request)
							.build())
					.requestTimeout(TOOL_TIMEOUT)
					.clientInfo(Implementation.builder("board-agent", "0.1.0").build())
					.build();
			created.initialize();
			client = created;
		}
		return client;
	}

	@Override
	public synchronized void destroy() {
		if (client != null) {
			client.closeGracefully();
		}
	}

	private static long millisSince(long start) {
		return (System.nanoTime() - start) / 1_000_000;
	}
}
