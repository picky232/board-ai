package com.jungle.board.rag;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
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

	private static final Logger log = LoggerFactory.getLogger(GeminiChatClient.class);

	private final RestClient http;
	private final String apiKey;
	private final String fastModel;
	private final String reasoningModel;
	private final int perModelPerMinute;
	// Gemini 한도는 모델마다 따로 걸려서 모델별로 센다. RateLimitInterceptor와 같은 1분 고정 창.
	private final Map<String, Integer> calls = new ConcurrentHashMap<>();
	private volatile long minute;

	/* 설정값 읽어오기 @Value */
	public GeminiChatClient(@Value("${app.gemini.api-key:}") String apiKey,
			@Value("${app.gemini.fast-model:gemini-3.1-flash-lite}") String fastModel,
			@Value("${app.gemini.reasoning-model:gemini-3.5-flash}") String reasoningModel,
			@Value("${app.gemini.per-model-per-minute:20}") int perModelPerMinute) {
		// JDK HttpClient: 연결을 재사용해서(keep-alive, HTTP/2) 매번 TLS 연결(약 0.1초)을 새로 맺지 않는다.
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
		/* 연결은 됬는데 응답데이터 30초 넘게 안오면 끊어버림. reasoning 모델이 2026-12-15 실측 13~37초라 20초에서 늘렸다 */
		factory.setReadTimeout(Duration.ofSeconds(30));
		/* Spring에서 외부 HTTP API를 호출할때 쓰는 클라이언트 RestClient */
		this.http = RestClient.builder()
				.baseUrl("https://generativelanguage.googleapis.com/v1beta")
				.requestFactory(factory)
				.build();
		this.apiKey = apiKey;
		this.fastModel = fastModel;
		this.reasoningModel = reasoningModel;
		this.perModelPerMinute = perModelPerMinute;
	}

	public boolean isConfigured() {
		return !apiKey.isBlank();
	}

	/** 답변 전체를 돌려주고, 만드는 도중에는 조각마다 onDelta를 부른다. */
	public String stream(String systemPrompt, String userPrompt, int maxOutputTokens, Consumer<String> onDelta) {
		return generate(fastModel, "minimal", systemPrompt, userPrompt, maxOutputTokens, Map.of(), onDelta);
	}

	/**
	 * 스키마에 맞는 JSON으로 답하게 한다(Gemini 구조화 출력). 모양이 맞아도 값은 부르는 쪽이 다시 검사한다.
	 * reasoning 모델로 부르고, 실패하면(503·타임아웃·한도) fast 모델로 한 번 더 부른다. 사용자는 기다리고 있으니 같은 모델 재시도보다 빠르다.
	 */
	public JsonNode generateJson(String systemPrompt, String userPrompt, int maxOutputTokens, Map<String, Object> schema) {
		try {
			return json(reasoningModel, "low", systemPrompt, userPrompt, maxOutputTokens, schema);
		}
		catch (GeminiUnavailableException ex) {
			if (!isConfigured()) {
				throw ex;
			}
			log.warn("{} 실패, {}로 대체: {}", reasoningModel, fastModel, ex.getMessage());
			return json(fastModel, "low", systemPrompt, userPrompt, maxOutputTokens, schema);
		}
	}

	/** 요청 분류처럼 빨라야 하는 일: fast 모델(thinking minimal)로 한 번만 부른다. 실패하면 부르는 쪽이 대신할 방법을 쓴다. */
	public JsonNode generateJsonFast(String systemPrompt, String userPrompt, int maxOutputTokens,
			Map<String, Object> schema) {
		return json(fastModel, "minimal", systemPrompt, userPrompt, maxOutputTokens, schema);
	}

	private JsonNode json(String model, String thinkingLevel, String systemPrompt, String userPrompt, int maxOutputTokens,
			Map<String, Object> schema) {
		String text = generate(model, thinkingLevel, systemPrompt, userPrompt, maxOutputTokens,
				Map.of("responseMimeType", "application/json", "responseJsonSchema", schema), delta -> {
				});
		try {
			return JSON.readTree(text);
		}
		catch (JacksonException ex) {
			throw new GeminiUnavailableException("Gemini가 JSON이 아닌 답을 줬습니다", ex);
		}
	}

	private String generate(String model, String thinkingLevel, String systemPrompt, String userPrompt, int maxOutputTokens,
			Map<String, Object> extraConfig, Consumer<String> onDelta) {
		if (!isConfigured()) {
			throw new GeminiUnavailableException("GEMINI_API_KEY가 설정되지 않았습니다.", null);
		}
		if (overLimit(model)) {
			throw new GeminiUnavailableException(model + " 분당 호출 한도(" + perModelPerMinute + ")를 넘었습니다.", null);
		}
		Map<String, Object> generationConfig = new HashMap<>(Map.of("maxOutputTokens", maxOutputTokens, "temperature", 0.2,
				"thinkingConfig", Map.of("thinkingLevel", thinkingLevel)));
		generationConfig.putAll(extraConfig);
		Map<String, Object> body = Map.of(
				"systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
				"contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userPrompt)))),
				"generationConfig", generationConfig);
		long start = System.nanoTime();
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
								onDelta, model + " thinking=" + thinkingLevel + " maxOut=" + maxOutputTokens, start);
					});
		} catch (RestClientException ex) {
			throw new GeminiUnavailableException("Gemini 생성 호출에 실패했습니다: " + ex.getMessage(), ex);
		}
	}

	private boolean overLimit(String model) {
		long now = System.currentTimeMillis() / 60_000;
		if (now != minute) {
			minute = now;
			calls.clear();
		}
		return calls.merge(model, 1, Integer::sum) > perModelPerMinute;
	}

	/**
	 * "data: {json}" 줄마다 글자 조각을 꺼낸다. 마지막 조각의 finishReason이 STOP이 아니면 잘린 답이라 실패로 본다.
	 */
	private static String readSse(BufferedReader reader, Consumer<String> onDelta, String label, long start)
			throws java.io.IOException {
		StringBuilder full = new StringBuilder();
		String finishReason = null;
		JsonNode usage = null;
		long firstChunk = -1;
		String line;
		while ((line = reader.readLine()) != null) {
			if (!line.startsWith("data:")) {
				continue;
			}
			if (firstChunk < 0) {
				firstChunk = (System.nanoTime() - start) / 1_000_000;
			}
			JsonNode chunk = JSON.readTree(line.substring(5));
			if (chunk.has("usageMetadata")) {
				usage = chunk.get("usageMetadata");
			}
			JsonNode candidate = chunk.path("candidates").path(0);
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
		// 지연 원인을 가르는 계측: 첫 조각까지(대기·생각) vs 전체(생성까지), 생각 토큰 수.
		log.info("Gemini {} 첫조각={}ms 전체={}ms 토큰 입력={} 생각={} 출력={} finish={}", label, firstChunk,
				(System.nanoTime() - start) / 1_000_000, usage == null ? null : usage.path("promptTokenCount").asInt(),
				usage == null ? null : usage.path("thoughtsTokenCount").asInt(),
				usage == null ? null : usage.path("candidatesTokenCount").asInt(), finishReason);
		if (!"STOP".equals(finishReason)) {
			throw new GeminiUnavailableException("Gemini 답변이 끝까지 오지 않았습니다: finishReason=" + finishReason, null);
		}
		return full.toString();
	}
}
