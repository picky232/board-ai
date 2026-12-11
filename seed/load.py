from datetime import datetime, timedelta
from app.db.client import posts, comments
import json

# 파일 열기 → JSON을 파이썬 리스트로
with open("seed/posts.json", encoding="utf-8") as f:
    docs = json.load(f)

# 각 글에 작성 시각 붙이기
now = datetime.now()
# enumerate: 순번(i)과 글(d)을 함께 줌
for i,d in enumerate(docs): 
    d["created_at"] = now - timedelta(hours=len(docs)-i) # 글마다 1시간씩 차이 나게

# 비우고 넣기 (몇 번 돌려도 결과가 같게)    

comments.delete_many({})
posts.insert_many(docs)

print(f"글 {posts.count_documents({})}개를 넣었어요")