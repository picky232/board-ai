package com.jungle.board.rag;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * post_chunks 테이블 담당. vector 타입은 JPA 엔티티로 다루기 번거로워서 SQL을 직접 쓴다.
 */
@Repository
public class PostChunkStore {

	private final JdbcClient jdbc;

	public PostChunkStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** 색인된 글마다 저장된 해시. 원본 글과 비교해서 다시 색인할 글을 고른다. */
	public Map<Long, String> hashesByPost() {
		return jdbc.sql("SELECT DISTINCT post_id, content_hash FROM post_chunks")
				.query((rs, rowNum) -> Map.entry(rs.getLong("post_id"), rs.getString("content_hash")))
				.list()
				.stream()
				.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

	/** 글 하나의 조각을 통째로 바꾼다. 지우고 넣는 사이에 실패하면 전부 취소된다. */
	@Transactional
	public void replace(long postId, String contentHash, String model, List<String> contents,
			List<float[]> embeddings) {
		jdbc.sql("DELETE FROM post_chunks WHERE post_id = ?").param(postId).update();
		for (int i = 0; i < contents.size(); i++) {
			jdbc.sql("""
					INSERT INTO post_chunks (post_id, chunk_index, content, content_hash, embedding, embedding_model)
					VALUES (?, ?, ?, ?, ?::vector, ?)
					""")
					.params(postId, i, contents.get(i), contentHash, toVectorLiteral(embeddings.get(i)), model)
					.update();
		}
	}

	/**
	 * 질문 벡터와 코사인 거리가 가장 가까운 조각 k개. 거리는 0(같은 뜻)~2(반대 뜻).
	 * 가까운 k개를 post_chunks 안에서 먼저 뽑고 제목을 붙인다. 조인을 먼저 하면 HNSW 인덱스를 못 타고 전부 비교한다(2026-12-14 EXPLAIN 확인).
	 */
	public List<ChunkHit> search(float[] queryVector, int k) {
		return jdbc.sql("""
				SELECT c.post_id, p.title, c.chunk_index, c.content, c.distance
				FROM (SELECT post_id, chunk_index, content, embedding <=> ?::vector AS distance
				      FROM post_chunks
				      ORDER BY distance
				      LIMIT ?) c
				JOIN posts p ON p.id = c.post_id
				ORDER BY c.distance
				""")
				.params(toVectorLiteral(queryVector), k)
				.query(ChunkHit.class)
				.list();
	}

	/** float[] → pgvector가 읽는 문자열 "[0.1, 0.2, ...]" */
	private static String toVectorLiteral(float[] vector) {
		return Arrays.toString(vector);
	}

	public record ChunkHit(long postId, String title, int chunkIndex, String content, double distance) {
	}
}
