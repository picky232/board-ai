from datetime import datetime, timedelta, timezone
from app.db.client import posts, comments
import json

# 파일 열기 → JSON을 파이썬 리스트로
data = json.load(open("seed/posts.json", encoding="utf-8"))

posts.delete_many({})                                   # ① 글도 비우기 (멱등성)
comments.delete_many({})

now = datetime.now(timezone.utc)
post_docs, comment_lists = [], []
for i, p in enumerate(data):
    comment_lists.append(p.pop("comments", []))  # ② 꺼내면서 글에서 빼기
    p["created_at"] = now - timedelta(hours=len(data) - i)   # 글마다 다른 시각
    post_docs.append(p)

result = posts.insert_many(post_docs)

comment_docs = []
for post_id, cs, p in zip(result.inserted_ids, comment_lists, post_docs):   # ③ 새 _id 목록
    for j, c in enumerate(cs):
        c["post_id"] = post_id                      # ④
        c["created_at"] = p["created_at"] + timedelta(minutes=10 * (j + 1))  # 글보다 늦게
        comment_docs.append(c)

if comment_docs:
    comments.insert_many(comment_docs)
print(len(post_docs), "글,", len(comment_docs), "댓글")