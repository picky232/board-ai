package com.jungle.board.rag;

import com.jungle.board.core.post.PostChangedEvent;
import com.jungle.board.core.post.PostRepository;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 색인을 "언제" 할지 정한다. (1) 서버가 다 떴을 때 밀린 글 전부 (2) 글이나 댓글이 저장된 직후 그 글 하나.
 * 색인이 실패해도 글 저장은 성공해야 하므로, 여기서는 오류를 로그만 남기고 삼킨다.
 * 두 메서드는 synchronized로 한 번에 하나만 돈다: 같은 글의 색인이 겹치면 늦게 끝난 옛 내용이 덮어쓰거나
 * DELETE+INSERT가 엇갈려 UNIQUE 위반이 난다. 락 안에서 글을 다시 읽으므로 마지막 작업이 최신 내용을 쓴다.
 * shortcut: 서버 한 대 기준의 락이다. 서버를 여러 대로 늘리면 pg_advisory_xact_lock(postId)로 바꾼다.
 */
@Component
public class PostIndexTriggers {

	private static final Logger log = LoggerFactory.getLogger(PostIndexTriggers.class);

	private final PostIndexer indexer;
	private final PostRepository posts;
	private final GeminiEmbeddingClient embeddings;
	private final RagAnswerService answers;
	private final PostSummaryService summaries;
	private final boolean reindexOnStartup;

	public PostIndexTriggers(PostIndexer indexer, PostRepository posts, GeminiEmbeddingClient embeddings,
			RagAnswerService answers, PostSummaryService summaries,
			@Value("${app.rag.reindex-on-startup:false}") boolean reindexOnStartup) {
		this.indexer = indexer;
		this.posts = posts;
		this.embeddings = embeddings;
		this.answers = answers;
		this.summaries = summaries;
		this.reindexOnStartup = reindexOnStartup;
	}

	// ApplicationReadyEvent = seed 입력(ApplicationRunner)까지 끝나고 서버가 준비된 뒤. 워밍업(RagWarmup, @Order(1))보다 먼저.
	@Order(0)
	@EventListener(ApplicationReadyEvent.class)
	public synchronized void reindexOnStartup() {
		if (!reindexOnStartup) {
			return;
		}
		if (!embeddings.isConfigured()) {
			log.warn("GEMINI_API_KEY가 없어서 검색 색인을 건너뜁니다.");
			return;
		}
		try {
			int count = indexer.reindexStale();
			if (count > 0) {
				answers.clearCache();
			}
			log.info("검색 색인: 글 {}개를 새로 색인했습니다.", count);
		}
		catch (RuntimeException ex) { // Gemini 실패뿐 아니라 DB·파싱 예외도 서버 시작을 막지 않게
			log.warn("검색 색인 실패: {}", ex.getMessage());
		}
	}

	// 글 저장 트랜잭션이 커밋된 뒤에(롤백되면 안 불림), 응답과 별개 스레드에서(@Async) 실행
	@Async
	@TransactionalEventListener
	public synchronized void onPostChanged(PostChangedEvent event) {
		if (!embeddings.isConfigured()) {
			return;
		}
		try {
			posts.findById(event.postId()).ifPresent(post -> indexer.index(List.of(post)));
			// 색인이 끝난 뒤에 비운다. 먼저 비우면 그 사이 질문이 옛 색인으로 답을 만들어 다시 캐시에 넣는다.
			answers.clearCache();
			log.info("글 {} 색인 완료", event.postId());
		}
		catch (RuntimeException ex) {
			log.warn("글 {} 색인 실패. app.rag.reindex-on-startup이 켜져 있으면 다음 서버 시작 때 다시 색인합니다: {}",
					event.postId(), ex.getMessage());
		}
		try {
			summaries.summarize(event.postId()); // 상세 화면에서 요약 버튼을 누르기 전에 미리 만들어 둔다
		}
		catch (RuntimeException ex) {
			log.warn("글 {} 요약 실패, 버튼을 누를 때 다시 만듭니다: {}", event.postId(), ex.getMessage());
		}
	}
}
