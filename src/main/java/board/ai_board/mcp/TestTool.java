package board.ai_board.mcp;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

@Component
public class TestTool {
    @McpTool(name = "hello", description = "사용자의 이름을 받아 인사말을 반환합니다. \"안녕하세요, name님!\"이 반환됩니다.")
    public String hello(
            @McpToolParam(description = "인사할 사용자의 이름", required = true) String name) {
        return ToolExecution.run("hello", () -> {
            if (name == null || name.isBlank()) {
                throw new ToolExecution.InputError("이름을 입력하세요.");
            }
            return "안녕하세요, " + name.strip() + "님!";
        });
    }

}
