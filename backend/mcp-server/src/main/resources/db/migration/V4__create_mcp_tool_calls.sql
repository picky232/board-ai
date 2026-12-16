-- MCP 도구 호출 로그. 성공·실패 모두 남긴다. arguments는 1000자에서 잘라 text로 둔다(잘린 JSON은 jsonb가 못 받는다).
CREATE TABLE mcp_tool_calls (
    id            BIGSERIAL    PRIMARY KEY,
    tool          VARCHAR(50)  NOT NULL,
    arguments     TEXT         NOT NULL,
    error_code    VARCHAR(30),
    error_message TEXT,
    duration_ms   INTEGER      NOT NULL,
    result_chars  INTEGER      NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX mcp_tool_calls_created_at_idx ON mcp_tool_calls (created_at DESC);
