package board.ai_board.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CreatePostRequest(
    Long id,
    String title,
    String body,
    String author,
    List<String> tags,
    @JsonProperty("created_at") LocalDateTime createdAt
) {}
