// 03 질문 작성
// API
//  - POST /api/posts  body { title, content, author } → 201 { _id }
//      · tags 도 함께 보낸다. 백엔드 모델에 tags 가 없으면 FastAPI(Pydantic)가 그냥 무시한다.
//  - [가정] POST /api/agent/check  body { title, content, tags } →
//      {
//        duplicate: { level: "high" | "low", message },        // 중복 가능성
//        related:   [{ _id, title, author, created_at }],      // 유사 글
//        suggested_title: "...",
//        suggested_tags:  ["OS", "Thread"],
//        tools: [{ name, summary }]                            // 사용한 도구 기록
//      }
//    ← 아직 없는 API. 생기면 CHECK_URL 과 응답 필드 이름만 맞추면 된다.
// 원칙: AI 는 제안만 하고, 반영과 저장은 사용자가 버튼으로 한다.

const CHECK_URL = "/api/agent/check";

const form = document.getElementById("write-form");
const titleEl = document.getElementById("title");
const authorEl = document.getElementById("author");
const contentEl = document.getElementById("content");
const tagsEl = document.getElementById("tags");
const checkBtn = document.getElementById("check-btn");
const checkResult = document.getElementById("check-result");
const checkBody = document.getElementById("check-body");
const saveBtn = document.getElementById("save-btn");
const saveError = document.getElementById("save-error");

let lastCheck = null; // 마지막 점검 결과
let beforeApply = null; // "반영 되돌리기"용 원래 값 { title, tags }

authorEl.value = localStorage.getItem("jk-author") || "";
// AI 도우미의 "새 글로 질문하기"에서 넘어온 질문을 제목에 채움
titleEl.value = new URLSearchParams(location.search).get("title") || "";

// ---------- AI 점검 ----------
function renderCheck(data) {
  const dup = data.duplicate || {};
  const related = Array.isArray(data.related) ? data.related : [];
  const suggestedTags = Array.isArray(data.suggested_tags) ? data.suggested_tags : [];
  const hasSuggestion = Boolean(data.suggested_title || suggestedTags.length);

  const dupHtml = dup.level === "high"
    ? `<div class="warn-box"><strong>중복 가능성이 높아요</strong>
         <p>${escapeHtml(dup.message || "기존 글을 확인한 뒤, 아직 해결되지 않은 부분을 질문해 보세요.")}</p></div>`
    : `<div class="ai-box" style="margin-bottom:12px"><p>${escapeHtml(dup.message || "비슷한 글이 많지 않아요. 그대로 올려도 좋아요.")}</p></div>`;

  const relatedHtml = related.length
    ? `<div class="source-list">${related.map((p, i) => sourceCard(p, i + 1)).join("")}</div>`
    : "";

  const suggestHtml = hasSuggestion
    ? `${data.suggested_title ? `<div class="suggest-title">추천 제목: ${escapeHtml(data.suggested_title)}</div>` : ""}
       ${suggestedTags.length ? `<div class="suggest-tags">추천 태그: ${suggestedTags.map(escapeHtml).join(", ")}</div>` : ""}`
    : "";

  checkBody.innerHTML = `
    ${dupHtml}
    ${relatedHtml}
    ${suggestHtml}
    <div class="btn-row">
      ${hasSuggestion ? `<button id="apply-btn" class="btn" type="button" style="min-width:164px">제목·태그 반영</button>
      <button id="undo-btn" class="btn" type="button" style="min-width:144px" ${beforeApply ? "" : "disabled"}>반영 되돌리기</button>` : ""}
      <button id="fold-btn" class="btn" type="button">결과 접기</button>
    </div>
    <button id="tool-toggle" class="btn btn-soft btn-block tool-toggle" type="button">사용한 도구 보기 / 접기</button>
    <div id="tool-log" class="hidden">${toolLogHtml(data.tools)}</div>`;

  checkResult.classList.remove("hidden");
  bindToggle(document.getElementById("tool-toggle"), document.getElementById("tool-log"));
  document.getElementById("fold-btn").addEventListener("click", () => checkResult.classList.add("hidden"));

  if (hasSuggestion) {
    const applyBtn = document.getElementById("apply-btn");
    const undoBtn = document.getElementById("undo-btn");
    applyBtn.addEventListener("click", () => {
      if (!beforeApply) beforeApply = { title: titleEl.value, tags: tagsEl.value };
      if (data.suggested_title) titleEl.value = data.suggested_title;
      if (suggestedTags.length) tagsEl.value = suggestedTags.join(", ");
      undoBtn.disabled = false;
    });
    undoBtn.addEventListener("click", () => {
      if (!beforeApply) return;
      titleEl.value = beforeApply.title;
      tagsEl.value = beforeApply.tags;
      beforeApply = null;
      undoBtn.disabled = true;
    });
  }
}

