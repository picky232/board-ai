package board.ai_board.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Configuration(proxyBeanMethods = false)
public class OpenAiConfig {
    @Bean
    RestClient openAiClient(@Value("${OPENAI_API_KEY:}") String openAiKey,
                            @Value("${OPEN_API_KEY:}") String openApiKey) {
        String primary = normalizeKey(openAiKey);
        String key = primary.isBlank() ? normalizeKey(openApiKey) : primary;
        return RestClient.builder()
                .baseUrl("https://api.openai.com")
                .defaultRequest(request -> {
                    if (key.isBlank()) {
                        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                                "OPENAI_API_KEY 또는 OPEN_API_KEY를 설정하세요.");
                    }
                    request.headers(headers -> headers.setBearerAuth(key));
                })
                .defaultStatusHandler(status -> status.value() == 401, (request, response) -> {
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                            "OpenAI 인증에 실패했습니다. 서버의 API 키를 확인하세요.");
                })
                .build();
    }

    // .properties 형식으로 읽으면 값 양끝의 따옴표가 남을 수 있다.
    private static String normalizeKey(String value) {
        return value.strip().replaceFirst("^(['\"])(.*)\\1$", "$2").strip();
    }
}
