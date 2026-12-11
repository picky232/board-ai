CREATE TABLE posts (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    title      VARCHAR(200) NOT NULL,
    body       TEXT         NOT NULL,
    author     VARCHAR(50)  NOT NULL,
    tags       TEXT[]       NOT NULL DEFAULT '{}', /* PostgreSQL에만 있는 기능 문자열 배열로 여러 값들을 한칸에 담음, 값을 안넣으면 빈 배열이 자동으로 들어감 */
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now() /* 값을 안넣으면 저장하는 순간의 현재 시각이 들어감, */
);

-- 목록은 최신순, 태그 검색은 배열 포함 연산(@>, ANY)을 쓴다
CREATE INDEX idx_posts_created_at ON posts (created_at DESC); /* created_at 컬럼을 내림차순으로 정렬 */
CREATE INDEX idx_posts_tags ON posts USING GIN (tags); /* 태그 검색 속도 향상을 위한 인덱스 */

CREATE TABLE comments (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY, 
    post_id    BIGINT      NOT NULL REFERENCES posts (id) ON DELETE CASCADE, /* post 테이블의 글이 삭제되면 그 글의 댓글도 자동으로 삭제됨 */
    author     VARCHAR(50) NOT NULL,
    body       TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_comments_post_id ON comments (post_id, created_at); /* Post_id번의 글의 댓글을 작성 순으로 가져오는 조회를 한 번에 처리한다 */
