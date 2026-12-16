package board.ai_board.agent;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import lombok.extern.slf4j.Slf4j;

@Component
@Slf4j
public class AgentToolExecutor {
    private McpSyncClient createClient() {
        var transport = HttpClientStreamableHttpTransport
                .builder("http://localhost:8080")
                .endpoint("/mcp")
                .build();

        return McpClient.sync(transport)
                .requestTimeout(Duration.ofSeconds(60))
                .build();
    }

    public List<McpSchema.Tool> listTools() {
        try (McpSyncClient client = createClient()) {
            // MCP 서버와 초기 연결을 설정하고 지원하는 기능과 프로토콜 정보를 교환
            client.initialize();

            // MCP 서버에 연결되어있는 Tool 목록을 가져옴
            List<McpSchema.Tool> tools = client.listTools().tools();

            for (var tool : tools) {
                log.info("[Agent] 사용 가능한 Tool: {}", tool.name());
            }
            return tools;
        }
    }

    public McpSchema.CallToolResult execute(String toolName, Map<String, Object> arguments) {
        try (McpSyncClient client = createClient()) {
            client.initialize();

            log.info("[Agent] Tool 호출 : {}", toolName);

            McpSchema.CallToolRequest request = McpSchema.CallToolRequest.builder(toolName)
                    .arguments(arguments)
                    .build();

            McpSchema.CallToolResult result = client.callTool(request);

            if (Boolean.TRUE.equals(result.isError())) {
                log.warn("[Agent] Tool 실행 실패: {}", toolName);
            } else {
                log.info("[Agent] Tool 실행 성공: {}", toolName);
            }

            return result;
        }
    }
}
