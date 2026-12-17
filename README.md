# 정글 게시판 · AI 학습 도우미

**“이미 올라온 질문일까? 새 글을 쓸까, 댓글로 더 물어볼까?”** 운영체제와 알고리즘을 공부하며 남긴 게시글과 댓글을 검색하고, 기존 논의와 내 초안을 비교해 다음 행동을 제안하는 게시판이다. 등록은 사용자가 결정한다.

> [일별 학습 로그 보기](LEARNING_LOG.md) · [임베딩과 청킹](LEARNING_LOG_DAY2.md) · [저장과 재색인](LEARNING_LOG_DAY3.md) · [RAG 검색 기준](LEARNING_LOG_DAY4.md) · [Agent 실행과 디버깅](LEARNING_LOG_DAY5.md)

![정글 게시판의 AI 도우미와 게시글 목록](docs/images/board.png)

## 게시글 한 건이 AI 답변에 쓰이기까지

13번 글의 본문에는 문맥 교환 비용에 대한 질문이 있고, 댓글에는 캐시와 TLB에 대한 설명이 있다. 같은 글이 세 가지 역할을 한다.

| 기술 | 13번 글을 활용하는 방법 |
|---|---|
| RAG | “작업 전환이 왜 느려져?”와 가까운 글을 찾아 본문과 댓글을 답변 근거로 제공하고 출처를 표시한다. |
| MCP | Agent가 `get_post(13)`으로 원문을 읽거나 `summarize_thread(13)`으로 논의를 요약할 수 있도록 게시판 기능을 도구로 제공한다. |
| Agent | 요청과 도구 결과를 보고 다음 행동을 정한다. 초안 점검에서는 기존 댓글이 질문을 얼마나 다뤘는지 비교해 새 글 또는 댓글을 제안한다. |

~~~mermaid
flowchart TD
    A[글 또는 댓글 저장] --> B[청크 생성 및 임베딩]
    B --> C[MySQL에 벡터 저장]
    C --> D[질문 또는 초안과 코사인 유사도 비교]
    D --> E[RAG 질문 · 상위 청크를 LLM에 전달]
    E --> F[답변과 원문 링크]
    D --> G[작성 점검 · detect_duplicate]
    G --> H{유사도 0.5 이상인 글이 있는가?}
    H -->|있음| I[get_post로 본문과 댓글 조회]
    H -->|없음| J[suggest_tags로 태그 추천]
    I --> J
    J --> K[LLM이 작성 방향과 제목 제안]
    K --> L[사용자가 댓글 또는 새 글 선택]
~~~

## 통합 시연 · 글을 올리기 전에 점검하기

**게시글 작성** 화면에 아래 초안을 입력하고 **AI로 점검**을 누른다. 본문만 있어도 점검할 수 있다.

> **스레드가 더 빠른 이유**
> 스레드 간 문맥 교환 비용이 왜 더 적은지 메모리 공유와 TLB 관점에서 궁금합니다.

로컬 서버의 `POST /api/agent/review` 실행 결과를 요약했다.

| 항목 | 결과 |
|---|---|
| 중복 검사 | 최고 유사도 0.6580으로 중복 가능성 있음 |
| 가장 가까운 글 | #13 문맥 교환 비용은 왜 발생하나요? |
| 작성 제안 | 기존 댓글에서 주소 공간과 TLB를 다뤘으므로, 13번 글에 TLB의 주소 변환 결과를 어떻게 재사용하는지 추가 질문 |
| 추천 제목 | 주소 공간 공유는 스레드 전환 비용을 왜 줄이나요? |
| 추천 태그 | 스레드, 문맥 교환, 공유 메모리, TLB |
| 실제 호출 순서 | `detect_duplicate → get_post × 3 → suggest_tags` |

