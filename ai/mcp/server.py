import functools, inspect, json, logging, sys, time

from mcp.server.fastmcp import FastMCP
from bson import ObjectId
from app.db.client import posts, comments
from ai.rag.search import search
from ai.rag.answer import MIN_SCORE
from ai.llm import chat
from ai.mcp.errors import ToolError, InvalidInput, NotFound, Upstream, INTERNAL

mcp = FastMCP("board-tools")

# stdio MCP에서는 stdout이 프로토콜 통로다. 로그는 반드시 stderr로.
# MCP Server용 도구 호출만 기록하는 전용 로거
logger = logging.getLogger("board-tools")
_handler = logging.StreamHandler(sys.stderr)
_handler.setFormatter(logging.Formatter("%(message)s")) # JSON 한 줄만 찍기
logger.addHandler(_handler)
logger.setLevel(logging.INFO)
logger.propagate = False # 루트 Logger에도 handler가 있으면 두 번 찍히는 것 방지

SURE_DUPLICATE = 0.85
MAYBE_DUPLICATE = 0.70
MAX_LIMIT = 10
MAX_QUERY_LEN = 500
MAX_TITLE_LEN = 200
MAX_CONTENT_LEN = 5000

# 로그 헬퍼 함수
def _short(value, n: int = 100):
    """로그에 긴 본문이 통째로 들어가지 않게 자른다."""
    if isinstance(value, str) and len(value) > n:
        return value[:n] + "..."
    return value

def _summarize(data):
    """결과 전체 대신 요약만 남긴다 (ADR-010 7번)."""
    if isinstance(data, list):
        return {"count": len(data)}
    if isinstance(data, dict):
        s = {k: data[k] for k in ("post_id", "is_duplicate") if k in data}
        for k in ("similar_posts", "unchecked_posts"):
            if k in data:
                s[k + "_count"] = len(data[k])
        return s
    return None

# 데코레이터: try/except + 시간 + 로그를 한 곳에
def safe_tool(fn):
    sig = inspect.signature(fn)

    @functools.wraps(fn)
    def wrapper(*args, **kwargs):
        bound = sig.bind(*args, **kwargs)
        bound.apply_defaults()
        log = {
            "tool": fn.__name__,
            "args": {k: _short(v) for k, v in bound.arguments.items()},
        }
        start = time.perf_counter()
        try:
            data = fn(*args, **kwargs)
            log.update(ok=True, result=_summarize(data))
            return {"ok": True, "data": data}
        except ToolError as e:
            error = {"code": e.code, "reason": e.reason}
            log.update(ok=False, error=error)
            return {"ok": False, "error": error}
        except Exception:
            logger.exception("unexpected error in %s", fn.__name__)  # 스택은 로그에만
            error = {"code": INTERNAL, "reason": "도구 내부 오류가 발생했습니다."}
            log.update(ok=False, error=error)
            return {"ok": False, "error": error}
        finally:
            log["duration_ms"] = round((time.perf_counter() - start) * 1000, 1)
            logger.info(json.dumps(log, ensure_ascii=False, default=str))

    # MCP에는 "dict(envelope)를 돌려준다"고 알려야 한다.
    wrapper.__signature__ = sig.replace(return_annotation=dict)
    return wrapper

# 검증 헬퍼 함수
def _require_text(name: str, value: str, max_len: int) -> str:
    value = value.strip()
    if not value:
        raise InvalidInput(f"{name} 값이 비어 있습니다.")
    if len(value) > max_len:
        raise InvalidInput(f"{name} 길이는 {max_len}자 이하여야 합니다. (받은 길이: {len(value)})")
    return value

# 안쪽 함수: 실제 함수 내용. 성공이면 값, 실패면 raise
def _search_posts(query: str, limit: int) -> list[dict]:
    try:
        results = search(query, limit * 2)
    except Exception as e:
        raise Upstream(f"벡터 검색 실패: {type(e).__name__}") from e

    seen = set()
    found = []
    for r in results:
        if r["score"] < MIN_SCORE:
            break
        if r["post_id"] in seen:
            continue
        seen.add(r["post_id"])
        found.append({"post_id": r["post_id"], "title": r["title"], "score": round(r["score"], 3)})
        if len(found) == limit:
            break
    return found


