package board.ai_board.controller;

import java.util.UUID;

import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import board.ai_board.dto.AgentRequest;
import board.ai_board.dto.DraftReviewResponse;
import board.ai_board.service.DraftReviewService;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class DraftReviewController {
    private final DraftReviewService reviews;

    @PostMapping("/api/agent/review")
    public DraftReviewResponse review(@RequestBody AgentRequest draft,
            @RequestHeader(value = "X-Run-Id", required = false) UUID runId) {
        if (draft.body() == null || draft.body().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "본문을 입력하세요.");
        }
        return runId == null ? reviews.review(draft) : reviews.review(draft, runId);
    }
}
