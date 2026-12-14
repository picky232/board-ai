from app.db.client import posts, chunks
from ai.llm import embed                      # ① 걸음 1의 벡터 함수

def main():
    # 데이터 일관성, 멱등성, 무결성을 위해 다시 실행해도 중복 안되게 전부 지우기
    # chunks는 posts에서 파생된 데이터(derived data)라서 멱등한 재생성으로 원본과의 일관성 보장
    chunks.delete_many({})
    for p in posts.find():
        text = p["title"] + "\n" + p["content"]
        chunks.insert_one({
            "post_id": p["_id"],                # 어느 글인지 (출처 표시용)
            "title": p["title"],
            "text": text,
            "embedding": embed(text),             # ③
        })
    print(chunks.count_documents({}), "개 적재")             # ④ 문서 개수 세기

if __name__ == "__main__":
    main()