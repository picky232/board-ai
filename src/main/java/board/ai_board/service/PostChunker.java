package board.ai_board.service;

import java.util.ArrayList;
import java.util.List;

import board.ai_board.dto.PostDetailResponse;

public class PostChunker {
    public record PostChunk(Long postId, int chunkIndex, String title, String text) {}

    public static List<PostChunk> chunk(PostDetailResponse post) {
        String heading = "제목: " + post.title() + "\n";
        StringBuilder content = new StringBuilder()
            .append("태그: ").append(String.join(", ", post.tags()))
            .append("\n본문: ").append(post.body());

        for (var comment : post.comments()) {
            content.append("\n댓글: ").append(comment.body());
        }

        int chunkSize = 800;
        int[] characters = content.toString().codePoints().toArray();
        List<PostChunk> chunks = new ArrayList<>();

        for (int start = 0; start < characters.length; start += chunkSize) {
            int length = Math.min(chunkSize, characters.length - start);
            String part = new String(characters, start, length);

            chunks.add(new PostChunk(post.id(), chunks.size(), post.title(), heading + part));
        }

        return chunks;
    }
}
