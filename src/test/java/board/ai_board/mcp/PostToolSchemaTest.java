package board.ai_board.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.provider.tool.SyncMcpToolProvider;

import board.ai_board.service.AiService;
import board.ai_board.service.PostSearchService;
import board.ai_board.service.PostService;

class PostToolSchemaTest {
    @Test
    void draftToolsAcceptNamedInputsAndEmptySearchIsSuccessful() {
        var search = mock(PostSearchService.class);
        when(search.search("운영체제\n역할은?")).thenReturn(List.of());
        var tools = new PostTool(mock(PostService.class), mock(AiService.class), search);
        var specs = new SyncMcpToolProvider(List.of(tools)).getToolSpecifications();
        var expected = Map.of("detect_duplicate", List.of("title", "body"),
                "suggest_tags", List.of("title", "body"), "get_post", List.of("postId"));
        for (var entry : expected.entrySet()) {
            var tool = specs.stream().map(spec -> spec.tool())
                    .filter(t -> t.name().equals(entry.getKey())).findFirst().orElseThrow();
            assertThat(tool.inputSchema().get("required")).isEqualTo(entry.getValue());
        }
        var result = tools.detectDuplicate("운영체제", "역할은?");
        assertThat(result.possibleDuplicate()).isFalse();
        assertThat(result.relatedPosts()).isEmpty();
    }
}
