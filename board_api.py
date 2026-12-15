"""게시판 API 나머지 3개 + 에러 처리 + 프론트 연결 (Claude 작성).

여기 있는 것:
- create_router(posts): 글 목록(§1), 글 상세(§2), 댓글 쓰기(§4) API를 묶은 라우터를 만들어요.
  글 쓰기(§3, POST /api/posts)는 상철님 main.py에 있어요.
- install_error_handlers(app): 모든 에러 본문을 api-design §5 모양
  {"error": {"code": ..., "message": ...}} 으로 맞춰 주는 처리기를 붙여요.
- mount_frontend(app, path="/"): frontend/ 폴더의 화면 파일을 같은 서버에서 내려주게 붙여요.

main.py 맨 끝에 이렇게 연결돼 있어요. (board_api.py는 main을 import하지 않아서 순환 import가 없어요)

    # ---- 나머지 게시판 API · 에러 처리 · 프론트 연결 (board_api.py, Claude 작성) ----
    from board_api import create_router, install_error_handlers, mount_frontend

    install_error_handlers(app)
    app.include_router(create_router(posts))
    mount_frontend(app, "/static")   # 게시판 화면: http://127.0.0.1:8000/static/ (GET / 는 그대로)

화면을 /static에 붙인 이유: main.py의 GET / (Hello World)를 그대로 두기로 했어요 (12-11 상철님 결정).

posts 컬렉션을 인자로 받는 이유: 테스트에서 진짜 DB 대신 mongomock 컬렉션을 넣을 수 있게 하려고요. (๑•̀ㅂ•́)و✧
"""

from datetime import datetime
from http import HTTPStatus
from pathlib import Path
from typing import Annotated

from bson import ObjectId
from bson.errors import InvalidId
from fastapi import APIRouter, FastAPI, HTTPException, Query
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, field_validator
from pymongo import DESCENDING, ReturnDocument
from starlette.exceptions import HTTPException as StarletteHTTPException

POST_NOT_FOUND = "글을 찾을 수 없어요"


# ---------------------------------------------------------------------------
# 요청 본문 모델
# ---------------------------------------------------------------------------

class CommentIn(BaseModel):
    author: str
    body: str

    # 계약 §4는 "있고, 비어 있지 않아야" 해요. 프론트는 trim해서 보내지만 Agent/MCP 도구는
    # 서버를 직접 부르니까, 공백만 있는 값도 서버에서 빈 값으로 보고 막아요.
    # mode를 따로 안 줘서(after) 문자열이 아닌 값은 pydantic이 먼저 string_type 에러로 걸러 줘요.
    @field_validator("author", "body")
    @classmethod
    def strip_and_require(cls, value: str) -> str:
        stripped = value.strip()
        if not stripped:
            raise ValueError("비어 있으면 안 돼요")
        return stripped  # 저장도 앞뒤 공백을 뺀 값으로 해요.


# ---------------------------------------------------------------------------
# 작은 도우미들: 몽고 문서 → 응답 dict
# ---------------------------------------------------------------------------

def _parse_object_id(post_id: str) -> ObjectId:
    """주소의 id를 ObjectId로 바꿔요. 못 바꾸면 404예요.

    24자리 16진수가 아닌 id는 ObjectId()가 예외를 던져서, 그냥 두면 500이 돼요.
    클라이언트 입장에서는 "그런 글이 없다"와 같은 상황이라 없는 id와 똑같이 404로 답해요.
    (post.html도 404일 때 "없는 글" 화면을 보여 주게 짜여 있어요)
    """
    try:
        return ObjectId(post_id)
    except (InvalidId, TypeError):
        raise HTTPException(status_code=404, detail=POST_NOT_FOUND)