실행 중이던 서버는 #12(0.4985)와 #23(0.4337)도 조회했다. **현재 코드**는 작성 전 점검에서 0.5 미만을 제외해 같은 점수라면 #13만 조회하고 표시한다. 변경한 기준은 [경계값 테스트](src/test/java/board/ai_board/service/DraftReviewServiceTest.java)로 확인했고 실제 서버 재시연은 남아 있다.

<img src="docs/images/ai-review.png" width="520" alt="스레드 질문 초안의 중복 검사, 상세 조회, 추천 제목과 태그 및 댓글 작성 화면">

**댓글 작성하기**를 누르면 원문과 댓글 입력창이 열린다. 새 글을 쓰려면 **제목 적용**과 **태그 추가**를 누르고 작성자를 입력해 저장한다. 모의 API를 연결한 브라우저 테스트에서 상세 화면을 닫아도 초안이 유지되고, 적용한 제목과 태그가 저장 요청에 포함되는 것을 확인했다.

## RAG · 어떤 글을 답변의 근거로 쓰는가?

1. [PostsController](src/main/java/board/ai_board/controller/PostsController.java)가 글이나 댓글을 저장한 뒤 해당 글을 다시 조회한다.
2. [PostChunker](src/main/java/board/ai_board/service/PostChunker.java)가 태그, 본문, 댓글을 이어 붙여 800자씩 겹침 없이 나누고 각 조각 앞에 제목을 붙인다. 댓글은 본문과 함께 검색된다.
3. [PostIndexService](src/main/java/board/ai_board/service/PostIndexService.java)가 청크마다 `text-embedding-3-small` 벡터를 만든 뒤 트랜잭션 안에서 기존 청크를 교체한다. 짧은 글은 한 행, 긴 글은 여러 행이 된다.
4. [PostSearchService](src/main/java/board/ai_board/service/PostSearchService.java)가 질문도 같은 모델로 임베딩한다. Java에서 모든 청크와 코사인 유사도를 계산하고 0.3 이상인 상위 3개 청크를 뽑는다.
5. LLM에 질문과 청크를 보내 답변과 `sourceIds`를 받는다. 검색된 ID와 대조해 유효한 글의 ID와 제목만 표시한다. 후보가 없으면 답변 생성 호출을 생략하고, 답변이나 유효한 출처가 비어 있어도 근거 부족을 안내한다.

| 기준 | 적용 범위 | 의미 |
|---|---|---|
| ≥ 0.30 | 공통 벡터 검색 | 검색 후보에 포함 |
| ≥ 0.50 | 작성 전 점검 | 상세 조회 및 참고 글 표시. 한 글의 여러 청크는 한 번만 조회 |
| ≥ 0.65 | 중복 검사 | 최고 점수가 기준 이상이면 중복 가능성 표시 |

유사도는 중복 확률이 아니다. 예를 들어 0.58이면 원문을 읽고 비교하지만 중복 가능성 표시는 뜨지 않는다. 후보 0건은 **검사 성공**, 도구 호출 오류는 **판단 불가**로 구분한다.

### 검색 결과가 답변에 반영되는 두 가지 경우

문맥 교환 비용을 물으면 답변 아래에 근거로 쓴 **#13과 #12**가 표시된다. 제목을 누르면 원문을 확인할 수 있다.

![프로세스와 스레드의 전환 비용에 대한 답변과 참고 글 두 건](docs/images/rag-answer.png)

게시판과 무관한 여행 질문에는 관련 글을 찾지 못했다고 안내한다.

![제주도 여행 질문에 대한 근거 부족 안내](docs/images/rag-fallback.png)

<details>
<summary>서버 로그로 확인하기 · 검색 후보와 최종 출처는 어떻게 다른가?</summary>

별도 질문의 실제 서버 로그에서 RAG 부분만 발췌했다. 두 청크가 0.3을 넘어 LLM에 전달됐지만, 유효한 답변과 출처가 함께 확보되지 않아 최종 참고 글은 0건이었다.

