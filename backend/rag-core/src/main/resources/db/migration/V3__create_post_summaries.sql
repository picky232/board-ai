-- AI 요약 저장소. 글·댓글이 바뀌면 content_hash가 달라져서 다음 요청 때 다시 만든다.
CREATE TABLE post_summaries (
    post_id      BIGINT       PRIMARY KEY REFERENCES posts (id) ON DELETE CASCADE,
    content_hash CHAR(64)     NOT NULL,
    summary      TEXT         NOT NULL,
    model        VARCHAR(100) NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);
