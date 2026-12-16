package board.ai_board.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import board.ai_board.entity.AgentLog;

public interface AgentLogRepository extends JpaRepository<AgentLog, Long> {
    List<AgentLog> findByRunIdOrderByStepAsc(String runId);
}
