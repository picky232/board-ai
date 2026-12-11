from fastapi import APIRouter, HTTPException
from app.config import AI_ENABLED

router = APIRouter(prefix="/api/agent")   # 이 파일의 주소는 전부 /api/agent로 시작

@router.post("/run")                      # prefix + "/run" = /api/agent/run
def run_agent():
    if not AI_ENABLED:
        raise HTTPException(status_code=503, detail="AI 기능을 사용할 수 없어요.")
    return {"result": "준비 중"}