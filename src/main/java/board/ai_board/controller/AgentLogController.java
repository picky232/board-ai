package board.ai_board.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import board.ai_board.entity.AgentLog.Status;
import board.ai_board.repository.AgentLogRepository;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class AgentLogController {
    private final AgentLogRepository logs;

    // 요청 본문과 내부 오류 원문은 브라우저에 노출하지 않는다.
    public record Step(int step, String toolName, Status status, long durationMs) {}

    @GetMapping("/api/agent/runs/{runId}/steps")
    public ResponseEntity<List<Step>> steps(@PathVariable("runId") UUID runId) {
        var steps = logs.findByRunIdOrderByStepAsc(runId.toString()).stream()
                .map(log -> new Step(log.getStep(), log.getToolName(), log.getStatus(), log.getDurationMs()))
                .toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(steps);
    }
}
