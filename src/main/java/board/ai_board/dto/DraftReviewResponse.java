package board.ai_board.dto;

import java.util.List;

public record DraftReviewResponse(String answer, Boolean possibleDuplicate, String suggestedTitle,
        List<String> suggestedTag, List<Reference> references, List<String> usedTools) {
    public record Reference(Long postId, String title, double score) {}
}
