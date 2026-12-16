// api.js — 네 화면이 같이 쓰는 fetch 도우미와 에러 처리, 작은 화면 도우미를 모아 둔 파일이에요.
//
// 주소 규칙:
// - API 호출은 "/api/..." 처럼 루트부터 쓰는 주소예요. 프론트를 FastAPI가 같은 서버(same-origin)에서
//   내려주기 때문에, 호스트 이름 없이 써도 같은 서버로 가요.
// - 화면끼리의 링크(post.html, write.html …)는 상대 주소라서, 프론트가 "/"에 붙든 "/static/"에 붙든 그대로 동작해요.
//
// 응답 모양은 api-design.md를 그대로 따라요. (§8 RAG 질문은 아직 제안 단계예요) 에러 본문은 §5 {"error": {"code", "message"}} 모양이에요.

// 서버 요청이 실패했을 때 던지는 에러예요.
// - status: HTTP 상태 코드 (서버까지 못 갔으면 0)
// - code:   서버가 준 error.code (VALIDATION_ERROR, NOT_FOUND, INTERNAL_ERROR), 없으면 null
class ApiError extends Error {
  constructor(message, status, code) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

// 서버까지 아예 못 갔을 때(서버 꺼짐, 네트워크 끊김) 보여 줄 문구예요.
const NETWORK_ERROR_MESSAGE =
  "서버에 연결하지 못했어요. 서버가 켜져 있는지, 네트워크가 연결돼 있는지 확인해 주세요.";

// 서버가 §5 모양이 아닌 에러를 줄 때 쓰는 기본 문구예요.
// 예: 예외 처리기를 붙이기 전의 FastAPI 기본 422 {"detail": [...]}, 글자만 있는 500 "Internal Server Error"
function fallbackMessage(status) {
  if (status === 400 || status === 422) return `입력값을 다시 확인해 주세요. (HTTP ${status})`;
  if (status === 404) return "요청한 내용을 찾을 수 없어요. (HTTP 404)";
  if (status >= 500) return `서버에서 오류가 났어요. 잠시 뒤 다시 시도해 주세요. (HTTP ${status})`;
  return `요청이 실패했어요. (HTTP ${status})`;
}

// 모든 API 호출이 지나가는 함수예요.
// 성공(2xx)이면 JSON을 해석한 값을 돌려주고, 실패면 ApiError를 던져요.
async function apiRequest(path, options = {}) {
  let res;
  try {
    res = await fetch(path, {
      ...options,
      headers: { "Content-Type": "application/json", ...(options.headers || {}) },
    });
  } catch (e) {
    // fetch 자체가 거절됨 = 응답을 하나도 못 받음 → 네트워크 실패예요.
    throw new ApiError(NETWORK_ERROR_MESSAGE, 0, "NETWORK_ERROR");
  }

  // 본문을 먼저 글자로 읽고, JSON이면 해석해요. (500은 JSON이 아닐 수도 있어서 바로 res.json()을 안 써요)
  const text = await res.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch (e) {
      data = null;
    }
  }

  if (!res.ok) {
    const err = data && data.error;
    if (err && typeof err.message === "string") {
      throw new ApiError(err.message, res.status, err.code || null); // §5 모양이에요.
    }
    throw new ApiError(fallbackMessage(res.status), res.status, null); // §5가 아닌 모양이에요.
  }
  return data;
}

// ---- 게시판 API 4개 (api-design §1~§4) ----

// §1 글 목록: { items, page, size, total }
function fetchPosts(page, size) {
  const query = new URLSearchParams({ page: String(page), size: String(size) });
  return apiRequest(`/api/posts?${query}`);
}

// §2 글 상세: 글 하나 (body, comments 포함). 부를 때마다 서버에서 view_count가 1 올라요.
function fetchPost(id) {
  return apiRequest(`/api/posts/${encodeURIComponent(id)}`);
}

// §3 글 쓰기: { title, body, author, tags } → 201 + 새 글 전체
function createPost(post) {
  return apiRequest("/api/posts", { method: "POST", body: JSON.stringify(post) });
}

// §4 댓글 쓰기: { author, body } → 201 + 새 댓글 하나만
function createComment(postId, comment) {
  return apiRequest(`/api/posts/${encodeURIComponent(postId)}/comments`, {
    method: "POST",
    body: JSON.stringify(comment),
  });
}

// ---- RAG 질문 API (api-design §8, 제안 단계) ----

// §8 질문: { question } → { answer, references: [{ id, title }] }
function askRag(question) {
  return apiRequest("/api/rag/ask", { method: "POST", body: JSON.stringify({ question }) });
}

// ---- Agent API (api-design §9) ----

// §9 Agent: { request } → { type, answer, tools_used, steps }
// Gemini를 4~5번 불러서 1~2분쯤 걸려요 (12-16 Atlas 서버에서 잰 값: 99초. 도구 실행은 다 합쳐 0.1초 정도고 대부분 Gemini 시간이에요).
function runAgent(request) {
  return apiRequest("/api/agent/run", { method: "POST", body: JSON.stringify({ request }) });
}

// ---- 화면 도우미 ----

// "2026-08-05T09:30:00" → "2026-08-05 09:30"
// 시간대 계산은 하지 않고 서버가 준 글자를 그대로 잘라서 보여 줘요.
function formatDate(iso) {
  if (typeof iso !== "string") return "";
  return iso.slice(0, 16).replace("T", " ");
}

// 요소를 만들고 글자를 textContent로 넣어요.
// innerHTML을 안 쓰는 이유: 글 본문에 "<script>" 같은 글자가 있어도 태그로 실행되지 않고 글자 그대로 보이게 하려고요.
function makeEl(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

// 태그 배열 → <ul class="tags"><li class="tag">…</li></ul>
function renderTags(tags) {
  const list = makeEl("ul", "tags");
  (tags || []).forEach((tag) => list.append(makeEl("li", "tag", tag)));
  return list;
}

// 안내/에러 상자에 문구를 보여 줘요. kind: "info" | "error"
function showMessage(box, text, kind = "info") {
  box.textContent = text;
  box.className = `notice ${kind}`;
  box.hidden = false;
}

function hideMessage(box) {
  box.hidden = true;
  box.textContent = "";
}
