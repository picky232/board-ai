package com.jungle.board.rag;

import com.jungle.board.rag.PostChunkStore.ChunkHit;
import com.jungle.board.rag.PostChunkStore.KeywordHit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
		return store.search(vector(question), k);
	}

	/**
	 * 벡터 검색과 키워드 검색을 같은 질문 벡터로 각각 k개씩. 합치는 것은 RagAnswerService가 한다.
	 * 키워드 검색은 질문에 영어 용어가 있으면 그 용어만으로 찾는다. 질문 전체로 찾으면 "timer_sleep이 뭐야?"의
	 * "이 뭐야?"가 글에 없어서 유사도가 0.688로 떨어진다(용어만이면 1.0, 2026-12-16 측정).
	 */
	public Both searchBoth(String question, int k) {
		float[] vector = vector(question);
		String terms = terms(question);
		return new Both(store.search(vector, k), store.keywordSearch(vector, terms.isEmpty() ? question : terms, k));
	}

	private static final Pattern TERM = Pattern.compile("[A-Za-z][\\w+#.-]*");

	/** 질문 속 영어 용어(3자 이상)를 띄어 붙인 것. timer_sleep, PCID, N+1, B+Tree, keep-alive 등. 없으면 빈 문자열. */
	static String terms(String question) {
		List<String> found = new ArrayList<>();
		Matcher m = TERM.matcher(question);
		while (m.find()) {
			String term = m.group().replaceAll("[.-]+$", "");
			if (term.length() >= 3) {
				found.add(term);
			}
		}
		return String.join(" ", found);
	}

	private float[] vector(String question) {
		String key = LruCache.normalize(question);
		float[] vector = queryVectors.get(key);
		if (vector == null) {
			vector = embeddings.embedQuery(question);
			queryVectors.put(key, vector);
		}
		return vector;
	}

	public record Both(List<ChunkHit> vector, List<KeywordHit> keyword) {
	}
}
