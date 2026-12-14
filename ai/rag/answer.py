from ai.llm import chat
from ai.rag.search import search

# 근거 부족 문턱 점수
MIN_SCORE = 0.64

# 질문에 대한 관련된 정도가 높은 근거를 토대로 5개를 뽑아서 문턱 점수를 넘은 것들을 순서대로 이어 붙여 LLM이 답하게 하는 함수
def ask(question: str) -> dict:
    hits = search(question, k=5)
    hits = [h for h in hits if h["score"] >= MIN_SCORE] # 근거 부족(문턱 점수)이면 제외

    # 근거가 하나도 없다면 "관련 글을 찾지 못했다"는 답변 제공
    if not hits:
        return {"answer": "관련 글을 찾지 못했어요.", "sources": []}

    # 근거 조각에 번호 붙여 이어 붙이기
    context = "\n\n".join(
        f"[{i+1}] {h['text']}" for i, h in enumerate(hits) 
    )
    prompt = (
        "다음 게시글 조각만 근거로 한국어로 답하세요. "
        "근거에 없는 내용은 모른다고 하세요.\n\n"
        f"{context}\n\n질문: {question}"        
    )

    # LLM 호출
    answer = chat(prompt)

    # 출처는 글 단위로 중복 제거
    sources, seen = [], set()
    for h in hits:
        if h["post_id"] in seen:
            continue
        seen.add(h["post_id"])
        sources.append({"_id": h["post_id"], "title": h["title"]})
    
    return {"answer": answer, "sources": sources}