# 아래 _to_... 함수들은 몽고 문서를 그대로 넘기지 않고 키를 하나씩 골라서 새 dict를 만들어요.
# 이유 두 가지:
# 1) _id(ObjectId)는 JSON으로 못 바꾸고, 계약상 보내면 안 돼요 (id 문자열만 보내요).
# 2) 진짜 DB에 created_at·view_count 같은 키가 없는 옛날 모양 글이 있어요. 키가 없거나 null이면
#    기본값을 채워서, 프론트가 "조회 undefined" 같은 걸 보여 주지 않게 해요.
#    `값 or 기본값`을 쓰는 건 키가 없을 때(None)와 null로 저장된 경우를 한 번에 막으려고요.
#    기본값은 응답에만 넣고 DB에 다시 쓰지는 않아요.

def _to_list_item(doc: dict) -> dict:
    return {
        "id": str(doc["_id"]),
        "title": doc.get("title") or "",
        "author": doc.get("author") or "",
        "tags": doc.get("tags") or [],
        "view_count": doc.get("view_count") or 0,
        "comment_count": doc.get("comment_count") or 0,
        "created_at": doc.get("created_at"),
    }


def _to_comment(comment: dict) -> dict:
    comment_id = comment.get("id")
    return {
        "id": str(comment_id) if comment_id is not None else "",
        "author": comment.get("author") or "",
        "body": comment.get("body") or "",
        "created_at": comment.get("created_at"),
    }


def _to_detail(doc: dict) -> dict:
    detail = _to_list_item(doc)
    detail["body"] = doc.get("body") or ""
    # dict가 아닌 이상한 원소(null 등)는 빼요. 프론트가 원소의 속성을 바로 읽어서 null이면 화면이 깨져요.
    raw_comments = doc.get("comments") or []
    comments = [_to_comment(c) for c in raw_comments if isinstance(c, dict)]
    # 계약 §2는 "오래된 댓글 먼저"예요. 배열은 DB에 도착한 순서라서, 거의 동시에 온 댓글 두 개는
    # 시각(created_at)과 배열 순서가 뒤바뀔 수 있어요. 그래서 시각으로 한 번 더 정렬해요.
    # 같은 형식의 ISO 문자열이라 글자 순서가 곧 시간 순서예요. sorted는 안정 정렬이라 같은 초는 도착 순서를 지켜요.
    detail["comments"] = sorted(comments, key=lambda c: str(c["created_at"] or ""))
    return detail


# ---------------------------------------------------------------------------
# 라우터: §1 목록, §2 상세, §4 댓글 쓰기
# ---------------------------------------------------------------------------

