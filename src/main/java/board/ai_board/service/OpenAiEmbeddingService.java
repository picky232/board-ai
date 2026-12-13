package board.ai_board.service;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@Service
public class OpenAiEmbeddingService {
    private static final String MODEL = "text-embedding-3-small";

    private final RestClient client = RestClient.create("https://api.openai.com");
    private final String apiKey;

    public OpenAiEmbeddingService(@Value("${OPENAI_API_KEY:}") String apiKey) {
        this.apiKey = apiKey;
    }

    /** 게시글 조각이나 질문을 의미 검색에 사용할 숫자 벡터로 변환한다. */
    public double[] embed(String text) {
        if (text == null | text.isBlank()) {
            throw new IllegalArgumentException("임베딩할 텍스트를 입력하세요.");
        }
        
        if (apiKey.isBlank()) {
            throw new IllegalStateException("OPENAI_API_KEY를 설정하세요.");
        }

        // 모델 이름과 입력 문장을 JSON으로 보내고, 응답 JSON을 EmbeddingResponse로 읽는다.
        EmbeddingResponse response = client.post()
            .uri("/v1/embeddings")
            .headers(headers -> headers.setBearerAuth(apiKey))
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("model", MODEL, "input", text, "encoding_format", "float"))
            .retrieve()
            .body(EmbeddingResponse.class);

        if (response == null || response.data() == null || response.data().isEmpty()) {
            throw new IllegalStateException("OpenAI 응답에 임베딩이 없습니다.");
        }

        // 입력이 한 건이므로 data의 첫 항목에서 임베딩 배열을 꺼낸다.
        return response.data().getFirst().embedding();
    }
        @JsonIgnoreProperties(ignoreUnknown = true)
        private record EmbeddingResponse(List<EmbeddingItem> data) {}

        @JsonIgnoreProperties(ignoreUnknown = true)
        private record EmbeddingItem(double[] embedding) {}
}
