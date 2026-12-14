package com.jungle.board.rag;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gemini 답변 생성 API를 스트리밍(SSE)으로 부른다. 글자가 생기는 대로 onDelta로 넘겨서 첫 글자가 빨리 보이게 한다.
 * 모델·thinking 설정은 2026-12-13 실측으로 골랐다: 3.1-flash-lite + thinking minimal이 첫 글자
 * 0.34~0.42초로 가장 안정적.
 */
@Component
public class GeminiChatClient {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final RestClient http;
	private final String apiKey;
	private final String model;

	/* 설정값 읽어오기 @Value */
	public GeminiChatClient(@Value("${app.gemini.api-key:}") String apiKey,
			@Value("${app.gemini.chat-model:gemini-3.1-flash-lite}") String model) {
		// JDK HttpClient: 연결을 재사용해서(keep-alive, HTTP/2) 매번 TLS 연결(약 0.1초)을 새로 맺지 않는다.
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
		/* 연결은 됬는데 응답데이터 20초 넘게 안오면 끊어버림 */
		factory.setReadTimeout(Duration.ofSeconds(20));
		/* Spring에서 외부 HTTP API를 호출할때 쓰는 클라이언트 RestClient */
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

	/** 답변 전체를 돌려주고, 만드는 도중에는 조각마다 onDelta를 부른다. */
	public String stream(String systemPrompt, String userPrompt, int maxOutputTokens, Consumer<String> onDelta) {
		if (!isConfigured()) {
			throw new GeminiUnavailableException("GEMINI_API_KEY가 설정되지 않았습니다.", null);
		}
		Map<String, Object> body = Map.of(
				"systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
				"contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userPrompt)))),
				"generationConfig", Map.of("maxOutputTokens", maxOutputTokens, "temperature", 0.2,
						"thinkingConfig", Map.of("thinkingLevel", "minimal")));
		try {
			return http.post()
					.uri("/models/{model}:streamGenerateContent?alt=sse", model)
					.header("x-goog-api-key", apiKey)
					.body(body)
					.exchange((request, response) -> {
						if (response.getStatusCode().isError()) {
							throw new GeminiUnavailableException(
									"Gemini 생성 호출 실패: HTTP " + response.getStatusCode().value(), null);
						}
						return readSse(
								new BufferedReader(new InputStreamReader(response.getBody(), StandardCharsets.UTF_8)),
								onDelta);
					});
		} catch (RestClientException ex) {
			throw new GeminiUnavailableException("Gemini 생성 호출에 실패했습니다: " + ex.getMessage(), ex);
		}
	}

	/**
	 * "data: {json}" 줄마다 글자 조각을 꺼낸다. 마지막 조각의 finishReason이 STOP이 아니면 잘린 답이라 실패로 본다.
	 */
	private static String readSse(BufferedReader reader, Consumer<String> onDelta) throws java.io.IOException {
		StringBuilder full = new StringBuilder();
		String finishReason = null;
		String line;
		while ((line = reader.readLine()) != null) {
			if (!line.startsWith("data:")) {
				continue;
			}
			JsonNode candidate = JSON.readTree(line.substring(5)).path("candidates").path(0);
			for (JsonNode part : candidate.path("content").path("parts")) {
				String text = part.path("text").asString("");
				if (!text.isEmpty() && !part.path("thought").asBoolean(false)) {
					full.append(text);
					onDelta.accept(text);
				}
			}
			if (candidate.hasNonNull("finishReason")) {
				finishReason = candidate.get("finishReason").asString();
			}
		}
		if (!"STOP".equals(finishReason)) {
			throw new GeminiUnavailableException("Gemini 답변이 끝까지 오지 않았습니다: finishReason=" + finishReason, null);
		}
		return full.toString();
	}
}