def create_router(posts) -> APIRouter:
    """posts(pymongo 컬렉션 또는 mongomock 컬렉션)를 쓰는 게시판 라우터를 만들어요."""
    router = APIRouter()

    # 경로 함수를 async def가 아니라 그냥 def로 쓰는 이유: pymongo는 응답을 기다리는 동안 멈추는(블로킹)
    # 라이브러리예요. 그냥 def면 FastAPI가 별도 스레드에서 돌려서, 한 요청이 DB를 기다려도 서버 전체가 멈추지 않아요.

    @router.get("/api/posts")
    def list_posts(
        # Query(ge=, le=)로 범위를 적어 두면, 범위를 벗어난 값은 FastAPI가 검증 에러로 막고
        # 아래 처리기가 400 VALIDATION_ERROR로 바꿔 줘요.
        page: Annotated[int, Query(ge=1)] = 1,
        size: Annotated[int, Query(ge=1, le=100)] = 20,
    ):
        total = posts.count_documents({})
        skip = (page - 1) * size

        # 마지막 페이지를 넘어선 요청이면 DB에 skip 쿼리를 보내지 않고 바로 빈 목록을 돌려줘요.
        # page=10**20 같은 큰 값이면 skip이 몽고의 64비트 정수 범위를 넘어서 드라이버 에러(→500)가 날 수 있어요.
        # 어차피 결과는 빈 목록이라, 보내기 전에 끊는 게 안전하고 빨라요.
        if skip >= total:
            return {"items": [], "page": page, "size": size, "total": total}

        cursor = (
            posts.find({}, {"body": 0, "comments": 0})  # 목록에는 본문·댓글이 안 들어가요 (계약 §1).
            # created_at은 초 단위라 같은 초에 쓴 글(시드 데이터가 그래요)은 순서가 정해지지 않아요.
            # 순서가 매번 바뀌면 1쪽과 2쪽에 같은 글이 겹치거나 빠질 수 있어서, _id 내림차순을 두 번째 기준으로 둬요.
            .sort([("created_at", DESCENDING), ("_id", DESCENDING)])
            .skip(skip)
            .limit(size)
        )
        items = [_to_list_item(doc) for doc in cursor]
        return {"items": items, "page": page, "size": size, "total": total}

    @router.get("/api/posts/{post_id}")
    def get_post(post_id: str):
        oid = _parse_object_id(post_id)
        # find_one_and_update는 "있으면 1 올리고, 올린 뒤 문서를 돌려줘"를 DB 안에서 한 번에 해요.
        # update_one + find_one 두 번으로 나누면 왕복이 두 번이고, 그 사이에 다른 요청이 또 올리면
        # 이 요청이 만든 값이 아닌 숫자를 보여 줄 수 있어요. 한 번에 하면 응답이 "이번 조회로 올라간 값"이 되고
        # (계약 §2), 글이 없으면 None이 와서 존재 확인도 같이 끝나요.
        doc = posts.find_one_and_update(
            {"_id": oid},
            {"$inc": {"view_count": 1}},
            return_document=ReturnDocument.AFTER,
        )
        if doc is None:
            raise HTTPException(status_code=404, detail=POST_NOT_FOUND)
        return _to_detail(doc)

    @router.post("/api/posts/{post_id}/comments", status_code=201)
    def create_comment(post_id: str, comment: CommentIn):
        oid = _parse_object_id(post_id)
        new_comment = {
            "id": str(ObjectId()),
            "author": comment.author,
            "body": comment.body,
            # 상철님 글 쓰기 API와 같은 형식이에요: 이 컴퓨터의 현지 시각(KST), 초 단위, 시간대 표시 없음.
            "created_at": datetime.now().isoformat(timespec="seconds"),
        }
        # 댓글 추가($push)와 개수 +1($inc)을 한 번의 update_one으로 해요.
        # 따로 두 번 부르면 중간에 서버가 죽었을 때 댓글 수와 실제 댓글 개수가 어긋날 수 있어요.
        result = posts.update_one(
            {"_id": oid},
            {"$push": {"comments": new_comment}, "$inc": {"comment_count": 1}},
        )
        if result.matched_count == 0:
            raise HTTPException(status_code=404, detail=POST_NOT_FOUND)
        return new_comment  # 계약 §4: 새 댓글만 돌려줘요.

    return router


# ---------------------------------------------------------------------------
# 에러 처리 (§5)
# ---------------------------------------------------------------------------

_CODE_BY_STATUS = {
    400: "VALIDATION_ERROR",
    404: "NOT_FOUND",
    405: "METHOD_NOT_ALLOWED",
    500: "INTERNAL_ERROR",
}

# Starlette가 스스로 만든 에러(없는 주소, 허용 안 된 메서드 등)는 detail이 영어 기본 문구라서 한국어로 바꿔요.
# 없는 주소의 404는 글이 없는 경우만이 아니라 화면 파일이 없는 경우에도 나와서 "주소"라고 넓게 말해요.
_KOREAN_DEFAULT_MESSAGE = {
    404: "요청한 주소를 찾을 수 없어요",
    405: "이 주소에서는 쓸 수 없는 요청 방식이에요",
    500: "서버에서 오류가 났어요. 잠시 뒤 다시 시도해 주세요",
}

