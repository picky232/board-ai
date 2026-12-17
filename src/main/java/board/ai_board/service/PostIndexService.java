package board.ai_board.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import board.ai_board.entity.PostChunkEmbedding;
import board.ai_board.repository.PostChunkEmbeddingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
@Slf4j
public class PostIndexService implements ApplicationRunner {
    private final PostService postService;
    private final OpenAiEmbeddingService embeddingService;
    private final PostChunkEmbeddingRepository repository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    @Override
    public void run(ApplicationArguments args) {
        List<Long> ids = args.containsOption("reindex-all")
                ? repository.findAllPostIds()
                : repository.findUnindexedPostIds();
        log.info("색인이 필요한 게시글 {}개", ids.size());
        for (Long id : ids) {
            try {
                indexPost(id);
            } catch (ResponseStatusException e) {
                log.warn("게시글 {} 색인 중단. {} 확인 후 서버를 다시 시작하세요.", id, e.getReason());
                return;
            } catch (RestClientException e) {
                log.warn("게시글 {} 색인 중단 ({}). OpenAI 연결을 확인한 뒤 서버를 다시 시작하세요.",
                        id, e.getClass().getSimpleName());
                return;
            }
        }
        log.info("게시글 {}개 색인 완료", ids.size());
    }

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
