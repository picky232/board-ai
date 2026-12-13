package board.ai_board.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import board.ai_board.entity.PostChunkEmbedding;
import board.ai_board.repository.PostChunkEmbeddingRepository;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class PostIndexService {
    private final PostService postService;
    private final OpenAiEmbeddingService embeddingService;
    private final PostChunkEmbeddingRepository repository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public synchronized void indexPost(Long postId) {
        var post = postService.postDetail(postId);
        List<PostChunkEmbedding> rows = new ArrayList<>();

        for (var chunk : PostChunker.chunk(post)) {
            double[] vector = embeddingService.embed(chunk.text());
            String json = objectMapper.writeValueAsString(vector);

            rows.add(new PostChunkEmbedding(
                chunk.postId(), chunk.chunkIndex(), chunk.title(), chunk.text(), json));
        }

        transactionTemplate.executeWithoutResult(status -> {
            repository.deleteChunks(postId);
            repository.saveAll(rows);
        });
    }
}