# FastAPI가 스스로 던지는 영어 detail 중 우리가 아는 것이에요.
# 본문이 UTF-8로도 못 읽는 바이트면 검증 단계까지 못 가고, FastAPI가 바로 HTTPException(400)을 던져요.
# 그래도 "JSON이 아닌 본문"과 같은 문제라서 같은 말투로 맞춰요.
_KOREAN_FASTAPI_DETAIL = {
    "There was an error parsing the body": "요청 본문: 읽을 수 없는 형식이에요",
}

INTERNAL_ERROR_MESSAGE = "서버에서 오류가 났어요. 잠시 뒤 다시 시도해 주세요"

# pydantic 검증 에러 종류(type) → 짧은 한국어 설명
_VALIDATION_PHRASES = {
    "missing": "꼭 필요한 값이 빠졌어요",
    "string_type": "문자열이어야 해요",
    "list_type": "배열이어야 해요",
    "int_parsing": "정수여야 해요",
    "int_type": "정수여야 해요",
    "json_invalid": "올바른 JSON이 아니에요",
    "model_attributes_type": "JSON 객체여야 해요",
    "dict_type": "JSON 객체여야 해요",
}

_LOC_SOURCES = {"body", "query", "path", "header", "cookie"}


def _error_body(code: str, message: str) -> dict:
    return {"error": {"code": code, "message": message}}


def _field_name(loc) -> str:
    """("body", "tags", 0) → "tags.0", ("query", "page") → "page", ("body",) → "요청 본문"."""
    parts = list(loc)
    if parts and parts[0] in _LOC_SOURCES:
        parts = parts[1:]
    # 남은 게 없거나 숫자 위치뿐이면(본문 자체가 없거나 JSON이 아닐 때 loc이 ("body", 0)) 본문 전체 문제예요.
    if all(isinstance(p, int) for p in parts):
        return "요청 본문"
    return ".".join(str(p) for p in parts)


def _validation_phrase(error: dict) -> str:
    kind = error.get("type")
    ctx = error.get("ctx") or {}
    if kind == "greater_than_equal":
        return f"{ctx.get('ge')} 이상이어야 해요"
    if kind == "less_than_equal":
        return f"{ctx.get('le')} 이하여야 해요"
    if kind == "value_error":
        # 우리 검증 함수(field_validator)가 던진 문구예요. pydantic이 "Value error, " 를 앞에 붙여서 떼요.
        msg = str(error.get("msg", ""))
        return msg.removeprefix("Value error, ")
    if kind in _VALIDATION_PHRASES:
        return _VALIDATION_PHRASES[kind]
    return str(error.get("msg", "값이 올바르지 않아요"))


def _validation_message(errors) -> str:
    messages = []
    for error in errors:
        text = f"{_field_name(error.get('loc', ()))}: {_validation_phrase(error)}"
        if text not in messages:  # 같은 문구가 여러 번 나오면 한 번만 보여 줘요.
            messages.append(text)
    return "; ".join(messages) or "입력값이 올바르지 않아요"


