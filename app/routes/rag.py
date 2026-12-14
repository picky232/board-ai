from fastapi import APIRouter, HTTPException
from pydantic import BaseModel
from ai.rag.answer import ask

# api 주소 공통 앞부분
router = APIRouter(prefix="/api/rag")

class AskRequest(BaseModel):
    question: str

@router.post("/ask")
def rag_ask(body: AskRequest):
    if not body.question.strip():
        raise HTTPException(status_code=400, detail="질문을 입력해 주세요")
    try:
        return ask(body.question)
    except Exception as e:
        print("RAG 실패:", e)
        raise HTTPException(status_code=503, detail="지금은 AI 답변을 할 수 없어요")