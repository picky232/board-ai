package board.ai_board.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import board.ai_board.entity.AgentLog;
import board.ai_board.entity.AgentLog.Status;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.response.MockRestResponseCreators;
import org.springframework.web.client.RestClient;

import board.ai_board.agent.AgentToolExecutor;
import board.ai_board.dto.AgentRequest;
import io.modelcontextprotocol.spec.McpSchema;
import tools.jackson.databind.ObjectMapper;

class AgentServiceTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void comparesTwoPostsAndStopsRepeatedRequests(boolean failSecond) {
        var mapper = new ObjectMapper();
        var executor = mock(AgentToolExecutor.class);
        var tool = mock(McpSchema.Tool.class);
        when(tool.name()).thenReturn("get_post");
        when(tool.inputSchema()).thenReturn(Map.of("type", "object"));
        when(executor.listTools()).thenReturn(List.of(tool));
        when(executor.execute(eq("get_post"), anyMap()))
                .thenReturn(new McpSchema.CallToolResult(List.of(), false, null, null))
                .thenReturn(new McpSchema.CallToolResult(List.of(), failSecond, null, null));

        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var logs = mock(AgentLogService.class);
        var service = new AgentService(executor, builder.build(), mapper, logs);
        ReflectionTestUtils.setField(service, "model", "test");
        for (int i = 0; i <= 5; i++) {
            int step = i;
            var call = Map.of("type", "function_call", "name", "get_post",
                    "arguments", "{\"postId\":" + (i == 0 ? 13 : 14) + "}", "call_id", "id" + i);
            var message = Map.of("type", "message", "content", List.of(Map.of(
                    "type", "output_text", "text", """
                    {"requestType":"BOARD_QA","answer":"비교 완료","possibleDuplicate":null,
                     "suggestedTitle":null,"suggestedTag":[],"references":[]}
                    """)));
            String json = mapper.writeValueAsString(Map.of("status", "completed",
                    "output", List.of(i == 5 ? message : call)));
            server.expect(req -> {
                var body = mapper.readTree(((MockClientHttpRequest) req).getBodyAsString());
                assertThat(body.path("tool_choice").asString())
                        .isEqualTo(step == 0 ? "required" : step == 5 ? "none" : "auto");
                var history = body.path("input");
                assertThat(history.size()).isEqualTo(1 + 2 * step);
                if (step > 0) {
                    assertThat(history.get(2 * step).path("call_id").asString()).isEqualTo("id" + (step - 1));
                }
            }).andRespond(MockRestResponseCreators.withSuccess(json, MediaType.APPLICATION_JSON));
        }

        var result = service.run(new AgentRequest("13번과 14번 비교해줘", null, null, null));
        server.verify();
        assertThat(result.answer()).startsWith("비교 완료");
        var entries = ArgumentCaptor.forClass(AgentLog.class);
        verify(logs, times(5)).save(entries.capture());
        var rows = entries.getAllValues();
        assertThat(rows).extracting(AgentLog::getRunId).doesNotContainNull().containsOnly(rows.getFirst().getRunId());
        assertThat(rows).extracting(AgentLog::getStep).containsExactly(1, 2, 3, 4, 5);
        assertThat(rows).extracting(AgentLog::getStatus).containsExactly(Status.SUCCESS,
                failSecond ? Status.FAILED : Status.SUCCESS, Status.BLOCKED, Status.BLOCKED, Status.BLOCKED);
        assertThat(rows.getFirst().getErrorMessage()).isNull();
        assertThat(rows.get(2).getErrorMessage()).contains("동일한 호출");
        if (failSecond) {
            assertThat(rows.get(1).getErrorMessage()).isEqualTo("도구 실행 실패");
            assertThat(result.answer()).contains("도구 실행 실패");
        }
        assertThat(result.usedTools()).containsExactly("get_post", "get_post");
        verify(executor).execute("get_post", Map.of("postId", 13));
        verify(executor).execute("get_post", Map.of("postId", 14));
    }
}
