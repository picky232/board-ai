# W16 board API — request/response shapes

%% Contract between the backend and the AI-written frontend (split decided 2026-12-10, changed 12-11 15:32: he writes the DB connection + `POST /api/posts`; Claude writes the other three board APIs, the exception handlers and the frontend; see memory `week16-ai-board-assignment`). He designs the shapes; Claude records them. Each item is tagged with who decided it: **[his]** = his words/decision, **[Claude, convention — his OK 12-11]** = Claude filled it in from common practice at his request ("귀찮은데 너가 써줄수있어?", 12-10 22:15); on 12-11 11:4x Claude listed all 19 such items in Korean in chat and he answered "ok" to all, unchanged. Stack decided 12-11: FastAPI + MongoDB Atlas (`Cluster0`, Seoul); secrets via 1Password CLI (`.env`). Source requirements: [[board-requirements]] §5 (screens, API list) and §6 (post fields). %%

## Conventions (all endpoints)

- JSON keys are snake_case, no spaces — **[Claude, convention — his OK 12-11]** (LMS §6 already uses snake_case)
- Dates are ISO 8601 strings, e.g. `"2026-08-05T09:30:00"` — **[Claude, convention — his OK 12-11]** (same format as LMS §6)
- `id` is a string. The DB's internal key (MongoDB `_id`) is never sent as is — **[Claude, convention — his OK 12-11]**

## 1. Post list — `GET /api/posts`

Query parameters:

| Param | Default | Meaning | Who |
|---|---|---|---|
| `page` | `1` | which page | [his] (pagination) / default value [Claude, convention — his OK 12-11] |
| `size` | `20` | posts per page | [his] (pagination) / default value [Claude, convention — his OK 12-11] |

Order: newest first (`created_at` descending) — **[Claude, convention — his OK 12-11]**

Response `200`:

```json
{
  "items": [
    {
      "id": "665f1c2e9b1e8a3d4c5b6a7f",
      "title": "RAG에서 chunk size는 어떻게 정하나요?",
      "author": "student01",
      "tags": ["RAG", "embedding", "chunking"],
      "view_count": 12,
      "comment_count": 1,
      "created_at": "2026-08-05T09:30:00"
    }
  ],
  "page": 1,
  "size": 20,
  "total": 30
}
```

Who decided each part:

- Wrap the list in an object, with page info beside it — **[his]** ("page ... page size")
- `id`, `tags`, `created_at` — **[his]**
- `view_count` — **[his]** ("post view"); key renamed by Claude
- `comment_count` inside each post — **[his]** ("comment count", 22:1x "글마다 있어야해")
- `title` — **[his]** ("post name"); key renamed to LMS §6 `title` by Claude
- `author` — required by LMS §5 list screen; Claude added it after pointing out it was missing
- Array key `items` (his draft called it `page`) — **[Claude, convention — his OK 12-11]**
- `total` — **[Claude, convention — his OK 12-11]** (lets the frontend show page count)
- Body text and comment contents are **not** in the list, and there is no preview field; they go to the detail API — **[his]** (22:1x "빼자"; his first draft had `context: [내용]` and the comment list here)

Open (his call):

- [x] Q2: keep body out of the list, or add a short preview field? → out, no preview (22:1x "빼자")
- [x] `view_count`: when does it go up by 1? → every `GET /api/posts/<id>` call, refreshes included (22:18 "상세 볼 때마다")

## 2. Post detail — `GET /api/posts/<id>`

Each call raises `view_count` by 1 — **[his]** (22:18). The response shows the value after the increase — **[Claude, convention — his OK 12-11]**

Response `200`:

```json
{
  "id": "665f1c2e9b1e8a3d4c5b6a7f",
  "title": "RAG에서 chunk size는 어떻게 정하나요?",
  "author": "student01",
  "tags": ["RAG", "embedding", "chunking"],
  "body": "문서를 나눌 때 chunk size와 overlap 기준이 궁금합니다.",
  "view_count": 13,
  "comment_count": 1,
  "comments": [
    {
      "id": "c_665f1d0a",
      "author": "student02",
      "body": "문서 종류에 따라 다르지만 overlap을 조금 두면 맥락 보존에 도움이 됩니다.",
      "created_at": "2026-08-05T10:00:00"
    }
  ],
  "created_at": "2026-08-05T09:30:00"
}
```

Who decided each part:

- Same fields as one list item, plus the full `body` and the `comments` array — body and comment list were in his first draft (`context: [내용]`, `comments : [] [] []`) and moved here when he chose to keep them out of the list (22:1x "빼자"); `body` key name from LMS §6
- Not wrapped in an object (a single post has no page info to sit beside it) — **[Claude, convention — his OK 12-11]**
- Comment fields `author`, `body`, `created_at` — LMS §6
- Comments oldest first — **[Claude, convention — his OK 12-11]**

