from fastapi import APIRouter
from app.db.client import posts, comments

router = APIRouter(prefix="/api/posts")   # 이 파일의 주소는 전부 /api/posts 시작

@router.get("")                      
def list_posts():
    # 조건 없음 = 전부
    # 목록에 필요한 필드만
    # -1 = 내림차순 = 최신이 먼저
    cursor = posts.find(
        {},                   
        {"title": 1, "author": 1, "created_at": 1}
    ).sort("created_at", -1)

    result = []
    for p in cursor:
        p["_id"] = str(p["_id"]) # ObjectId → 문자열(JSON이 이해하게)
        result.append(p)
    return result