![코사인 유사도 0.3326과 0.3031인 두 후보가 전달됐으나 최종 출처가 없는 기록](docs/images/similarity-log.png)

</details>

## MCP · 어떤 기능을 호출할 수 있는가?

Spring AI가 같은 앱의 `/mcp`에 Streamable HTTP 서버를 연다. [AgentToolExecutor](src/main/java/board/ai_board/agent/AgentToolExecutor.java)가 MCP 클라이언트로 연결해 [게시판 도구](src/main/java/board/ai_board/mcp/PostTool.java)를 호출한다.

| 도구 | 입력 | 결과 |
|---|---|---|
| `search_posts` | 키워드, 태그, 시작일, 종료일 중 하나 이상 | 조건에 맞는 게시글 목록 |
| `get_post` | 게시글 ID | 본문, 태그, 댓글 등 상세 정보 |
| `summarize_thread` | 게시글 ID | 본문과 댓글 요약, 핵심 논점, 미해결 질문 |
| `suggest_tags` | 제목과 본문 | LLM이 추천한 태그 3~5개 |
| `detect_duplicate` | 제목과 본문 | RAG 벡터 검색을 재사용한 후보 목록, 최고 유사도, 중복 가능성 |
| `hello` | 이름 | 연결 확인용 인사. 일반 Agent의 선택 목록에서는 제외 |

[ToolExecution](src/main/java/board/ai_board/mcp/ToolExecution.java)에서 입력 오류와 실행 실패를 구분하고 호출 결과와 소요 시간을 기록한다.

### 게시글 상세에서 도구 실행 확인하기

13번 글에서 **AI 요약**을 눌렀다. 이번 실행에서는 요약 후 상세 조회까지 수행했다. 본문과 댓글을 나눠 정리한 결과를 아래 원문과 비교할 수 있다.

<img src="docs/images/ai-summary.png" width="540" alt="13번 글 본문, 요약과 상세 조회 실행 기록, AI 요약 및 원문 댓글">

## Agent · 누가 다음 행동을 결정하는가?

**[일반 질문](src/main/java/board/ai_board/service/AgentService.java)**에서는 LLM이 게시판 질의응답, 중복 확인, 글쓰기 보조, 댓글 요약 중 요청 유형을 판단한다. 서버는 MCP 도구 목록을 OpenAI 함수 정의로 변환한다. LLM이 함수 이름과 인자를 제안하면 서버가 검증하고 MCP로 실행한다. 결과를 `call_id`로 원래 호출과 연결해 이번 요청의 대화 기록에 추가한다. 모델은 누적 결과를 읽고 다음 도구 또는 최종 답변을 선택한다.

- 첫 단계는 도구 호출이 필수다. 최대 5단계이며 같은 도구는 3회까지 허용한다.
- `get_post(13)` 다음에 `get_post(21)`은 가능하다. 같은 인자로 같은 도구를 다시 호출하면 차단한다.
- 한도에 도달하면 추가 호출을 끄고 수집한 정보로 답변을 요청한다. 실패 이유와 실제 호출 목록은 서버가 덧붙인다.

**[작성 전 점검](src/main/java/board/ai_board/service/DraftReviewService.java)**에서는 서버가 중복 검사 → 조건에 맞는 상세 조회 → 태그 추천 순서를 보장한다. LLM은 수집한 근거로 작성 방향과 제목을 제안한다. 제목은 30자 이내를 권장하고 서버에서 최대 50자로 제한한다.

화면의 **AI 실행 기록**은 요청별로 완료된 도구의 이름, 성공·실패·차단 상태와 소요 시간을 약 1초마다 조회한다. **사용한 도구**에는 실제로 실행을 시도한 호출만 나온다.

아래 비교 요청에서는 서로 다른 두 글을 읽기 위해 같은 도구가 두 번 실행됐다. 두 호출의 처리 시간과 최종 참고 글을 한 화면에서 확인할 수 있다.

