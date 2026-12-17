package board.ai_board.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import board.ai_board.dto.PostDetailResponse;
import board.ai_board.dto.PostDetailResponse.CommentResponse;

class PostChunkerTest {
    @Test
    void separatesEachCommentAndRepeatsTitle() {
        var post = new PostDetailResponse(7L, "질문", "내용", "학생", List.of("OS", "CPU"),
                List.of(new CommentResponse("가", "첫 답", null),
                        new CommentResponse("나", "둘째 답", null)), null);

        assertEquals(List.of(
                new PostChunker.PostChunk(7L, 0, "질문", "제목: 질문\n태그: OS, CPU\n본문: 내용"),
                new PostChunker.PostChunk(7L, 1, "질문", "제목: 질문\n댓글: 첫 답"),
                new PostChunker.PostChunk(7L, 2, "질문", "제목: 질문\n댓글: 둘째 답")),
                PostChunker.chunk(post));
    }

    @Test
    void splitsLongBodyAndCommentIndependentlyByCodePoint() {
        String body = "가".repeat(790) + "😀";
        String comment = "나".repeat(795) + "😀";
        var post = new PostDetailResponse(7L, "질문", body + "끝", "학생", List.of(),
                List.of(new CommentResponse("가", comment + "답", null)), null);

        var chunks = PostChunker.chunk(post);
        assertEquals(List.of("제목: 질문\n태그: \n본문: " + body, "제목: 질문\n끝",
                "제목: 질문\n댓글: " + comment, "제목: 질문\n답"),
                chunks.stream().map(PostChunker.PostChunk::text).toList());
    }
}
