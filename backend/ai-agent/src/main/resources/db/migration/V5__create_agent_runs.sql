-- 에이전트 실행 로그. 요청 한 번에 한 줄, 도구 단계는 steps(jsonb 배열: tool, args, ok, error, millis)에 순서대로 둔다.
-- 도구 호출 하나하나는 mcp_tool_calls(V4)에도 남는다. 여기는 "한 요청이 어떤 도구를 어떤 순서로 썼나"를 본다.
CREATE TABLE agent_runs (
    id           BIGSERIAL    PRIMARY KEY,
    request_type VARCHAR(20)  NOT NULL,
    input        TEXT         NOT NULL,
    steps        JSONB        NOT NULL,
    answer       TEXT,
    stop_reason  VARCHAR(20)  NOT NULL,
    model_calls  INTEGER      NOT NULL,
    error        TEXT,
    duration_ms  INTEGER      NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX agent_runs_created_at_idx ON agent_runs (created_at DESC);
