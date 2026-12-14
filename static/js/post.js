// 02 게시글 상세
// API
//  - GET  /api/posts/{id}           → { _id, title, author, content, created_at, comments: [...] } / 없으면 404
//  - POST /api/posts/{id}/comments  body { author, content } → 201 { _id }
//  - [가정] POST /api/posts/{id}/summary → { summary }   ← 아직 없는 API. 생기면 주소만 맞추면 된다.

const SUMMARY_URL = (id) => `/api/posts/${encodeURIComponent(id)}/summary`;

const postId = new URLSearchParams(location.search).get("id");

const stateEl = document.getElementById("post-state");
const viewEl = document.getElementById("post-view");
const commentListEl = document.getElementById("comment-list");
const commentTitleEl = document.getElementById("comment-title");
const commentForm = document.getElementById("comment-form");
const commentAuthor = document.getElementById("comment-author");
const commentContent = document.getElementById("comment-content");
const commentSubmit = document.getElementById("comment-submit");
const commentError = document.getElementById("comment-error");

const summaryToggle = document.getElementById("summary-toggle");
const summaryBox = document.getElementById("summary-box");
const summaryText = document.getElementById("summary-text");
const summaryRetry = document.getElementById("summary-retry");
let summaryLoaded = false;

function showState(html) {
  viewEl.classList.add("hidden");
  stateEl.classList.remove("hidden");
  stateEl.innerHTML = html;
}

function renderPost(post) {
  document.title = `${post.title} · Jungle Knowledge`;
  document.getElementById("post-title").textContent = post.title;
  const tags = Array.isArray(post.tags) && post.tags.length ? post.tags.join(", ") : "";
  document.getElementById("post-meta").textContent =
    [post.author, formatDate(post.created_at), tags].filter(Boolean).join(" · ");
  document.getElementById("post-content").textContent = post.content;
  renderComments(post.comments || []);
  stateEl.classList.add("hidden");
  viewEl.classList.remove("hidden");
}

function renderComments(comments) {
  commentTitleEl.textContent = `댓글 ${comments.length}`;
  commentListEl.innerHTML = comments.length
    ? comments
        .map((c) => `
          <div class="comment">
            <div class="meta">${escapeHtml(c.author)} · ${escapeHtml(formatDateTime(c.created_at))}</div>
            <p>${escapeHtml(c.content)}</p>
          </div>`)
        .join("")
    : `<div class="state">아직 댓글이 없어요. 첫 댓글을 남겨 보세요.</div>`;
}

async function loadPost() {
  if (!postId) {
    showState(`게시글 주소가 올바르지 않아요.<br><a class="btn btn-soft" href="${PAGES.list}">목록으로</a>`);
    return null;
  }
  try {
    const post = await api(`/api/posts/${encodeURIComponent(postId)}`);
    renderPost(post);
    return post;
  } catch (err) {
    if (err.status === 404) {
      showState(`게시글을 찾을 수 없어요.<br><a class="btn btn-soft" href="${PAGES.list}">목록으로</a>`);
    } else {
      showState(`게시글을 불러오지 못했어요. (${escapeHtml(err.message)})<br>
        <button class="btn btn-soft" type="button" onclick="loadPost()">다시 시도</button>`);
    }
    return null;
  }
}

// ---------- 댓글 저장 ----------
commentForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  const author = commentAuthor.value.trim();
  const content = commentContent.value.trim();
  if (!author || !content) {
    commentError.textContent = "작성자와 댓글을 모두 입력해 주세요.";
    commentError.classList.remove("hidden");
    return;
  }

  commentSubmit.disabled = true;
  commentSubmit.textContent = "저장 중…";
  commentError.classList.add("hidden");
  try {
    await api(`/api/posts/${encodeURIComponent(postId)}/comments`, {
      method: "POST",
      body: { author, content },
    });
    commentContent.value = ""; // 작성자는 남겨 두어 연속 작성이 편하게
    localStorage.setItem("jk-author", author);
    await loadPost();          // 서버 기준 댓글 목록으로 다시 그림
    summaryLoaded = false;     // 댓글이 바뀌었으니 다음에 요약을 새로 받음
  } catch (err) {
    // 저장 실패: 입력 내용은 그대로 두고 버튼 아래 오류 표시
    commentError.textContent = `댓글을 저장하지 못했어요. ${err.message}`;
    commentError.classList.remove("hidden");
  } finally {
    commentSubmit.disabled = false;
    commentSubmit.textContent = "댓글 저장";
  }
});

// ---------- AI 요약 ----------
async function loadSummary() {
  summaryText.textContent = "본문과 댓글을 요약하는 중…";
  summaryRetry.classList.add("hidden");
  try {
    const data = await api(SUMMARY_URL(postId), { method: "POST" });
    summaryText.textContent = data.summary || "요약할 내용이 없어요.";
    summaryLoaded = true;
  } catch (err) {
    // 요약 실패: 본문과 댓글은 그대로, 요약 영역에서만 재시도
    summaryText.textContent = err.status === 404 || err.status === 405
      ? "요약 기능이 아직 준비 중이에요."
      : `요약을 불러오지 못했어요. (${err.message})`;
    summaryRetry.classList.remove("hidden");
  }
}

summaryToggle.addEventListener("click", () => {
  const opening = summaryBox.classList.contains("hidden");
  summaryBox.classList.toggle("hidden");
  if (opening && !summaryLoaded) loadSummary();
});
summaryRetry.addEventListener("click", loadSummary);

commentAuthor.value = localStorage.getItem("jk-author") || "";
loadPost();
