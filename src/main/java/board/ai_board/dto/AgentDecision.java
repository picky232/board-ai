package board.ai_board.dto;

import java.util.Map;

public record AgentDecision(
    boolean finalAnswer,
    String answer,
    String toolName,
    Map <String, Object> arguments,
    String callId
) {}
