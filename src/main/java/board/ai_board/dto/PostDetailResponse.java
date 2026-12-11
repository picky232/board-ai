package board.ai_board.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record PostDetailResponse (
    Long id,
    String title,
    String body,
    String author,
    List<String> tags,
    List<CommentResponse> comments,
    @JsonProperty("created_at") LocalDateTime createdAt
)
{
    public record CommentResponse(
        String author,
        String body,
        @JsonProperty("created_at") LocalDateTime createdAt
    ) {}
}
