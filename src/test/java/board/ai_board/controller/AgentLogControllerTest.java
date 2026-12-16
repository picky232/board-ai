package board.ai_board.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import board.ai_board.entity.AgentLog;
import board.ai_board.repository.AgentLogRepository;

class AgentLogControllerTest {
    @Test
    void returnsStepsForOneRunWithoutInternalErrors() throws Exception {
        var logs = mock(AgentLogRepository.class);
        String id = UUID.randomUUID().toString();
        when(logs.findByRunIdOrderByStepAsc(id)).thenReturn(List.of(
                new AgentLog(id, 1, "search_posts", AgentLog.Status.SUCCESS, null, 31),
                new AgentLog(id, 2, "get_post", AgentLog.Status.FAILED, "internal", 4)));
        var mvc = MockMvcBuilders.standaloneSetup(new AgentLogController(logs)).build();
        mvc.perform(get("/api/agent/runs/{id}/steps", id))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].toolName").value("search_posts"))
                .andExpect(jsonPath("$[0].durationMs").value(31))
                .andExpect(jsonPath("$[1].status").value("FAILED"))
                .andExpect(jsonPath("$[1].errorMessage").doesNotExist());
        mvc.perform(get("/api/agent/runs/{id}/steps", UUID.randomUUID()))
                .andExpect(jsonPath("$").isEmpty());
    }
}
