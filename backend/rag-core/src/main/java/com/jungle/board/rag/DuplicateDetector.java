package com.jungle.board.rag;

import com.jungle.board.rag.PostChunkStore.ChunkHit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 작성 중인 글과 뜻이 비슷한 기존 글을 찾는다. 초안을 색인할 때와 같은 방식(조각, RETRIEVAL_DOCUMENT)으로 임베딩해서
 * 글끼리 비교한다. 짧은 질문용 검색(RETRIEVAL_QUERY)과 거리 분포가 달라서 기준값을 따로 둔다.
 */
@Service
public class DuplicateDetector {

	private static final int MAX_CHUNKS = 10;
	private static final int MAX_CANDIDATES = 5;

	public enum Level {
		DUPLICATE, SIMILAR
	}

	public enum Verdict {
		DUPLICATE_SUSPECTED, SIMILAR_EXISTS, NO_SIMILAR
	}

	public record Candidate(long postId, String title, double distance, Level level, String snippet) {
	}

	public record Result(Verdict verdict, List<Candidate> candidates) {
	}

	private final GeminiEmbeddingClient embeddings;
	private final PostChunkStore store;
	private final double duplicateDistance;
	private final double similarDistance;

	public DuplicateDetector(GeminiEmbeddingClient embeddings, PostChunkStore store,
			@Value("${app.rag.duplicate-distance}") double duplicateDistance,
			@Value("${app.rag.similar-distance}") double similarDistance) {
		this.embeddings = embeddings;
		this.store = store;
		this.duplicateDistance = duplicateDistance;
		this.similarDistance = similarDistance;
	}

	public Result detect(String title, String body) {
		// shortcut: 앞 10조각(약 4000자)만 비교한다. 초안이 더 길어 뒷부분만 겹치는 글은 놓친다.
		List<String> chunks = TextChunker.chunk(title, List.of(), body).stream().limit(MAX_CHUNKS).toList();
		Map<Long, ChunkHit> best = new HashMap<>();
		for (float[] vector : embeddings.embedDocuments(chunks)) {
			for (ChunkHit hit : store.search(vector, 10)) {
				best.merge(hit.postId(), hit, (a, b) -> a.distance() <= b.distance() ? a : b);
			}
		}
		List<Candidate> candidates = best.values().stream()
				.filter(hit -> hit.distance() <= similarDistance)
				.sorted(Comparator.comparingDouble(ChunkHit::distance))
				.limit(MAX_CANDIDATES)
				.map(hit -> new Candidate(hit.postId(), hit.title(), round(hit.distance()),
						hit.distance() <= duplicateDistance ? Level.DUPLICATE : Level.SIMILAR, snippet(hit.content())))
				.toList();
		Verdict verdict = candidates.isEmpty() ? Verdict.NO_SIMILAR
				: candidates.get(0).level() == Level.DUPLICATE ? Verdict.DUPLICATE_SUSPECTED : Verdict.SIMILAR_EXISTS;
		return new Result(verdict, candidates);
	}

	/** 조각 앞의 "제목/태그" 머리말을 떼고 앞 150자. */
	private static String snippet(String chunk) {
		int start = chunk.indexOf("\n\n");
		String text = start < 0 ? chunk : chunk.substring(start + 2);
		return text.length() > 150 ? text.substring(0, 150) + "…" : text;
	}

	private static double round(double distance) {
		return Math.round(distance * 1000) / 1000.0;
	}
}
