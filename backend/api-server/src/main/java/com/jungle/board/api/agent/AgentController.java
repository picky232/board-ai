package com.jungle.board.api.agent;

import com.jungle.board.agent.AgentService;
import com.jungle.board.agent.AgentService.Result;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * POST /api/agent/run
 * {"title": "...", "body": "..."} → 작성 점검(중복 판정, 비슷한 글, 제목 개선안, 태그 추천)
 * {"message": "..."} → 요청을 분류하고 MCP 도구를 골라 쓰는 에이전트 루프
 * 한 번에 JSON으로 답한다. reasoning 모델이 느릴 때는 1분 넘게 걸릴 수 있다.
 */
@RestController
@RequestMapping("/api/agent")
public class AgentController {

	public record RunRequest(@Size(max = 500) String message, @Size(max = 200) String title,
			@Size(max = 10000) String body) {
	}

	private final AgentService agent;

	public AgentController(AgentService agent) {
		this.agent = agent;
	}

	@PostMapping("/run")
	public Result run(@Valid @RequestBody RunRequest request) {
		boolean hasTitle = StringUtils.hasText(request.title());
		boolean hasBody = StringUtils.hasText(request.body());
		if (hasTitle || hasBody) {
			if (!(hasTitle && hasBody)) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "점검하려면 제목과 본문을 모두 입력해 주세요.");
			}
			return agent.run(null, request.title().strip(), request.body().strip());
		}
		if (!StringUtils.hasText(request.message())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "요청 내용을 입력해 주세요.");
		}
		return agent.run(request.message().strip(), null, null);
	}
}