![13번과 21번 비교 요청에서 두 번 성공한 get_post와 최종 답변](docs/images/agent-tools.png)

## 테스트 질문 5개와 실행 결과

로컬 서버와 실제 AI API로 실행했다. 아래 번호는 실행 당시 DB 기준이다. 시드로 재현할 때는 목록에서 같은 주제의 글 번호를 확인해 바꾼다.

| 모드 | 질문 | 결과 요약 |
|---|---|---|
| RAG | 문맥 교환 비용은 왜 발생하나요? | #13을 인용해 레지스터·프로그램 카운터 저장 및 복원과 캐시·TLB 지역성 저하를 설명했다. |
| RAG | 정렬된 배열에서 탐색 범위를 절반씩 줄이는 방법은? | #32를 근거로 이진 탐색과 중간값 비교 후 범위 갱신을 설명했다. |
| RAG | 제주도 여행 코스를 알려줘 | 관련 글을 찾지 못했다고 안내했다. 출처는 빈 배열이었다. |
| Agent | 13번 게시글의 본문과 댓글을 요약해 줘. | `summarize_thread → get_post` 순으로 호출해 본문의 질문과 댓글의 비용 설명을 나눠 요약했다. |
| Agent | 13번과 21번 게시글을 각각 조회해서 차이를 한 문장으로 설명해 줘. | `get_post`를 두 번 호출해 #13의 문맥 교환 비용과 #21의 교착 상태 예방을 비교했다. |

## 실행 방법과 사용 기술

- **웹** — HTML, CSS, JavaScript, Fetch API로 만든 [단일 페이지](src/main/resources/static/index.html). 별도 프론트 빌드는 없다.
- **서버와 저장소** — Java 21, Spring Boot 4.2.0, Gradle Wrapper, Spring Data JPA, MySQL
- **AI** — OpenAI Responses API와 Embeddings API, Spring AI MCP, Java 코사인 유사도 계산

1. MySQL에 `aiboard` 데이터베이스를 만들고 `ai_board_app` 계정에 해당 DB의 테이블 생성·변경 및 읽기·쓰기 권한을 부여한다. 기본 주소는 `127.0.0.1:3306`이다. [설정 파일](src/main/resources/application.properties)의 JPA 설정이 테이블을 생성·갱신한다.
2. `build.gradle`이 있는 디렉터리에 아래 형식으로 로컬 `.env`를 만든다. 함수 호출과 구조화 출력을 지원하는 모델을 지정한다. 키와 비밀번호는 저장소에 올리지 않는다.

~~~dotenv
DB_PASSWORD=MySQL_계정_비밀번호
OPENAI_API_KEY=OpenAI_API_키
OPENAI_MODEL=사용_가능한_모델_ID
~~~

