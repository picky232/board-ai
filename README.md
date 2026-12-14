# board-ai

AI 게시판 팀 프로젝트 (Spring Boot + Next.js + pgvector)

## 빌드 메모

- 백엔드 `./gradlew build`(backend/에서 실행)는 테스트가 실제 PostgreSQL에 접속하므로 DB가 떠 있어야 합니다(`docker compose up -d`). DB가 없는 CI나 이미지 빌드에서는 `./gradlew bootJar`로 실행 파일만 만듭니다.
- 프론트 운영 빌드는 `API_BASE_URL`(백엔드 주소)을 넣고 `next build` 해야 합니다. 브라우저용 `/api` 프록시 주소가 빌드 때 고정되기 때문이며, 값이 없으면 빌드가 멈춥니다.
- AI 호출과 글·댓글 쓰기는 접속 주소별로 1분 횟수 제한이 있습니다(`app.rate-limit`). 평가 스크립트로 연속 호출할 때는 `APP_RATELIMIT_AIPERMINUTE`를 늘립니다.
