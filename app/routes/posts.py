from fastapi import APIRouter, HTTPException
from pydantic import BaseModel
from datetime import datetime, timezone
from bson import ObjectId
from app.db.client import posts, comments
from ai.rag.ingest import index_post

class PostCreate(BaseModel): # import한 Pydantic 기본 클래스
    title: str
    content: str
    author: str
    tags: list[str] = []

class CommentCreate(BaseModel):
    author: str
    content: str

router = APIRouter(prefix="/api/posts")   # 이 파일의 주소는 전부 /api/posts 시작

@router.get("")                      
def list_posts():
    # 조건 없음 = 전부
    # 목록에 필요한 필드만
    # -1 = 내림차순 = 최신이 먼저
    cursor = posts.find(
        {},                   
        {"title": 1, "author": 1, "created_at": 1, "tags": 1}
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
    post["comments"] = []
    for c in comments.find({"post_id": oid}).sort("created_at", 1):
        c["_id"] = str(c["_id"])
        c["post_id"] = str(c["post_id"])
        post["comments"].append(c)
    return post

@router.post("", status_code=201)
def create_post(body: PostCreate):
    doc = body.model_dump()                             # 모델 → dict
    doc["created_at"] = datetime.now(timezone.utc)
    result = posts.insert_one(doc) # 하나 넣기
    # 추가된 글의 chunks에 embedding한 데이터 insert
    doc["_id"] = result.inserted_id
    try:
        index_post(doc)
    except Exception as e:
        print("임베딩 실패", e)
    return {"_id": str(result.inserted_id)}             # 새로 생긴 id

@router.post("/{post_id}/comments", status_code=201)
def create_comment(post_id: str, body: CommentCreate):
    # (ObjectId 변환 + 형식 오류 404는 상세 API와 동일)
    try:
        oid = ObjectId(post_id)                    
    except Exception:
        raise HTTPException(status_code=404, detail="Post not found")
    
    if posts.find_one({"_id": oid}) is None:         
        raise HTTPException(status_code=404, detail="Post not found")

    doc = body.model_dump()
    doc["post_id"] = oid                        
    doc["created_at"] = datetime.now(timezone.utc)
    result = comments.insert_one(doc)                  

    try:
        index_post(doc) # 이 글의 chunk 다시 만들기
    except Exception as e:
        print("임베딩 실패:", e) 
    
    return {"_id": str(result.inserted_id)}             