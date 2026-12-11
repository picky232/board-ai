package board.ai_board.dto;

import java.time.LocalDateTime;

public record CommentResponse(
    String author,
    String body,
    LocalDateTime created_at
) {}
