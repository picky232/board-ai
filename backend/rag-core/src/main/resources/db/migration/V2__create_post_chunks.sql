-- pgvector 확장: vector 타입과 <=> (코사인 거리) 연산자를 쓸 수 있게 한다.
CREATE EXTENSION IF NOT EXISTS vector;

-- 글을 조각으로 나눠 임베딩과 함께 저장한다. 원본은 posts이고, 이 테이블은 언제든 다시 만들 수 있는 검색용 색인이다.
CREATE TABLE post_chunks (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    post_id         BIGINT       NOT NULL REFERENCES posts (id) ON DELETE CASCADE,
    chunk_index     INT          NOT NULL,
    content         TEXT         NOT NULL,
    -- 글 내용과 모델로 만든 해시. 값이 달라지면 그 글을 다시 색인한다.
    content_hash    CHAR(64)     NOT NULL,
    embedding       vector(1536) NOT NULL,
    embedding_model VARCHAR(100) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (post_id, chunk_index)
);

-- HNSW: 가까운 벡터를 빠르게 찾는 인덱스. vector_cosine_ops = 코사인 거리 기준.
CREATE INDEX idx_post_chunks_embedding ON post_chunks USING hnsw (embedding vector_cosine_ops);