def install_error_handlers(app: FastAPI) -> None:
    """모든 에러 응답을 §5 모양 {"error": {"code", "message"}} 으로 맞추는 처리기 3개를 붙여요."""

    # 1) 요청 검증 실패: FastAPI 기본은 422 + {"detail": [...]} 인데, 계약 §5대로 400 + 우리 모양으로 바꿔요.
    #    message는 프론트가 그대로 보여 주니까 어느 필드가 문제인지 한국어로 적어요.
    #    pydantic 원본(exc.errors(), 요청 본문)은 응답에 넣지 않아요.
    async def handle_validation_error(request, exc: RequestValidationError):
        return JSONResponse(
            status_code=400,
            content=_error_body("VALIDATION_ERROR", _validation_message(exc.errors())),
        )

    # 2) HTTP 에러: FastAPI의 HTTPException이 아니라 Starlette의 HTTPException에 붙여요.
    #    FastAPI 것은 Starlette 것을 상속한 자식이라 이쪽에 붙이면 둘 다 잡히고, 거기에 더해
    #    없는 주소(404), 허용 안 된 메서드(405), 화면 파일이 없을 때(StaticFiles 404)처럼
    #    Starlette가 직접 던지는 에러까지 같은 모양으로 맞출 수 있어요.
    async def handle_http_error(request, exc: StarletteHTTPException):
        status = exc.status_code
        code = _CODE_BY_STATUS.get(status, f"HTTP_{status}")
        message = str(exc.detail)
        try:
            default_phrase = HTTPStatus(status).phrase
        except ValueError:
            default_phrase = None
        if message == default_phrase:  # 우리가 적은 문구가 아니라 영어 기본 문구일 때만 바꿔요.
            message = _KOREAN_DEFAULT_MESSAGE.get(status, "요청을 처리하지 못했어요")
        message = _KOREAN_FASTAPI_DETAIL.get(message, message)
        # headers를 그대로 넘기는 이유: 405 응답은 Allow 헤더(쓸 수 있는 메서드 목록)를 실어야 해요.
        return JSONResponse(status_code=status, content=_error_body(code, message), headers=exc.headers)

    # 3) 예상 못 한 예외: 500 + 고정된 문구예요. str(exc)를 쓰지 않는 이유는 DB 드라이버 에러 문구에
    #    접속 주소(호스트, 사용자 이름)가 섞여 나올 수 있어서예요.
    #    여기서 따로 로그를 남기지 않는 이유: Starlette는 이 응답을 보낸 뒤 예외를 다시 던져요.
    #    그러면 uvicorn이 서버 터미널에 traceback을 한 번 찍어 줘요. 여기서도 찍으면 같은 에러가 두 번 나와요.
    async def handle_unexpected_error(request, exc: Exception):
        return JSONResponse(status_code=500, content=_error_body("INTERNAL_ERROR", INTERNAL_ERROR_MESSAGE))

    app.add_exception_handler(RequestValidationError, handle_validation_error)
    app.add_exception_handler(StarletteHTTPException, handle_http_error)
    app.add_exception_handler(Exception, handle_unexpected_error)


# ---------------------------------------------------------------------------
# 프론트 연결
# ---------------------------------------------------------------------------

FRONTEND_DIR = Path(__file__).resolve().parent / "frontend"


def mount_frontend(app: FastAPI, path: str = "/") -> None:
    """frontend/ 폴더를 path에 붙여서 화면 파일(index.html, style.css …)을 내려줘요.

    꼭 맨 마지막에(모든 API 경로를 등록한 뒤에) 불러야 해요. Starlette는 등록한 순서대로 경로를 맞춰 보는데,
    "/"에 붙인 mount는 모든 주소에 맞아서 먼저 등록하면 /api/... 요청까지 가로채요.

    html=True라서 "/"(또는 "/static/") 주소로 오면 index.html을 보여 줘요.
    단, path가 "/"이고 main.py에 @app.get("/") 경로가 있으면 "/" 주소는 그 경로가 이겨요.
    그때도 index.html은 /index.html 주소로 열 수 있어요. ᕦ(ò_óˇ)ᕤ
    폴더 위치는 이 파일 기준이라, 서버를 어느 폴더에서 켜든 같은 frontend/를 찾아요.

    "/"에 붙였을 때 알아 둘 점: 이 mount는 모든 주소에 맞아서, API 주소에 없는 메서드로 오는 요청
    (예: DELETE /api/posts)이나 끝에 /가 붙은 주소(/api/posts/)도 받아요. 그래서 그런 요청은
    405(Allow: GET, HEAD)나 404로 답해요. 프론트·Agent는 이런 요청을 보내지 않아서 그대로 뒀어요.
    """
    app.mount(path, StaticFiles(directory=FRONTEND_DIR, html=True), name="frontend")
