package board.ai_board.controller;

import java.util.UUID;

import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import board.ai_board.dto.AgentRequest;
import board.ai_board.dto.AgentResponse;
import board.ai_board.service.AgentService;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/agent")
@RequiredArgsConstructor
public class AgentController {
    private final AgentService agentService;

    @PostMapping("/run")
    public AgentResponse run(@RequestBody AgentRequest request,
            @RequestHeader(value = "X-Run-Id", required = false) UUID runId) {
        // 빈 요청은 MCP나 LLM을 호출하기 전에 거절한다.
        if (request.message() == null || request.message().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "요청 내용을 입력하세요.");
        }
        return runId == null ? agentService.run(request) : agentService.run(request, runId);
    }
}
