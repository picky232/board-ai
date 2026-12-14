package board.ai_board.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;

import board.ai_board.repository.PostChunkEmbeddingRepository;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class PostSearchService {

    public record SearchHit(Long postId, String title, String chunkText, double score) {}

    private final OpenAiEmbeddingService embeddingService;
    private final PostChunkEmbeddingRepository repository;
    private final ObjectMapper objectMapper;

    public List<SearchHit> search(String question) {
        var chunks = repository.findAll();
        if (chunks.isEmpty()) {
            return List.of();
        }

        double[] questionVector = embeddingService.embed(question);
        List<SearchHit> hits = new ArrayList<>();

        for (var chunk : chunks) {
            double[] chunkVector = objectMapper.readValue(
                    chunk.getEmbeddingJson(), double[].class);
            double score = VectorSimilarity.cosineSimilarity(
                    questionVector, chunkVector);

            hits.add(new SearchHit(chunk.getPostId(), chunk.getTitle(),
                    chunk.getChunkText(), score));
        }

        hits.sort(Comparator.comparingDouble(SearchHit::score).reversed());
        return hits.stream().limit(3).toList();
    }
}
