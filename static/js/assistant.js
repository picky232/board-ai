// 04 AI 도우미 (RAG 질의응답)
// [가정] POST /api/rag/ask  body { question } →
//   {
//     answer:  "본문 ... [1]",                          // [n] 은 sources 의 n번째 글
//     sources: [{ _id, title, author, created_at }],   // 근거로 쓴 게시글 (순서 = 번호)
//     headline: "한 줄 요약" (선택),
//     tools:   [{ name, summary }] (선택)               // 사용한 도구 기록
//   }
//   sources 가 비어 있으면 "근거 부족"으로 보고, 답을 보여 주지 않고 글쓰기로 안내한다.
// ← 아직 없는 API. 생기면 ASK_URL 과 응답 필드 이름만 맞추면 된다.

const ASK_URL = "/api/rag/ask";

const form = document.getElementById("ask-form");
const questionEl = document.getElementById("question");
const askBtn = document.getElementById("ask-btn");
const answerEl = document.getElementById("answer");

// "[1]" 같은 인용 번호를 강조. escape 한 뒤에 바꾸므로 안전하다.
function highlightCitations(text) {
  return escapeHtml(text).replace(/\[(\d+)\]/g, '<span class="cite">[$1]</span>');
}

function writeUrl(question) {
  return `${PAGES.write}?title=${encodeURIComponent(question)}`;
}

function renderAnswer(question, data) {
  const sources = Array.isArray(data.sources) ? data.sources : [];

  // 근거 부족: 답을 지어내지 않고 안내 + 글쓰기 진입
  if (!sources.length) {
    answerEl.innerHTML = `
      <div class="ai-label">AI 답변</div>
      <p class="answer-headline">관련 게시글을 찾지 못했어요.</p>
      <p class="answer-text">게시판에 근거가 될 글이 없어서 답변을 만들지 않았어요. 새 글로 질문을 남겨 보세요.</p>
      <div class="btn-row">
        <button id="again-btn" class="btn" type="button">다시 질문</button>
        <a class="btn btn-soft" href="${writeUrl(question)}">새 글로 질문하기</a>
      </div>`;
    document.getElementById("again-btn").addEventListener("click", () => questionEl.focus());
    return;
  }

  answerEl.innerHTML = `
    <div class="ai-label">AI 답변</div>
    ${data.headline ? `<p class="answer-headline">${escapeHtml(data.headline)}</p>` : ""}
    <p class="answer-text">${highlightCitations(data.answer || "")}</p>
    <p class="sources-title">참고 게시글 ${sources.length}개</p>
    <div class="source-list">${sources.map((p, i) => sourceCard(p, i + 1)).join("")}</div>
    <p class="ai-note">AI 생성 결과는 원문과 함께 확인해 주세요.</p>
    <button id="tool-toggle" class="btn btn-soft btn-block tool-toggle" type="button">사용한 도구 보기 / 접기</button>
    <div id="tool-log" class="hidden">${toolLogHtml(data.tools)}</div>
    <div class="btn-row">
      <button id="again-btn" class="btn" type="button">다시 질문</button>
      <a class="btn btn-soft" href="${writeUrl(question)}">새 글로 질문하기</a>
    </div>`;
  bindToggle(document.getElementById("tool-toggle"), document.getElementById("tool-log"));
  document.getElementById("again-btn").addEventListener("click", () => {
    questionEl.select();
    questionEl.focus();
  });
}

function renderError(err) {
  // 오류: 질문은 입력창에 그대로 두고 재시도 버튼 제공
  const msg = err.status === 404 || err.status === 405
    ? "AI 도우미가 아직 준비 중이에요."
    : `답변을 받지 못했어요. (${err.message})`;
  answerEl.innerHTML = `
    <div class="ai-label">AI 답변</div>
    <p class="answer-text">${escapeHtml(msg)}</p>
    <div class="btn-row"><button id="retry-btn" class="btn btn-soft" type="button">다시 시도</button></div>`;
  document.getElementById("retry-btn").addEventListener("click", ask);
}

async function ask() {
  const question = questionEl.value.trim();
  if (!question) {
    questionEl.focus();
    return;
  }
  askBtn.disabled = true;
  askBtn.textContent = "답변 중…";
  answerEl.classList.remove("hidden");
  answerEl.innerHTML = `<div class="ai-label">AI 답변</div><p class="meta">게시글에서 근거를 찾고 있어요…</p>`;
  try {
    const data = await api(ASK_URL, { method: "POST", body: { question } });
    renderAnswer(question, data);
  } catch (err) {
    renderError(err);
  } finally {
    askBtn.disabled = false;
    askBtn.textContent = "질문하기";
  }
}

form.addEventListener("submit", (e) => {
  e.preventDefault();
  ask();
});
