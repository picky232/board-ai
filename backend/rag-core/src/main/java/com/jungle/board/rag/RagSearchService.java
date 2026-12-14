package com.jungle.board.rag;

import com.jungle.board.rag.PostChunkStore.ChunkHit;
import java.util.List;
import org.springframework.stereotype.Service;

/** 질문 → 질문 벡터 → 가까운 조각 k개. RAG의 "검색(Retrieval)" 단계. */
@Service
public class RagSearchService {

	private final GeminiEmbeddingClient embeddings;
	private final PostChunkStore store;
	// 질문 벡터는 글이 바뀌어도 그대로라 비울 필요가 없다. 같은 질문이면 Gemini 왕복(약 0.38초)을 건너뛴다.
	private final LruCache<String, float[]> queryVectors = new LruCache<>(500);

	public RagSearchService(GeminiEmbeddingClient embeddings, PostChunkStore store) {
		this.embeddings = embeddings;
		this.store = store;
	}

	public List<ChunkHit> search(String question, int k) {
		String key = LruCache.normalize(question);
		float[] vector = queryVectors.get(key);
		if (vector == null) {
			vector = embeddings.embedQuery(question);
			queryVectors.put(key, vector);
		}
		return store.search(vector, k);
	}
}
