import json
from ai.mcp.server import search_posts

posts = json.load(open("seed/posts.json", encoding="utf-8"))
p = posts[5]
for i, r in enumerate(search_posts(f"{p['title']}\n{p['content']}", limit=10), 1):
    print(i, r["score"], r["title"])