def _get_post(post_id: str) -> dict:
    try:
        post = posts.find_one({"_id": ObjectId(post_id)})
    except Exception as e:
        raise Upstream(f"글 조회 실패: {type(e).__name__}") from e
    if post is None:
        raise NotFound(f"post_id {post_id} 글이 없습니다.")

    try:
        cmts = list(comments.find({"post_id": post["_id"]}))
    except Exception as e:
        raise Upstream(f"댓글 조회 실패: {type(e).__name__}") from e

    return {
        "post_id": str(post["_id"]),
        "title": post["title"],
        "content": post["content"],
        "tags": post.get("tags", []),
        "comments": [c["content"] for c in cmts],
    }


def is_same_question(title: str, content: str, existing: dict) -> bool:
    prompt = (
        "기존 글을 읽으면 새 글이 궁금해하는 내용의 대부분이 해결되는지 판단하세요.\n"
        "주제나 키워드만 겹치고 답이 되지 않으면 '아니오'입니다.\n"
        "'예' 또는 '아니오' 한 단어로만 답하도록 하세요.\n\n"
        f"[새 글]\n제목: {title}\n본문: {content[:1500]}\n\n"
        f"[기존 글]\n제목: {existing['title']}\n본문: {existing['content'][:1500]}"
    )
    try:
        answer = chat(prompt)
    except Exception as e:
        raise Upstream(f"LLM 판정 실패: {type(e).__name__}") from e
    return (answer or "").strip().startswith("예")


def _detect_duplicate(title: str, content: str) -> dict:
    candidates = _search_posts(f"{title}\n{content}", limit=3)
    similar = []
    unchecked = []  # 판정하지 못한 후보. 조용히 버리지 않고 남긴다.
    for c in candidates:
        if c["score"] >= SURE_DUPLICATE:
            similar.append({**c, "decided_by": "score"})
        elif c["score"] >= MAYBE_DUPLICATE:
            try:
                existing = _get_post(c["post_id"])
                same = is_same_question(title, content, existing)
            except ToolError as e:
                unchecked.append({**c, "error": {"code": e.code, "reason": e.reason}})
                continue
            if same:
                similar.append({**c, "decided_by": "llm"})
    return {
        "is_duplicate": len(similar) > 0,
        "similar_posts": similar,
        "unchecked_posts": unchecked,
    }

# 겉 도구: MCP에 노출. 입력 검증 후 안쪽 함수 호출
@mcp.tool()
@safe_tool
def search_posts(query: str, limit: int = 5) -> list[dict]:
    """
    질문과 의미가 비슷한 게시글을 찾을 때 사용합니다. 글의 id와 제목, 유사도 점수를 돌려줍니다. 본문이 필요하면 get_post를 쓰세요.
    limit은 1~10입니다. 결과는 {ok, data} 또는 {ok: false, error: {code, reason}}입니다.
    """
    query = _require_text("query", query, MAX_QUERY_LEN)
    if not 1 <= limit <= MAX_LIMIT:
        raise InvalidInput(f"limit은 1~{MAX_LIMIT} 사이여야 합니다. (받은 값: {limit})")
    return _search_posts(query, limit)


@mcp.tool()
@safe_tool
def get_post(post_id: str) -> dict:
    """
    search_posts로 찾은 글의 본문, 태그, 댓글 전체가 필요할 때 사용합니다. post_id는 search_posts가 돌려준 값을 넣으세요.
    결과는 {ok, data} 또는 {ok: false, error: {code, reason}}입니다.
    """
    post_id = post_id.strip()
    if not ObjectId.is_valid(post_id):
        raise InvalidInput(f"post_id 형식이 올바르지 않습니다. (24자리 16진수, 받은 값: {post_id!r})")
    return _get_post(post_id)


@mcp.tool()
@safe_tool
def detect_duplicate(title: str, content: str) -> dict:
    """새 글 저장 전 같은 질문이 있는지 확인. is_duplicate, 기존 글 목록(id, 제목, 점수, 판단 근거), 판정 못 한 후보(unchecked_posts) 반환. 저장을 막지 않음."""
    title = _require_text("title", title, MAX_TITLE_LEN)
    content = _require_text("content", content, MAX_CONTENT_LEN)
    return _detect_duplicate(title, content)


if __name__ == "__main__":
    mcp.run()