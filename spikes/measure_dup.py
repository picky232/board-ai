import json
from ai.mcp.server import detect_duplicate

posts = json.load(open("seed/posts.json", encoding="utf-8"))

CASES = [  # (넣는 글, 쌍둥이, 주제만 같은 글들)
    (15, 19, [32, 16, 18]),
    (19, 15, [32, 16, 18]),
    (0, 4, [1, 30]),
    (5, 9, [6, 7]),
]

for src, twin, others in CASES:
    p = posts[src]
    result = detect_duplicate(p["title"], p["content"])
    found = [s["title"] for s in result["similar_posts"]]

    print(f"\n▶ [{src}] {p['title']}")
    for s in result["similar_posts"]:
        mark = "(자기 자신)" if s["title"] == p["title"] else ""
        print(f"  {s['score']:.3f}  {s['decided_by']:5}  {s['title']} {mark}")

    twin_ok = posts[twin]["title"] in found
    wrong = [o for o in others if posts[o]["title"] in found]
    print(f"  → 쌍둥이 [{twin}] {'✅ 잡힘' if twin_ok else '❌ 놓침'}"
          f" / 주제만 같은 글 {'✅ 안 잡힘' if not wrong else f'❌ 잡힘 {wrong}'}")