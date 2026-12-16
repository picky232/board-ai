package board.ai_board.mcp;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import board.ai_board.service.AiService.TagResultException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import lombok.extern.slf4j.Slf4j;

@Slf4j
final class ToolExecution {
    private ToolExecution() {}

    static class InputError extends IllegalArgumentException {
        InputError(String message) {
            super(message);
        }
    }

    static <T> T run(String tool, Supplier<T> action) {
        long start = System.nanoTime();
        log.info("[MCP] {} 호출", tool);
        try {
            T result = action.get();
            int count = result instanceof List<?> items ? items.size() : 1;
            log.info("[MCP] {} 성공 | 결과 {}개 | {}ms", tool, count, elapsed(start));
            return result;
        } catch (InputError e) {
            log.warn("[MCP] {} 입력 오류 | {} | {}ms", tool, e.getMessage(), elapsed(start));
            throw e;
        } catch (RuntimeException e) {
            if (e instanceof ResponseStatusException status
                    && status.getStatusCode().equals(HttpStatus.NOT_FOUND)) {
                log.warn("[MCP] {} 실패 | 게시글 없음 | {}ms", tool, elapsed(start));
                throw new IllegalArgumentException("게시글을 찾을 수 없습니다.");
            }
            // MCP가 원인 예외의 메시지도 전송하므로 내부 오류는 로그에만 남긴다.
            log.error("[MCP] {} 처리 실패 | {}ms", tool, elapsed(start), e);
            if ("suggest_tags".equals(tool)) {
                if (e instanceof TagResultException) throw e;
                if (e instanceof RestClientResponseException http) {
                    throw new IllegalStateException("태그 추천 API 요청 실패 (HTTP " + http.getStatusCode().value() + ")");
                }
                if (e instanceof ResourceAccessException) {
                    throw new IllegalStateException("태그 추천 API에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
                }
                throw new IllegalStateException("태그 추천 결과를 처리하지 못했어요. 서버의 MCP 로그를 확인해 주세요.");
            }
            throw new IllegalStateException("요청 처리 중 오류가 발생했습니다. 잠시 후 다시 시도하세요.");
        }
    }

    private static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }
}
