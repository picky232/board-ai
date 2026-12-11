from openai import OpenAI
from pymongo import MongoClient
from app.config import OPENAI_API_KEY, MONGODB_URI

# 한 번만 하면 되는 준비 (반복문 밖)
client = OpenAI(api_key=OPENAI_API_KEY)
col = MongoClient(MONGODB_URI)["spike"]["posts_test"]
questions = [
    # 관련 (5개): 1위로 나와야 할 글이 정해져 있음
    ("관련", "스레드는 메모리를 공유해?"),
    ("관련", "데드락이 생기는 조건은?"),
    ("관련", "TCP는 왜 신뢰성이 있어?"),
    ("관련", "404 에러는 무슨 뜻이야?"),
    ("관련", "venv는 왜 쓰는 거야?"),
    # 애매 (3개): 글자는 다르지만 뜻이 살짝 닿음
    ("애매", "컴퓨터가 멈추는 이유는?"),
    ("애매", "인터넷이 느린 이유는?"),
    ("애매", "for문을 짧게 쓰는 방법은?"),
    # 무관 (4개): 어떤 글과도 관계없음
    ("무관", "김치찌개 끓이는 법은?"),
    ("무관", "오늘 날씨 어때?"),
    ("무관", "축구 오프사이드 규칙 알려줘"),
    ("무관", "강아지 산책은 하루 몇 번?"),
]
# 질문마다 반복
for label, q in questions:
    # 1) 질문을 벡터로
    q_vec = client.embeddings.create(
        model="text-embedding-3-small",
        input=q,                        # question → q
    ).data[0].embedding

    # 3) 검색 (파이프라인은 그대로)
    results = list(col.aggregate([
        {"$vectorSearch": {
            "index": "vector_index",
            "path": "embedding",
            "queryVector": q_vec,
            "numCandidates": 50,
            "limit": 3,
        }},
        {"$project": {
            "_id": 0,
            "title": 1,
            "score": {"$meta": "vectorSearchScore"},
        }},
    ]))

    # 4) 1위만 한 줄로 출력
    top = results[0]
    print(f"[{label}] {top['score']:.4f}  {top['title']:<20} ← {q}")