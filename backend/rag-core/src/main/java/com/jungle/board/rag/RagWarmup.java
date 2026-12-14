package com.jungle.board.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 서버가 뜬 뒤 색인(@Order(0))이 끝나면 미리 만들어 둔다: (1) 추천 질문의 답 (2) 요약이 없는 글의 AI 요약.
 * 추천 질문을 묻는 과정에서 Gemini 연결도 미리 열려서(TLS 약 0.1초) 첫 사용자가 덜 기다린다.
 * 무료 한도(분당 약 15회로 보고됨)를 넘지 않게 호출 사이를 6초씩 띄우고, 별도 스레드(@Async)에서 돌려 서버 시작을 막지 않는다.
 * 하나라도 실패하면(한도 초과 등) 그만두고, 남은 것은 사용자가 누를 때 만든다. 요약은 DB에 남아서 다음 시작 때는 바뀐 글만 만든다.
 */
@Component
public class RagWarmup {

	private static final Logger log = LoggerFactory.getLogger(RagWarmup.class);
	/** 2026-12-14 실측: 간격 없이 40초에 20번 부르자 HTTP 429. 6초 간격 = 분당 10회로 사용자 몫을 남긴다. */
	private static final long PAUSE_MS = 6_000;

	private final RagAnswerService answers;
	private final PostSummaryService summaries;
	private final GeminiChatClient chat;
	private final boolean enabled;

	public RagWarmup(RagAnswerService answers, PostSummaryService summaries, GeminiChatClient chat,
			@Value("${app.rag.warmup-on-startup:false}") boolean enabled) {
		this.answers = answers;
		this.summaries = summaries;
		this.chat = chat;
		this.enabled = enabled;
	}

	@Async
	@Order(1)
	@EventListener(ApplicationReadyEvent.class)
	public void warmUp() throws InterruptedException {
		if (!enabled || !chat.isConfigured()) {
			return;
		}
		try {
			for (String question : answers.suggestions()) {
				answers.ask(question, RagAnswerService.Listener.NONE);
				Thread.sleep(PAUSE_MS);
			}
			int made = 0;
			for (long postId : summaries.staleIds()) {
				summaries.summarize(postId);
				made++;
				Thread.sleep(PAUSE_MS);
			}
			log.info("워밍업 완료: 추천 질문 {}개 답변, 요약 {}개 생성", answers.suggestions().size(), made);
		}
		catch (GeminiUnavailableException ex) {
			log.warn("워밍업 중단, 남은 것은 요청 때 만듭니다: {}", ex.getMessage());
		}
	}
}