3. 프로젝트 루트에서 `./gradlew bootRun`을 실행하고 [게시판](http://localhost:8080)을 연다. MCP 클라이언트도 8080 포트를 사용한다.
4. 빈 DB에는 [학습용 게시글 32개](data/seed-posts.json)를 넣을 수 있다. 아래 Python 3 명령은 중복 등록을 피하려면 최초 한 번만 실행한다. 글과 댓글은 임베딩 및 답변 생성을 위해 외부 API로 전송되며 비용이 발생할 수 있다.

~~~bash
python3 - <<'PY'
import json, urllib.request
with open("data/seed-posts.json", encoding="utf-8") as f:
    posts = json.load(f)
for post in posts:
    req = urllib.request.Request("http://localhost:8080/api/posts",
        data=json.dumps(post).encode(), headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req) as response:
        print(json.load(response)["id"], post["title"])
PY
~~~

시드는 게시글과 태그만 포함한다. 댓글을 추가한 뒤 같은 질문을 다시 하면 댓글이 반영되는지 확인할 수 있다. 서버 시작 시 청크가 없는 글은 다시 색인한다.

### 화면과 API

목록에서 제목·작성자·태그·작성일을 확인하고 제목을 누르면 상세 화면이 열린다. 상세 화면에서는 댓글 등록과 AI 요약을, 작성 화면에서는 초안 점검과 저장을 할 수 있다. 상단 AI 도우미에서 RAG와 Agent를 선택한다.

| 메서드 | 경로 | 입력과 기능 |
|---|---|---|
| GET | `/api/posts` | 게시글 목록 |
| GET | `/api/posts/{id}` | 글과 댓글 상세 |
| POST | `/api/posts` | `title`, `body`, `author`, `tags` 배열로 등록 |
| POST | `/api/posts/{id}/comments` | `author`와 `body`로 댓글 등록 |
| POST | `/api/rag/ask` | 폼 파라미터 `question`으로 답변과 출처 조회 |
| POST | `/api/agent/run` | `message`와 선택 항목 `postId`, `title`, `body`로 Agent 실행 |
| POST | `/api/agent/review` | `body`와 선택 항목 `title`로 초안 점검 |
| GET | `/api/agent/runs/{runId}/steps` | 실행 단계별 도구, 상태, 소요 시간 조회 |

RAG를 제외한 위 POST 요청은 JSON을 사용한다. 화면은 Agent 실행과 점검 요청에 UUID 형식의 `X-Run-Id` 헤더를 보내 실행 기록을 연결한다.

### 데이터 구조

| 테이블 | 역할 |
|---|---|
| `posts`, `comments` | 글 한 건에 여러 댓글이 연결된다. 제목·본문·작성자·작성일과 댓글 내용을 보관한다. |
| `tags`, `post_tags` | 글과 태그의 다대다 관계를 저장한다. |
| `post_chunk_embeddings` | 글 ID와 청크 순번으로 행을 구분하고 제목, 청크 원문, JSON 벡터를 저장한다. |
| `agent_logs` | 실행 ID와 단계 번호로 호출을 구분하고 도구명, 상태, 실패 이유, 소요 시간, 시각을 기록한다. |

### MySQL에서 청크 확인하기

별도 시드 테스트 DB의 조회 결과를 표로 옮겼다. 이 DB의 13번은 TLS 글이다. 긴 글 하나가 청크 0과 1로 나뉘며, 각 행에 제목을 포함한 글자 수와 벡터 앞부분을 표시했다. 이 저장 구조 테스트에서는 로컬 문자 n-gram 벡터를 사용했다. 서비스의 OpenAI 임베딩과 벡터 값은 다르다.

![테스트 DB에서 짧은 글 한 행과 긴 글 두 행의 청크 순번, 길이, 벡터 일부를 조회한 결과](docs/images/embedding-db.png)

## 구현하며 배운 점과 한계

- **검색과 판단을 분리해야 했다.** 같은 주제라도 질문의 초점은 다를 수 있다. 후보 검색, 원문 조회, 중복 표시 기준을 나눴다. 현재 수치는 경험적으로 정했으므로 중복·비중복 예시를 모아 오탐과 누락을 측정할 필요가 있다.
- **도구의 입력 이름도 계약의 일부다.** VS Code 빌드에서 매개변수명이 `arg0`, `arg1`로 바뀌자 MCP가 호출을 거부했다. 이름을 보존하도록 설정하고 [도구 스키마 테스트](src/test/java/board/ai_board/mcp/PostToolSchemaTest.java)를 추가했다.
- **출처가 있어도 내용이 틀릴 수 있다.** 잘못된 댓글도 검색 근거가 된다. 상충하는 의견을 구분하고 검증된 답변을 우선하는 기능이 필요하다.
- **데이터가 늘면 검색 비용이 커진다.** 현재는 모든 벡터를 읽고 비교한다. 벡터 인덱스와 문단 단위 청킹을 실험하고, 댓글 재색인 실패로 이전 정보가 남는 경우를 위해 재시도 작업을 추가할 수 있다.
