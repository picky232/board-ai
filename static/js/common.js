// 모든 화면이 함께 쓰는 도우미 함수 모음.
// 각 HTML 은 이 파일을 먼저 불러오고, 그다음 화면별 JS 를 불러온다.

// 화면 주소. FastAPI 가 static 폴더를 /static 으로 mount 하므로 앞에 /static 이 붙는다.
const PAGES = {
  list: "/static/index.html",
  detail: (id) => `/static/post.html?id=${encodeURIComponent(id)}`,
  write: "/static/write.html",
  assistant: "/static/assistant.html",
};

// 상단 메뉴. body 의 data-page 값으로 현재 메뉴를 강조한다.
function renderHeader() {
  const current = document.body.dataset.page;
  const items = [
    ["list", "게시글", PAGES.list],
    ["assistant", "AI 도우미", PAGES.assistant],
    ["write", "글쓰기", PAGES.write],
  ];
  const nav = items
    .map(([key, label, href]) =>
      `<a href="${href}" class="${key === current ? "active" : ""}">${label}</a>`)
    .join("");
  const header = document.createElement("header");
  header.className = "site-header";
  header.innerHTML = `
    <div class="container">
      <a class="logo" href="${PAGES.list}">Jungle Knowledge</a>
      <nav class="nav">${nav}</nav>
    </div>`;
  document.body.prepend(header);
}

// fetch 감싸기: JSON 을 주고받고, 실패하면 서버의 detail 메시지를 담아 에러를 던진다.
async function api(path, options = {}) {
  const init = { method: options.method || "GET", headers: {} };
  if (options.body !== undefined) {
    init.headers["Content-Type"] = "application/json";
    init.body = JSON.stringify(options.body);
  }
  const res = await fetch(path, init);
  let data = null;
  try { data = await res.json(); } catch (_) { /* 본문이 비어 있을 수 있음 */ }
  if (!res.ok) {
    const detail = data && data.detail;
    const message = typeof detail === "string" ? detail : `요청에 실패했어요 (${res.status})`;
    const err = new Error(message);
    err.status = res.status;
    throw err;
  }
  return data;
}

// 사용자 입력을 innerHTML 에 넣기 전에 반드시 거치는 함수 (XSS 방지).
function escapeHtml(value) {
  return String(value ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

// "2026-12-11T10:42:00" → "2026.12.11"
function formatDate(value) {
  const d = new Date(value);
  if (!value || Number.isNaN(d.getTime())) return "";
  const p = (n) => String(n).padStart(2, "0");
  return `${d.getFullYear()}.${p(d.getMonth() + 1)}.${p(d.getDate())}`;
}

// 댓글용: "12.11 10:42"
function formatDateTime(value) {
  const d = new Date(value);
  if (!value || Number.isNaN(d.getTime())) return "";
  const p = (n) => String(n).padStart(2, "0");
  return `${p(d.getMonth() + 1)}.${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`;
}

// "OS, Thread" → ["OS", "Thread"]
function parseTags(text) {
  return String(text || "")
    .split(",")
    .map((t) => t.trim())
    .filter(Boolean);
}

// 태그 배열을 "OS · Thread" 로. 태그가 없으면 빈 문자열.
function tagsLine(tags) {
  return Array.isArray(tags) && tags.length ? tags.map(escapeHtml).join(" · ") : "";
}

// 출처/관련 글 카드 (03 작성, 04 AI 도우미 공통)
function sourceCard(post, index) {
  const meta = [post.author, formatDate(post.created_at)].filter(Boolean).map(escapeHtml).join(" · ");
  return `
    <a class="source" href="${PAGES.detail(post._id)}">
      <span class="source-num">${index}</span>
      <span>
        <div class="source-title">${escapeHtml(post.title)}</div>
        <div class="meta">${meta}</div>
      </span>
    </a>`;
}

// "사용한 도구" 기록. tools = [{ name, input, output }] 형태를 가정.
function toolLogHtml(tools) {
  if (!Array.isArray(tools) || !tools.length) {
    return `<div class="tool-log meta">사용한 도구 기록이 없어요.</div>`;
  }
  const items = tools
    .map((t) => {
      const summary = t.summary || t.output_summary || "";
      return `<li><code>${escapeHtml(t.name)}</code>${summary ? " · " + escapeHtml(summary) : ""}</li>`;
    })
    .join("");
  return `<div class="tool-log"><ol>${items}</ol></div>`;
}

// 보기 / 접기 버튼 연결
function bindToggle(button, target) {
  button.addEventListener("click", () => target.classList.toggle("hidden"));
}

document.addEventListener("DOMContentLoaded", renderHeader);
