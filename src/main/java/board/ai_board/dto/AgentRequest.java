package board.ai_board.dto;

public record AgentRequest(
    String message,
    Long postId,
    String title,
    String body
) {}