function renderCheckError(err) {
  // AI 점검 실패: 초안은 그대로, 재시도 또는 점검 없이 저장 가능
  const msg = err.status === 404 || err.status === 405
    ? "AI 점검 기능이 아직 준비 중이에요."
    : `AI 점검에 실패했어요. (${err.message})`;
  checkBody.innerHTML = `
    <div class="warn-box"><strong>${escapeHtml(msg)}</strong>
      <p>작성한 내용은 그대로 있어요. 다시 시도하거나 AI 점검 없이 저장할 수 있어요.</p></div>
    <div class="btn-row"><button id="check-retry" class="btn btn-soft" type="button">다시 시도</button></div>`;
  checkResult.classList.remove("hidden");
  document.getElementById("check-retry").addEventListener("click", runCheck);
}

async function runCheck() {
  const title = titleEl.value.trim();
  const content = contentEl.value.trim();
  if (!title && !content) {
    saveError.textContent = "점검하려면 제목이나 본문을 먼저 적어 주세요.";
    saveError.classList.remove("hidden");
    return;
  }
  saveError.classList.add("hidden");
  checkBtn.disabled = true;
  checkBtn.textContent = "점검 중…";
  checkResult.classList.remove("hidden");
  checkBody.innerHTML = `<p class="meta">비슷한 글과 제목·태그를 찾는 중이에요…</p>`;
  try {
    lastCheck = await api(CHECK_URL, {
      method: "POST",
      body: { title, content, tags: parseTags(tagsEl.value) },
    });
    renderCheck(lastCheck);
  } catch (err) {
    renderCheckError(err);
  } finally {
    checkBtn.disabled = false;
    checkBtn.textContent = "AI로 점검";
  }
}

checkBtn.addEventListener("click", runCheck);

// ---------- 저장 ----------
form.addEventListener("submit", async (e) => {
  e.preventDefault();
  const title = titleEl.value.trim();
  const author = authorEl.value.trim();
  const content = contentEl.value.trim();

  const missing = [];
  if (!title) missing.push("제목");
  if (!author) missing.push("작성자");
  if (!content) missing.push("본문");
  if (missing.length) {
    saveError.textContent = `${missing.join(", ")}을(를) 입력해 주세요.`;
    saveError.classList.remove("hidden");
    return;
  }

  saveBtn.disabled = true;
  saveBtn.textContent = "저장 중…";
  saveError.classList.add("hidden");
  try {
    const created = await api("/api/posts", {
      method: "POST",
      body: { title, author, content, tags: parseTags(tagsEl.value) },
    });
    localStorage.setItem("jk-author", author);
    // 저장 성공: 실제 저장한 게시글 상세로 이동
    location.href = PAGES.detail(created._id);
  } catch (err) {
    // 저장 실패: 입력과 선택한 제안은 그대로 두고 버튼 아래 오류 표시
    saveError.textContent = `저장하지 못했어요. ${err.message}`;
    saveError.classList.remove("hidden");
    saveBtn.disabled = false;
    saveBtn.textContent = "게시글 저장";
  }
});
