package board.ai_board.entity;

import java.time.LocalDateTime;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "agent_logs", uniqueConstraints = @UniqueConstraint(columnNames = {"run_id", "step"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AgentLog {
    public enum Status { SUCCESS, FAILED, BLOCKED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, length = 36)
    private String runId;

    @Column(nullable = false)
    private int step;

    @Column(name = "tool_name", nullable = false)
    private String toolName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public AgentLog(String runId, int step, String toolName, Status status, String errorMessage, long durationMs) {
        this.runId = runId;
        this.step = step;
        this.toolName = toolName;
        this.status = status;
        this.errorMessage = errorMessage;
        this.durationMs = durationMs;
        this.createdAt = LocalDateTime.now();
    }
}
