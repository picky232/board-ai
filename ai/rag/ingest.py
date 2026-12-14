from app.db.client import posts, chunks, comments
from ai.llm import embed                    

# 긴 본문을 size 글자씩, overlap 글자만큼 겹치게 자른다
def split(text: str, size=500, overlap=100) -> list[str]:
    parts = [] # 잘라 낸 조각들을 모을 리스트
    start = 0 # 지금 자를 조각의 시작 위치
    # 시작 위치가 글 끝을 넘기 전까지 반복
    while start < len(text):
        parts.append(text[start:start+size]) # start부터 size만큼 슬라이싱
        start += size - overlap
    return parts


# 글 하나를 chunk 여러 개로 만들어 저장
# 글 작성, 댓글 작성, 전체 재적재(main) 세 곳에서 재사용
def index_post(p: dict) -> None:
    # 이 글의 예전 chunk만 지운다. 같은 글을 여러 번 넣어도 중복 없음(멱등성)
    chunks.delete_many({"post_id": p["_id"]})
    # 모든 조각 앞에 붙일 머리말: 제목 + 
    # 조각만 떼어 봐도 무슨 글인지 알 수 있게 맥락을 준다
    head = p["title"] + "\n태그: " + ", ".join(p.get("tags", []))
    # 본문을 500자 / 100자 겹침으로 자른다
    pieces = split(p["content"])
    # 이 글에 달린 댓글을 모두 가져온다
    cs = list(comments.find({"post_id": p["_id"]}))
    if cs:
        pieces.append("댓글:\n" + "\n".join(c["content"] for c in cs))
    # 5) 조각마다 머리말을 붙이고 임베딩해서 저장
    #    enumerate → (0, 조각0), (1, 조각1), ... 번호와 값을 같이 준다
    for i, piece in enumerate(pieces):
        text = head + "\n" + piece               # 실제로 검색·답변 근거가 될 텍스트
        chunks.insert_one({
            "post_id": p["_id"],                 # 어느 글의 조각인지 (출처 표시용)
            "title": p["title"],                 # 출처 표시할 때 다시 조회 안 해도 되게 복사
            "index": i,                        # ③ 이 조각이 글의 몇 번째 조각인지 (0부터)
            "text": text,                        # 사람이 읽는 원문 (LLM에 근거로 넘김)
            "embedding": embed(text),            # 기계가 비교하는 벡터 (1536차원)
        })


def main():
    # 데이터 일관성, 멱등성, 무결성을 위해 다시 실행해도 중복 안되게 전부 지우기
    # chunks는 posts에서 파생된 데이터(derived data)라서 멱등한 재생성으로 원본과의 일관성 보장
    chunks.delete_many({})
    for p in posts.find():
        index_post(p)
    print(chunks.count_documents({}), "개 적재")

if __name__ == "__main__":
    main()