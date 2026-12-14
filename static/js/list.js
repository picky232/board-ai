// 01 게시글 목록
// API: GET /api/posts → [{ _id, title, author, created_at }] (최신순)
//  - tags, comment_count 는 아직 응답에 없어서, 들어오면 그때 표시된다.
//  - 검색은 목록 응답 안에서 브라우저가 거른다 (현재 응답에 본문이 없어 제목·작성자만 대상).

const listEl = document.getElementById("post-list");
const countEl = document.getElementById("post-count");
const searchForm = document.getElementById("search-form");
const searchInput = document.getElementById("search-input");

let allPosts = [];

function postItemHtml(post) {
  const meta = [post.author, formatDate(post.created_at)];
  if (typeof post.comment_count === "number") meta.push(`댓글 ${post.comment_count}`);
  const tags = tagsLine(post.tags);
  return `
    <a class="post-item" href="${PAGES.detail(post._id)}">
      <h3>${escapeHtml(post.title)}</h3>
      ${tags ? `<div class="tags">${tags}</div>` : ""}
      <div class="meta">${meta.filter(Boolean).map(escapeHtml).join(" · ")}</div>
    </a>`;
}

function render(posts, keyword) {
  if (keyword) {
    countEl.textContent = `"${keyword}" 검색 결과 ${posts.length}개`;
  } else {
    countEl.textContent = `전체 게시글 ${posts.length}개`;
  }

  if (!posts.length) {
    listEl.innerHTML = keyword
      ? `<div class="state">검색 결과가 없어요.<br><a class="btn btn-soft" href="${PAGES.write}">새 질문 작성</a></div>`
      : `<div class="state">아직 게시글이 없어요.<br><a class="btn btn-soft" href="${PAGES.write}">첫 질문 작성</a></div>`;
    return;
  }
  listEl.innerHTML = posts.map(postItemHtml).join("");
}

function applySearch() {
  const keyword = searchInput.value.trim();
  const q = keyword.toLowerCase();
  const filtered = q
    ? allPosts.filter((p) =>
        [p.title, p.author, p.content, ...(p.tags || [])]
          .filter(Boolean)
          .some((v) => String(v).toLowerCase().includes(q)))
    : allPosts;
  render(filtered, keyword);
}

async function load() {
  listEl.innerHTML = `<div class="state">불러오는 중…</div>`;
  try {
    allPosts = await api("/api/posts");
    applySearch();
  } catch (err) {
    countEl.textContent = "";
    listEl.innerHTML = `
      <div class="state">
        게시글을 불러오지 못했어요. (${escapeHtml(err.message)})<br>
        <button class="btn btn-soft" id="retry-btn" type="button">다시 시도</button>
      </div>`;
    document.getElementById("retry-btn").addEventListener("click", load);
  }
}

searchForm.addEventListener("submit", (e) => {
  e.preventDefault();
  applySearch();
});

load();
