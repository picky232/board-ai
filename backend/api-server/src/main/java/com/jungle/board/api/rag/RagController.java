package com.jungle.board.api.rag;

import com.jungle.board.rag.GeminiUnavailableException;
import com.jungle.board.rag.PostChunkStore.ChunkHit;
import com.jungle.board.rag.PostSummaryService;
import com.jungle.board.rag.PostSummaryService.Summary;
import com.jungle.board.rag.RagAnswerService;
import com.jungle.board.rag.RagAnswerService.Answer;
import com.jungle.board.rag.RagAnswerService.Source;
import com.jungle.board.rag.RagSearchService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * AI 도우미 API.
 * POST /api/rag/ask : 기본은 JSON 한 번에. Accept: text/event-stream이면 sources → delta… → done 순서로 흘려 보낸다.
 */
@RestController
@RequestMapping("/api/rag")
public class RagController {

	private static final Logger log = LoggerFactory.getLogger(RagController.class);

	public record AskRequest(@NotBlank @Size(max = 500) String question) {
	}

	private final RagSearchService ragSearch;
	private final RagAnswerService answers;
	private final PostSummaryService summaries;
	// 스트리밍 답변은 Gemini를 기다리는 동안 스레드를 붙잡고 있으므로 가벼운 가상 스레드에서 돌린다.
	private final ExecutorService streams = Executors.newVirtualThreadPerTaskExecutor();

	public RagController(RagSearchService ragSearch, RagAnswerService answers, PostSummaryService summaries) {
		this.ragSearch = ragSearch;
		this.answers = answers;
		this.summaries = summaries;
	}

	/** GET /api/rag/search?q=질문&k=5 → 질문과 가까운 글 조각 (검색 품질 확인용) */
	@GetMapping("/search")
	public List<ChunkHit> search(@RequestParam @NotBlank @Size(max = 500) String q,
			@RequestParam(defaultValue = "5") @Min(1) @Max(20) int k) {
		return ragSearch.search(q.strip(), k);
	}

	@PostMapping(path = "/ask", produces = MediaType.APPLICATION_JSON_VALUE)
	public Answer ask(@Valid @RequestBody AskRequest request) {
		return answers.ask(request.question().strip(), RagAnswerService.Listener.NONE);
	}

	@PostMapping(path = "/ask", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public SseEmitter askStream(@Valid @RequestBody AskRequest request) {
		SseEmitter emitter = new SseEmitter(60_000L);
		streams.execute(() -> {
			try {
				Answer answer = answers.ask(request.question().strip(), new RagAnswerService.Listener() {
					@Override
					public void onSources(List<Source> sources) {
						send(emitter, "sources", sources);
					}

					@Override
					public void onDelta(String text) {
						send(emitter, "delta", Map.of("text", text));
					}
				});
				send(emitter, "done", answer);
				emitter.complete();
			}
			catch (GeminiUnavailableException ex) {
				// 응답이 이미 시작돼서 503 상태 코드를 보낼 수 없다. 오류도 이벤트로 알린다.
				log.warn("Gemini 사용 불가(스트리밍): {}", ex.getMessage());
				send(emitter, "error", Map.of("detail", "AI 기능을 잠시 사용할 수 없어요. 잠시 후 다시 시도해 주세요."));
				emitter.complete();
			}
			catch (UncheckedIOException ex) {
				emitter.completeWithError(ex); // 사용자가 창을 닫아 연결이 끊긴 경우
			}
			catch (RuntimeException ex) {
				// DB 오류 등. 알리지 않으면 화면이 60초(타임아웃) 동안 "찾는 중"에 멈춘다.
				log.error("답변 스트리밍 실패", ex);
				try {
					send(emitter, "error", Map.of("detail", "답변 중 문제가 생겼어요. 잠시 후 다시 시도해 주세요."));
					emitter.complete();
				}
				catch (UncheckedIOException closed) {
					emitter.completeWithError(ex);
				}
			}
		});
		return emitter;
	}

	/** 위젯 아래 추천 질문 칩. 서버 시작 때 미리 답해 둔 질문들이다. */
	@GetMapping("/suggestions")
	public List<String> suggestions() {
		return answers.suggestions();
	}

	/** GET /api/rag/summary/12 → 12번 글 AI 요약. 없는 글이면 404. */
	@GetMapping("/summary/{postId}")
	public Summary summary(@PathVariable long postId) {
		return summaries.summarize(postId);
	}

	private static void send(SseEmitter emitter, String event, Object data) {
		try {
			emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}
}
