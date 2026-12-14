from app.db.client import chunks
from ai.llm import embed

# question을 벡터로 바꾸고 그 벡터와 가까운 chunk 3개를 DB에서 꺼내는 함수
def search(question: str, k: int = 3) -> list[dict]:
    # 1. 검색 방식: ANN(numCandidates = 100) → 빠르고 규모가 커져도 그대로 쓸 수 있다
    # 2. top-k: 3 → 근거로 충분하면서 프롬프트가 너무 길어지지 않게
    # 3. 문턱값: 0.64 → BOARD-7 이슈의 spike테스트에서 측정한 값을 토대로
    pipeline = [
        {"$vectorSearch": {
            "index": "vector_index",                     # ① Atlas에서 만든 인덱스 이름
            "path": "embedding",                      # ② 벡터가 들어 있는 필드
            "queryVector": embed(question),       # ③ 질문도 같은 방식으로 벡터로
            "numCandidates": 100,               # 후보 100개를 훑은 뒤
            "limit": k,                       # ④ 최종 몇 개?
        }},
        {"$project": {
            "_id": 0, "post_id": 1, "title": 1, "text": 1,
            "score": {"$meta": "vectorSearchScore"},          # ⑤ 유사도 점수 (0~1)
        }},
    ]
    results = list(chunks.aggregate(pipeline))
    for r in results:
        r["post_id"] = str(r["post_id"])        # ObjectId → 문자열
    return results