package com.jungle.board.rag;

import com.jungle.board.core.post.Comment;
import com.jungle.board.core.post.CommentRepository;
import com.jungle.board.core.post.Post;
import com.jungle.board.core.post.PostRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 글 → 조각 → 임베딩 → post_chunks 저장. 이 흐름이 RAG의 "색인" 단계다.
 */
@Service
public class PostIndexer {

	private final PostRepository posts;
	private final CommentRepository comments;
	private final PostChunkStore store;
	private final GeminiEmbeddingClient embeddings;

	public PostIndexer(PostRepository posts, CommentRepository comments, PostChunkStore store,
			GeminiEmbeddingClient embeddings) {
		this.posts = posts;
		this.comments = comments;
		this.store = store;
		this.embeddings = embeddings;
	}

	/** 색인이 없거나 내용·모델이 바뀐 글만 다시 색인하고, 그 개수를 돌려준다. */
	public int reindexStale() {
		Map<Long, String> indexed = store.hashesByPost();
		// shortcut: 글 전체를 메모리로 읽고 댓글은 글마다 따로 조회한다. 글이 수만 개가 되면 페이지 단위로 읽거나 큐 방식으로 바꾼다.
		List<Post> stale = posts.findAll().stream()
				.filter(post -> !hash(chunksOf(post)).equals(indexed.get(post.getId())))
				.toList();
		index(stale);
		return stale.size();
	}

	/** 여러 글의 조각을 한꺼번에 임베딩해서(API 호출 수를 줄이려고) 글마다 저장한다. */
	public void index(List<Post> targets) {
		List<List<String>> chunksPerPost = targets.stream().map(this::chunksOf).toList();
		List<String> allChunks = chunksPerPost.stream().flatMap(List::stream).toList();
		if (allChunks.isEmpty()) {
			return;
		}
		List<float[]> vectors = embeddings.embedDocuments(allChunks);
		int offset = 0;
		for (int i = 0; i < targets.size(); i++) {
			List<String> chunks = chunksPerPost.get(i);
			store.replace(targets.get(i).getId(), hash(chunks), embeddings.model(), chunks,
					new ArrayList<>(vectors.subList(offset, offset + chunks.size())));
			offset += chunks.size();
		}
	}

	/** 본문 뒤에 댓글을 이어 붙여 자른다. 질문 글의 답이 댓글에 있는 경우가 많아서다. */
	private List<String> chunksOf(Post post) {
		StringBuilder text = new StringBuilder(post.getBody());
		List<Comment> postComments = comments.findByPostIdOrderByCreatedAtAsc(post.getId());
		if (!postComments.isEmpty()) {
			text.append("\n\n[댓글]");
			for (Comment comment : postComments) {
				text.append("\n- ").append(comment.getBody());
			}
		}
		return TextChunker.chunk(post.getTitle(), post.getTags(), text.toString());
	}

	/** 조각 내용 + 모델 이름의 SHA-256. 글이나 자르는 방식이나 모델이 바뀌면 값이 달라진다. */
	private String hash(List<String> chunks) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			digest.update(embeddings.model().getBytes(StandardCharsets.UTF_8));
			for (String chunk : chunks) {
				digest.update((byte) 0);
				digest.update(chunk.getBytes(StandardCharsets.UTF_8));
			}
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}
}