Open (his call):

- [x] Give each comment its own `id`? (LMS §6 has none) → yes, string `id` per comment (22:2x "붙이자"; reason discussed: lets the Agent's operator-assist request point at one comment). The value format in the example is only illustrative — **[Claude, convention — his OK 12-11]**
- [ ] The "AI 요약" button on this screen (LMS §5) calls which API? (not one of the 4 board APIs; decide with RAG/MCP later)

## 3. Create post — `POST /api/posts`

Request body (what the create screen sends; LMS §5: title, body, tags entered, then saved; author is any string):

```json
{
  "title": "프로세스와 스레드의 문맥 교환 비용",
  "body": "프로세스와 스레드 차이를 공부했는데 문맥 교환 비용이 아직 헷갈립니다.",
  "author": "student03",
  "tags": ["OS", "process", "thread"]
}
```

- Fields from LMS §5·§6; the server fills in `id`, `created_at`, `view_count = 0`, `comment_count = 0`, `comments = []` — **[Claude, convention — his OK 12-11]**
- `tags` arrives as an array of strings; turning the form's text input into an array is the frontend's job — **[Claude, convention — his OK 12-11]**

Response `201 Created` (`201` = "made a new thing", the usual answer to a successful create) — body: the whole new post, same shape as the detail API (`view_count` 0, `comment_count` 0, `comments` []) — **[his]** (22:2x "새 글 전체")

Open (his call):

- [x] Response body: the whole new post or only `{"id": "..."}`? → whole new post (22:2x)
- [x] Which fields are required, and may `tags` be empty? → `tags` may be missing or `[]` — **[his]** (22:2x "비워도 돼"; fits the Day 4 `suggest_tags` tool). `title`, `body`, `author` must be present and non-empty, otherwise an error — **[Claude, convention — his OK 12-11]** (he only answered the tags part)

## 4. Create comment — `POST /api/posts/<id>/comments`

Request body (LMS §5 detail screen shows comments; LMS §6 comment fields):

```json
{
  "author": "student04",
  "body": "문맥 교환 때 레지스터와 메모리 매핑을 바꾸는 비용을 보면 차이가 보여요."
}
```

- The server fills in the comment `id` and `created_at`, and raises the post's `comment_count` by 1 — **[Claude, convention — his OK 12-11]**
- `author` and `body` must be present and non-empty — **[Claude, convention — his OK 12-11]** (same rule as create post)
- No post with that `<id>` → error (shape in section 5) — **[Claude, convention — his OK 12-11]**

Response `201 Created` — body: only the new comment — **[his]** (22:2x "새 댓글만"); the frontend appends it to the comment list and raises its own comment count display:

```json
{
  "id": "c_665f1e7b",
  "author": "student04",
  "body": "문맥 교환 때 레지스터와 메모리 매핑을 바꾸는 비용을 보면 차이가 보여요.",
  "created_at": "2026-12-11T10:05:00"
}
```

Open (his call):

- [x] Response body: only the new comment, or the whole post? → only the new comment (22:2x)

## 5. Error response (all endpoints)

Status codes — **[Claude, convention — his OK 12-11]**:

| Status | When |
|---|---|
| `400 Bad Request` | a required field is missing or empty, or a value has the wrong type (e.g. `tags` not an array) |
| `404 Not Found` | no post with that `<id>` |
| `500 Internal Server Error` | anything unexpected on the server |

Body shape: `code` + `message` — **[his]** (22:2x "code + message"; reason discussed: LMS §8·§9 require tool error responses and failure reasons in the Agent's final answer, so programs can branch on `code`)

```json
{"error": {"code": "NOT_FOUND", "message": "글을 찾을 수 없어요"}}
```

Code values, one per status above — **[Claude, convention — his OK 12-11]**:

| Status | `code` |
|---|---|
| `400` | `VALIDATION_ERROR` (the `message` names the bad field) |
| `404` | `NOT_FOUND` |
| `500` | `INTERNAL_ERROR` |

Open (his call):

- [x] Body: `{"error": "message"}` or `{"error": {"code", "message"}}`? → code + message (22:2x)

## 6. DB storage (MongoDB) — not part of the API contract

How the backend keeps data; the frontend never sees this. Decided 12-11 between 12:59 and 14:51.

- Comments live inside their post's document, as a `comments` array — not in a separate collection — **[his]** (12-11 12:59 "글 문서 안 배열"; Claude showed A = embedded array vs B = separate collection, with what each means for the detail, create-comment and list APIs, and gave no recommendation)
- One `MongoClient` made once when the server starts and shared by every request — not one per request — **[his]** (12-11 14:51 "서버 켤 때 한 번"; Claude showed A = once at start vs B = new per request, with no recommendation). Matches the pymongo docs, which say to make the client once per process and reuse it.

## 8. RAG ask — `POST /api/rag/ask` (proposal, 12-14 evening)

Shape proposed by Claude when scaffolding the endpoint in `main.py` (body still his) — **[Claude, proposal — confirm]**. He has not chosen it yet.

Request body: `{"question": "프로세스와 스레드의 차이가 뭐야?"}`

Response `200`:

```json
{
  "answer": "프로세스는 …",
  "references": [{"id": "6b1b…", "title": "프로세스와 스레드, 메모리 구조로 정리해 봤어요"}]
}
```

- `references` = the original posts of the chunks used (top-1 body chunk + top-1 comment chunk), as `id` (24-hex string) + `title`, matching the `#references` slot in `frontend/assistant.html`.
- "Not enough evidence" is expressed inside `answer` (prompt rule in `ai.build_prompt`), not as an error status.
- Code split: `rag.py` search, `ai.py` answer text, `main.py` route + reference lookup.

## Still open after 12-10

- The "AI 요약" button on the detail screen and the AI helper screen call RAG/Agent APIs (`/api/rag/ask`, `/api/agent/run`, LMS §5) — design them with RAG (Day 2–3) and the Agent (Day 5).
- The 19 convention items in §1–§5 were OK'd on 12-11 (see header note). The §7 items added on the 12-11 evening are **not** OK'd yet.
- FastAPI default vs section 5: request-validation failures come back as `422` with FastAPI's own body `{"detail": [...]}`, and unexpected errors as plain-text `500`, not the `{"error": {"code", "message"}}` shape. **Decided 12-11 11:4x: keep section 5 as written** — validation failures answer `400` + `VALIDATION_ERROR` in our shape, and `500` also uses our shape — **[his]** (option A "400 + 우리 모양", Claude's recommendation; reason: one error body shape so the Agent can branch on `code`). Registering the exception handlers: his backend code at first; since 12-11 15:32 Claude writes them (split change), fitted into his app after his `POST /api/posts` works. Implemented 12-11 evening in `board_api.install_error_handlers` (see §7); hooked into the end of `main.py` 12-11 evening after his OK (hook lines + `mount_frontend(app, "/static")`).
- Moved 12-11 14:58 from `Week16/` into the team-repo clone `Week16/board-ai` (repo `picky232/board-ai`, his branch `Shirokuma0704`); not committed or pushed yet. W16 team = 나만무 team, formed 12-11 before 15:00. Stack is each member's own choice (his answer 14:57), so this file's FastAPI + MongoDB plan stands.
- Gaps found 12-11 15:56 by the frontend/seed session (open, nobody decided yet):
  1. ~~`created_at` time zone~~ → **decided 12-11 16:56: Korean time (KST)** — **[his]** ("한국 시간"; Claude showed A = KST via `datetime.now()` on his KST machine, shown correctly by the current frontend `formatDate`, which slices the server string without time-zone math, vs B = UTC, standard but shown 9 h behind unless the frontend converts). No offset suffix in the string, same shape as the §1 example.
  2. ~~§3 cannot set `created_at`, so seeding through the create API puts all 39 posts within seconds (hurts weekly-report / date-range demos).~~ → **decided 12-11 20:3x: seed goes straight into the DB with dates spread over the past 4 weeks** — **[his]** (picked "지난 4주에 흩뿌림" and "넣는 코드 = Claude"; §3 stays unchanged, the create API still cannot set `created_at`). `seed/seed_db.py` (Claude) builds docs in the exact create-API / comment-API shape, `created_at` 2026-11-14 ~ 2026-12-10 in array order, fixed random seed. Inserted into Atlas 12-11 20:4x after deleting the 7 `/docs` test posts (his OK): 39 posts, 44 comments.
  3. ~~Malformed id~~ → filled 12-11 by Claude, awaiting his OK: see §7 item 1.
  4. ~~Whitespace-only values~~ → filled 12-11 by Claude for comments (§7 item 2); for `POST /api/posts` it is his `Items` model's call (§7 item 3).
  5. ~~`page`/`size` ranges~~ → filled 12-11 by Claude, awaiting his OK: §7 item 4.
  6. ~~`tags: null`~~ → filled 12-11 by Claude, awaiting his OK: §7 item 5.
  7. The "AI로 점검" button's API is undecided (like "AI 요약").

## 7. Conventions Claude filled in on 12-11 for the board backend (`board_api.py`) — awaiting his OK

%% Written by the 12-11 evening Claude session that implemented §1, §2, §4, the §5 handlers and the frontend serving (`board_api.py`, `tests/`). None of these are his decisions yet; each is tagged **[Claude, convention — confirm]** until he answers. %%

1. Malformed id (anything `bson.ObjectId` cannot parse, i.e. not 24 hex chars) on §2 or §4 → `404 NOT_FOUND` "글을 찾을 수 없어요", the same as an unknown id — **[Claude, convention — confirm]**. Reason: from the caller's view the post does not exist, and `post.html` shows its "없는 글" screen only for 404 (any other status shows the raw message). Uppercase hex is a valid ObjectId and is looked up normally.
2. §4 comments: `author`/`body` that are empty or whitespace-only → `400 VALIDATION_ERROR` ("author: 비어 있으면 안 돼요"); accepted values are stored with leading/trailing whitespace removed — **[Claude, convention — confirm]**.
3. §3 create post (his code, not changed): his `Items` model currently accepts `""` and whitespace-only `title`/`body`/`author` → `201`. §3 says these must be non-empty → `400`. Location: `main.py` `class Items`. His call.
4. §1 query: `page` integer ≥ 1, `size` integer 1–100; anything else → `400 VALIDATION_ERROR` naming the field ("size: 100 이하여야 해요"). A page past the end → `200` with `items: []` and the real `total` (no skip query is sent, so a huge `page` cannot overflow) — **[Claude, convention — confirm]**.
5. §3 `tags: null` → `400 VALIDATION_ERROR` ("tags: 배열이어야 해요"). This is what his `Items` model already does; no code added — **[Claude, convention — confirm]**.
6. §1 order tie-break: `created_at` desc, then `_id` desc, so posts written in the same second (seed data) never overlap or vanish between pages. Posts without `created_at` sort last — **[Claude, convention — confirm]**.
7. §2 comments are sorted by `created_at` ascending in the response (stable, so same-second comments keep arrival order). Arrival order and timestamps can disagree when two comments land within a second — **[Claude, convention — confirm]**.
8. Comment `id` = a fresh ObjectId as a 24-hex string (the `c_…` values in §2/§4 were illustrative) — **[Claude, convention — confirm]**.
9. Old-shaped documents (like his "첫 글 테스트", which lacks `created_at`/`view_count`/`comment_count`/`comments`): missing or null fields are answered as `""` / `[]` / `0`, and `created_at` as `null` (no invented date; the frontend shows an empty date). Defaults are not written back. The first detail view or comment creates `view_count` / `comment_count` / `comments` through `$inc` / `$push` — **[Claude, convention — confirm]**. Left unhandled, Claude's proposal — **[Claude, convention — confirm]**: a counter or `comments` stored as an explicit `null` or a non-number/non-array (no such document is known; his create API never writes one) would make `$inc`/`$push` fail → `500`.
10. §5 extra codes: `405` → `METHOD_NOT_ALLOWED` (with the `Allow` header kept); any other non-contract status → `HTTP_<status>` — **[Claude, convention — confirm]**. Seen on the hooked app: `DELETE /api/posts` answers `Allow: POST`, not `GET, POST` — Starlette fills `Allow` from the first route that matches the path (his `POST /api/posts`, registered before the router). Left as is; the frontend and Agent never send it.
11. §5 `400` message format: `"<field>: <Korean phrase>"`, several joined by `"; "`; whole-body problems (no body, not JSON, not UTF-8) say `요청 본문`. Starlette's English default details ("Not Found", "Method Not Allowed") are replaced by Korean ("요청한 주소를 찾을 수 없어요", …) — **[Claude, convention — confirm]**.
12. §5 `500`: fixed message "서버에서 오류가 났어요. 잠시 뒤 다시 시도해 주세요", never the exception text (driver errors can carry the host/user). The traceback goes to the server terminal once, logged by uvicorn after Starlette re-raises — **[Claude, convention — confirm]**.
13. Frontend served same-origin by FastAPI `StaticFiles` from `board_api.mount_frontend(app, path)`, registered last. **Decided 12-11 evening: mounted at `/static`, his `GET /` Hello World route stays** — **[his]** ("stacic에 붙여줘", picking Claude's recommended option over removing `GET /` and mounting at `/`). Board screens open at `http://127.0.0.1:8000/static/`; all page links in `frontend/` are relative, so they stay under `/static/`, and `api.js` calls absolute `/api/...`. Because the mount is not at `/`, the `/`-mount side effects (wrong-method API requests answered `405` with `Allow: GET, HEAD`, trailing-slash API URLs answered `404`) do not apply.
14. Left as is, Claude's proposal — **[Claude, convention — confirm]**: `total` and `items` come from two queries, so a post written between them can make one response slightly inconsistent; `/docs` (OpenAPI) still lists FastAPI's automatic `422` although the server answers `400`.
