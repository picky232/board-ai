from mcp.server.fastmcp import FastMCP # MCP SDK에서 서버를 쉽게 만드는 도구 상자를 가져온다.
from bson import ObjectId
from bson.errors import InvalidId
from app.db.client import posts, comments
from ai.rag.search import search
from ai.rag.answer import MIN_SCORE
from ai.llm import chat

# MCP 서버 생성(클라이언트에게 보이는 서버 이름 "board-tools")
mcp = FastMCP("board-tools")

# 중복 유사도 점수 문턱
SURE_DUPLICATE = 0.85 # 이 이상이면 바로 중복
MAYBE_DUPLICATE = 0.70 # 이 미만이면 바로 아님, 그 사이는 LLM이 판정

def is_same_question(title: str, content: str, existing: dict) -> bool:
    prompt = (
        "기존 글을 읽으면 새 글이 궁금해하는 내용의 대부분이 해결되는지 판단하세요.\n"
        "주제나 키워드만 겹치고 답이 되지 않으면 '아니오'입니다.\n"
        "'예' 또는 '아니오' 한 단어로만 답하도록 하세요.\n\n"
        f"[새 글]\n제목: {title}\n본문: {content[:1500]}\n\n"
        f"[기존 글]\n제목: {existing['title']}\n본문: {existing['content'][:1500]}"      
    )
    return chat(prompt).strip().startswith("예")

@mcp.tool() # "이건 도구"라는 이름표를 붙이는 코드
def search_posts(query: str, limit: int=5) -> list[dict]:
    # DocString - 도구 사용 설명서: MCP가 이 글을 도구 설명으로 LLM에게 보여준다. LLM은 코드를 못 보고 이 설명만 읽고 도구를 고른다.
    """
        질문과 의미가 비슷한 게시글을 찾을 때 사용합니다. 글의 id와 제목, 유사도 점수를 돌려줍니다. 본문이 필요하면 get_post를 쓰세요.
    """
    results = search(query, limit*2)
    seen = set()
    posts = []
    for r in results:
        if r["score"] < MIN_SCORE:
            break
        if r["post_id"] in seen:
            continue
        seen.add(r["post_id"])
        posts.append({"post_id": r["post_id"], "title": r["title"], "score": round(r["score"], 3)})
        if len(posts) == limit:
            break

    return posts

@mcp.tool()
def get_post(post_id: str) -> dict:
    """
        search_posts로 찾은 글의 본문, 태그, 댓글 전체가 필요할 때 사용합니다. post_id는 search_posts가 돌려준 값을 넣으세요.
    """
    try:
        oid = ObjectId(post_id)  
    except InvalidId:
        return {"error": "올바르지 않은 글 id이에요."}
    post = posts.find_one({"_id": oid})          # ③ 문자열 → ObjectId
    if post is None:
        return {"error": "글을 찾을 수 없어요"}
    cmts = comments.find({"post_id": post["_id"]})
    return {
        "post_id": str(post["_id"]),
        "title": post["title"],
        "content": post["content"],
        "tags": post.get("tags", []),
        "comments": [c["content"] for c in cmts],     # ④ 댓글 본문 필드 이름
    }

@mcp.tool()
def detect_duplicate(title: str, content: str) -> dict:
    """새 글 저장 전 같은 질문이 있는지 확인. is_duplicate와 기존 글 목록(id, 제목, 점수, 판단 근거) 반환. 저장을 막지 않음."""
    draft = f"{title}\n{content}"
    candidates = search_posts(draft, limit=3)
    similar = []
    for c in candidates:
        if c["score"] >= SURE_DUPLICATE:
            similar.append({**c, "decided_by": "score"})
        elif c["score"] >= MAYBE_DUPLICATE:
            existing = get_post(c["post_id"])
            if "error" in existing:
                continue
            try:
                same = is_same_question(title, content, existing)
            except Exception:
                continue
            if same:
                similar.append({**c, "decided_by": "llm"})
    return {"is_duplicate": len(similar) > 0, "similar_posts": similar}

if __name__ == "__main__": # "이 파일을 직접 실행했을 때:만이라는 의미의 코드
    mcp.run()