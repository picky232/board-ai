from fastapi import APIRouter, HTTPException
from pydantic import BaseModel
from datetime import datetime, timezone
from bson import ObjectId
from app.db.client import posts, comments

class PostCreate(BaseModel): # import한 Pydantic 기본 클래스
    title: str
    content: str
    author: str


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

@router.get("/{post_id}")                       # prefix + "/{post_id}"
def get_post(post_id: str):
    try:
        oid = ObjectId(post_id)                      # 형식이 틀리면 여기서 오류
    except Exception:
        raise HTTPException(status_code=404, detail="Post not found")

    post = posts.find_one({"_id": oid})              # 하나만 찾는 메서드
    if post is None:                             # 못 찾았을 때 돌아오는 값
        raise HTTPException(status_code=404, detail="Post not found")

    post["_id"] = str(post["_id"])
    return post

@router.post("", status_code=201)
def create_post(body: PostCreate):
    doc = body.model_dump()                             # 모델 → dict
    doc["created_at"] = datetime.now(timezone.utc)
    result = posts.insert_one(doc)                      # 하나 넣기
    return {"_id": str(result.inserted_id)}             # 새로 생긴 id