package com.jungle.board.mcp;

import io.modelcontextprotocol.server.McpServer;
import org.springframework.ai.mcp.customizer.McpServerCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class McpServerConfig {

	/**
	 * SDK의 입력 스키마 검사를 끈다. SDK가 먼저 막으면 우리 도구 메서드까지 오지 않아서 호출 로그에 안 남고
	 * 오류도 "[INVALID_INPUT] ..." 형식이 아니게 된다. 빠진 값·범위는 도구가 직접 검사한다.
	 */
	@Bean
	McpServerCustomizer<McpServer.StatelessSyncSpecification> validateInputsInTools() {
		return spec -> spec.validateToolInputs(false);
	}
}
