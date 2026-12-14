package com.jungle.board.rag;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Gemini 임베딩 API를 HTTP로 직접 부른다. 텍스트 → 숫자 1536개짜리 벡터.
 * 글을 저장할 때는 RETRIEVAL_DOCUMENT, 질문을 검색할 때는 RETRIEVAL_QUERY로 부른다.
 */
@Component
public class GeminiEmbeddingClient {

	/** post_chunks.embedding 컬럼의 vector(1536)과 같아야 한다. */
	public static final int DIMENSIONS = 1536;
	/** batchEmbedContents 한 번에 보낼 수 있는 최대 개수 */
	private static final int MAX_BATCH = 100;

	private final RestClient http;
	private final String apiKey;
	private final String model;

	public GeminiEmbeddingClient(@Value("${app.gemini.api-key:}") String apiKey,
			@Value("${app.gemini.embedding-model:gemini-embedding-001}") String model) {
		// JDK HttpClient: 연결을 재사용해서(keep-alive, HTTP/2) 질문마다 TLS 연결(약 0.1초)을 새로 맺지 않는다.
		// shortcut: 색인(큰 묶음)과 질문 검색이 같은 30초 타임아웃을 쓴다. 질문만 짧게 끊어야 하면 클라이언트를 나눈다.
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
		factory.setReadTimeout(Duration.ofSeconds(30));
		this.http = RestClient.builder()
				.baseUrl("https://generativelanguage.googleapis.com/v1beta")
				.requestFactory(factory)
				.build();
		this.apiKey = apiKey;
		this.model = model;
	}

	public boolean isConfigured() {
		return !apiKey.isBlank();
	}

	public String model() {
		return model;
	}

	public List<float[]> embedDocuments(List<String> texts) {
		return embed(texts, "RETRIEVAL_DOCUMENT");
	}

	public float[] embedQuery(String text) {
		return embed(List.of(text), "RETRIEVAL_QUERY").get(0);
	}

	private List<float[]> embed(List<String> texts, String taskType) {
		if (!isConfigured()) {
			throw new GeminiUnavailableException("GEMINI_API_KEY가 설정되지 않았습니다.", null);
		}
		List<float[]> vectors = new ArrayList<>();
		for (int from = 0; from < texts.size(); from += MAX_BATCH) {
			List<String> batch = texts.subList(from, Math.min(from + MAX_BATCH, texts.size()));
			vectors.addAll(callBatch(batch, taskType));
		}
		return vectors;
	}

	private List<float[]> callBatch(List<String> texts, String taskType) {
		// taskType, outputDimensionality는 요청 최상위에 둔다. (embedContentConfig 안에 넣으면 무시되고 3072차원이 온다: 2026-12-11 직접 확인)
		List<EmbedRequest> requests = texts.stream()
				.map(text -> new EmbedRequest("models/" + model, new Content(List.of(new Part(text))), taskType,
						DIMENSIONS))
				.toList();
		BatchResponse response;
		try {
			response = http.post()
					.uri("/models/{model}:batchEmbedContents", model)
					.header("x-goog-api-key", apiKey)
					.body(new BatchRequest(requests))
					.retrieve()
					.body(BatchResponse.class);
		}
		catch (RestClientException ex) {
			throw new GeminiUnavailableException("Gemini 임베딩 호출에 실패했습니다: " + ex.getMessage(), ex);
		}
		if (response == null || response.embeddings() == null || response.embeddings().size() != texts.size()) {
			throw new GeminiUnavailableException("Gemini 임베딩 응답 개수가 요청과 다릅니다.", null);
		}
		List<float[]> vectors = response.embeddings().stream().map(Embedding::values).toList();
		for (float[] vector : vectors) {
			if (vector.length != DIMENSIONS) {
				throw new GeminiUnavailableException("임베딩 차원이 " + vector.length + "입니다. " + DIMENSIONS + "이어야 합니다.", null);
			}
		}
		return vectors;
	}

	// Gemini 요청·응답 JSON 모양
	record BatchRequest(List<EmbedRequest> requests) {
	}

	record EmbedRequest(String model, Content content, String taskType, int outputDimensionality) {
	}

	record Content(List<Part> parts) {
	}

	record Part(String text) {
	}

	record BatchResponse(List<Embedding> embeddings) {
	}

	record Embedding(float[] values) {
	}
}
