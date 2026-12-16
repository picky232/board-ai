"""MCP 클라이언트 없이 세 도구를 직접 불러 오류 규약을 확인한다."""
from ai.mcp.server import search_posts, get_post, detect_duplicate

# (설명, 도구, 인자, 기대 오류 코드 또는 None=성공)
CASES = [
    ("정상 검색", search_posts, {"query": "프로세스와 스레드 차이"}, None),
    ("빈 query", search_posts, {"query": "   "}, "INVALID_INPUT"),
    ("limit 0", search_posts, {"query": "스레드", "limit": 0}, "INVALID_INPUT"),
    ("잘못된 id", get_post, {"post_id": "abc"}, "INVALID_INPUT"),
    ("없는 id", get_post, {"post_id": "0" * 24}, "NOT_FOUND"),
    ("빈 제목", detect_duplicate, {"title": "", "content": "본문"}, "INVALID_INPUT"),
    ("중복 확인", detect_duplicate,
     {"title": "프로세스와 스레드 차이가 뭔가요?", "content": "둘의 메모리 공유 방식이 헷갈립니다."}, None),
]

failed = 0
for desc, tool, kwargs, expected in CASES:
    res = tool(**kwargs)
    got = None if res["ok"] else res["error"]["code"]
    mark = "PASS" if got == expected else "FAIL"
    failed += mark == "FAIL"
    print(f"[{mark}] {desc}: 기대={expected} 실제={got}")

print(f"\n{len(CASES) - failed}/{len(CASES)} 통과")
raise SystemExit(1 if failed else 0)