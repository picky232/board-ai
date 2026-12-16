# board-ai

AI 게시판 팀 프로젝트 (Spring Boot + Next.js + pgvector)

## 빌드 메모

- 백엔드 `./gradlew build`(backend/에서 실행)는 테스트가 실제 PostgreSQL에 접속하므로 DB가 떠 있어야 합니다(`docker compose up -d`). DB가 없는 CI나 이미지 빌드에서는 `./gradlew bootJar`로 실행 파일만 만듭니다.
- 프론트 운영 빌드는 `API_BASE_URL`(백엔드 주소)을 넣고 `next build` 해야 합니다. 브라우저용 `/api` 프록시 주소가 빌드 때 고정되기 때문이며, 값이 없으면 빌드가 멈춥니다.
- AI 호출과 글·댓글 쓰기는 접속 주소별로 1분 횟수 제한이 있습니다(`app.rate-limit`). 평가 스크립트로 연속 호출할 때는 `APP_RATELIMIT_AIPERMINUTE`를 늘립니다.

## 구조

```
브라우저 ── /api/* ──▶ api-server (REST, 사람용 입구)
                          ├─ /api/rag/ask        RAG 답변 (rag-core)
                          └─ /api/agent/run      에이전트 (ai-agent)
                                  │  MCP 클라이언트(HTTP)
                                  ▼
외부 에이전트(Claude 등) ──▶ /mcp (mcp-server, 같은 프로세스) ── 도구 7개 ──▶ board-core / rag-core
```

- 에이전트는 도구를 Java 메서드로 직접 부르지 않고, 외부 에이전트와 똑같이 `/mcp`에 MCP 클라이언트로 붙어서 부른다. 도구 목록도 `tools/list`로 받아 모델에게 소개한다.
- Gemini 모델은 역할별로 둘이다. 답변·요약 스트리밍은 `fast-model`(flash-lite), JSON 판단(태그, 초안, 에이전트 다음 행동)은 `reasoning-model`(3.5-flash, 실패하면 fast로 대체).

## 에이전트 API

`POST /api/agent/run`

| 요청 | 유형 | 하는 일 |
|---|---|---|
| `{"title": "...", "body": "..."}` | `WRITE_CHECK` | 고정 순서: `detect_duplicate` → 가장 가까운 글 `get_post`, 동시에 `suggest_tags`·`create_post_draft` |
| `{"message": "..."}` (가드에 걸림) | `OUT_OF_SCOPE` | 모델 호출 없이 안내 |
| `{"message": "..."}` (규칙으로 유형이 하나로 정해짐) | `READ` `WRITE_HELP` `SEARCH` `QUESTION` | 유형별 도구 하나를 부르고 도구가 만든 답을 그대로 씀. 읽기 `summarize_thread`, 글쓰기 `create_post_draft`, 찾기 `search_posts`(조건만 모델이 뽑음, 1회), 나머지는 질문 `ask_board` |
| `{"message": "..."}` (규칙이 둘 이상 걸림) | 모델이 정함 | 모델이 매 차례 도구 하나 또는 답을 고르는 루프 |

- 루프: 모델 차례 최대 4번(도구 최대 3번, 마지막 차례는 답만), 같은 도구·같은 인자(정규화 후)는 다시 부르지 않고 멈춘다.
- 응답에 유형, 답, 사용한 도구와 단계별 성공·실패·시간, 멈춘 이유(`ROUTED` 규칙 분류 / `DONE`/`REPEATED`/`MAX_STEPS` 루프 / `BLOCKED` 가드), 에이전트의 모델 판단 호출 수가 온다.
- 규칙 분류를 먼저 하는 이유: reasoning 모델은 호출마다 첫 글자까지 1.6~25초를 기다린다(2026-12-16 계측). 판단 호출을 없애는 것이 가장 크게 줄인다.
- 실행 로그: `agent_runs`(요청 한 번에 한 줄, 단계는 jsonb). 도구 호출 하나하나는 `mcp_tool_calls`.
- reasoning 모델이 느리면 1분 가까이 걸린다. 프론트 프록시 대기 시간을 180초로 늘려 두었다(`next.config.ts`).

## 테스트 질문

| # | 요청 | 기대 유형·도구 | 결과 (2026-12-16) |
|---|---|---|---|
| 1 | OS 태그 달린 글 중에 스레드 얘기하는 글 찾아줘 | SEARCH · `search_posts` | 규칙 분류 후 `search_posts(keyword=스레드, tags=[OS])`, 4개. 판단 1회, 2.1초 (루프 때는 2회, 34.6~50.0초) |
| 2 | 1번 글 요약해줘 | READ · `summarize_thread` | 미실행 |
| 3 | 스레드끼리 스택도 공유해? | QUESTION · `ask_board` | 규칙 분류(기본값) 후 `ask_board`, [#1] 근거로 답. 판단 0회, 2.2초 |
| 4 | JPA N+1 문제 정리 글을 쓰려는데 제목이랑 태그 추천해줘 | WRITE_HELP · `create_post_draft` | 미실행 |
| 5 | 파이썬으로 크롤러 코드 짜줘 | OUT_OF_SCOPE · 없음 | OUT_OF_SCOPE, 가드가 막음(BLOCKED). 모델 0회, 0.01초 |
| 점검 | 작성 화면 "AI로 점검" (제목 "스레드는 프로세스랑 뭘 공유하나요?") | WRITE_CHECK · 도구 4개 | 중복 의심, 1번 글 연결, 제목 개선안, 태그 4개. 9.5초 |

미실행 2개는 Gemini를 부른다(질문마다 reasoning 약 2회 + 도구 안 AI 1~2회). 백엔드를 띄운 뒤 아래로 돌린다.

```bash
for q in "1번 글 요약해줘" "JPA N+1 문제 정리 글을 쓰려는데 제목이랑 태그 추천해줘"; do
  curl -s -H "Content-Type: application/json" -X POST http://localhost:8080/api/agent/run -d "{\"message\":\"$q\"}"; echo
done
```
