package board.ai_board.dto;

import java.util.List;

public record AgentResponse(
    String requestType,
    String answer,
    Boolean possibleDuplicate,
    String suggestedTitle,
    List<String> suggestedTag,
    List<ReferencePost> references,
    List<String> usedTools
) {
    public record ReferencePost(
        Long postId,
        String title
    ) {}
}
