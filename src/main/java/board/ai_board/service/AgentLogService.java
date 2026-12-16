package board.ai_board.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import board.ai_board.entity.AgentLog;
import board.ai_board.repository.AgentLogRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AgentLogService {
    private final AgentLogRepository repository;

    // 다음 단계에서 오류가 나더라도 이미 완료한 단계의 기록은 남긴다.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void save(AgentLog entry) {
        repository.save(entry);
    }
}
