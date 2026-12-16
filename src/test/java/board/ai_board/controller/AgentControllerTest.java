package board.ai_board.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import board.ai_board.dto.AgentRequest;
import board.ai_board.dto.AgentResponse;
import board.ai_board.service.AgentService;

class AgentControllerTest {
    private final AgentService service = mock(AgentService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new AgentController(service)).build();

    @Test
    void returnsSummaryAndToolHistory() throws Exception {
        when(service.run(new AgentRequest("댓글 요약", 13L, null, null)))
                .thenReturn(new AgentResponse("THREAD_SUMMARY", "문맥 교환 비용", null, null,
                        List.of(), List.of(), List.of("summarize_thread")));

        mvc.perform(post("/api/agent/run").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"댓글 요약","postId":13}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("문맥 교환 비용"))
                .andExpect(jsonPath("$.usedTools[0]").value("summarize_thread"));
    }

    @Test
    void rejectsMissingOrBlankMessageBeforeRunningAgent() throws Exception {
        for (String body : List.of("{}", "{\"message\":\"  \"}")) {
            mvc.perform(post("/api/agent/run").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }
}
