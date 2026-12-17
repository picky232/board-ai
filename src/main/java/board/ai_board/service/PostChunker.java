package board.ai_board.service;

import java.util.ArrayList;
import java.util.List;

import board.ai_board.dto.PostDetailResponse;

public class PostChunker {
    public record PostChunk(Long postId, int chunkIndex, String title, String text) {}

    public static List<PostChunk> chunk(PostDetailResponse post) {
        List<PostChunk> chunks = new ArrayList<>();
        appendChunks(chunks, post, "태그: " + String.join(", ", post.tags()) + "\n본문: " + post.body());
        for (var comment : post.comments()) {
            appendChunks(chunks, post, "댓글: " + comment.body());
        }
        return chunks;
    }

    private static void appendChunks(List<PostChunk> chunks, PostDetailResponse post, String content) {
        String heading = "제목: " + post.title() + "\n";
        int chunkSize = 800;
        int[] characters = content.codePoints().toArray();

        for (int start = 0; start < characters.length; start += chunkSize) {
            int length = Math.min(chunkSize, characters.length - start);
            String part = new String(characters, start, length);

            chunks.add(new PostChunk(post.id(), chunks.size(), post.title(), heading + part));
        }
    }
}
