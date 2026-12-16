from fastapi import FastAPI
from pydantic import BaseModel, Field
from pymongo import MongoClient
import os
from datetime import datetime

import ai
from agent import BoardAgent
from mcp_tools import BoardTools
from rag import BoardRAG


user = os.environ["MONGODB_USER"]
host = os.environ["MONGODB_HOST"]
password = os.environ["MONGODB_PASSWORD"]

client = MongoClient(f"mongodb+srv://{user}:{password}@{host}/")
posts = client["board"]["posts"]

rag = BoardRAG(posts)

# MCP 도구와 Agent도 rag처럼 서버가 켜질 때 한 번만 만들어요 (12-16 Claude 연결, 상철님 선택으로 Agent는 Claude 작성)
# 만들 때는 재료를 담기만 해요. Gemini·검색은 요청이 올 때 run() 안에서 불러요
tools = BoardTools(posts, rag)
agent = BoardAgent(tools, rag, ai.client)

class Items(BaseModel):
    title: str
    body: str
    author : str
    tags : list[str] = []

app = FastAPI()

@app.get("/")
def root():
    return {"message": "Hello World"}

@app.post("/api/posts", status_code=201)
def post(item: Items):
    item_dic = item.model_dump()
    item_dic["created_at"] = datetime.now().isoformat(timespec="seconds")
    item_dic["view_count"] = 0
    item_dic["comment_count"] = 0
    item_dic["comments"] = []

    result = posts.insert_one(item_dic)
    item_dic["id"] = str(item_dic["_id"])
    del item_dic["_id"]

    return item_dic


# ---- RAG 질문 API (/api/rag/ask) — 몸통은 상철님 작성 ----
# 쓸 것: rag.BoardRAG (search), ai.generate_answer
# BoardRAG 객체는 위쪽 맨 바깥에서 서버가 켜질 때 한 번 만들어요. (요청마다 만들면 KURE 로딩과 임베딩을 매번 다시 해요)
# 주의: tests/test_main_wiring.py가 가짜 DB와 가짜 ai·rag 모듈로 main을 import해요. 맨 바깥에서 실행되는 줄은 테스트 때도 실행돼요.


class AskRequest(BaseModel):
    question: str


def find_references(body_top: dict, comment_top: dict) -> list[dict]:
    """답변에 쓴 두 청크의 원본 글을 [{"id": 글 id 문자열, "title": 제목}, ...]으로 돌려줘요.

    청크 dict에는 post_id(ObjectId)는 있지만 title은 없어요.
    """
    dict = {}
    dict["id"] = str(body_top["post_id"])
    body = body_top["text"].split("\n")[0]
    dict["title"] = body.removeprefix("제목: ")

    dict_c = {}
    dict_c["id"] = str(comment_top["post_id"])
    comment_body = comment_top["text"].split("\n")[0]
    dict_c["title"] = comment_body.removeprefix("제목: ")

    result = []
    result.append(dict)
    result.append(dict_c)
    return result

@app.post("/api/rag/ask")
def ask(req: AskRequest) -> dict:
    """질문 하나 → {"answer": 답변 글자, "references": find_references() 결과}

    1단계: BoardRAG 객체의 search()로 본문·댓글 청크 찾기
    2단계: ai.generate_answer()로 답변 만들기
    3단계: find_references()로 참고한 글 목록 만들기
    """
    body_top, comment_top = rag.search(req.question)
    answer = ai.generate_answer(req.question, body_top, comment_top)
    ref = find_references(body_top, comment_top)

    result = {}
    result["answer"] = answer
    result["references"] = ref
    return result


# ---- Agent API (/api/agent/run) — 뼈대 12-15 밤, 몸통 12-16 Claude 작성 (상철님 선택으로 분담 변경) ----
# tools·agent 객체는 위쪽 맨 바깥에서 만들어 둔 걸 써요
# 계약: api-design.md §9 (Agent), §10 (MCP 도구)


class AgentRequest(BaseModel):
    request: str = Field(min_length=1)  # 빈 요청은 400 VALIDATION_ERROR (board_api의 에러 처리가 우리 모양으로 바꿔요)


@app.post("/api/agent/run")
def agent_run(req: AgentRequest) -> dict:
    """자연어 요청 하나 → BoardAgent 객체의 run() 결과

    out: {"type": 요청 유형, "answer": 최종 답, "tools_used": [도구 이름, ...], "steps": [단계 기록, ...]}
    Gemini 호출이 실패하면 run()이 로그를 남기고 예외를 던져요 → board_api 에러 처리가 500 INTERNAL_ERROR로 답해요
    """
    return agent.run(req.request)

# ---- 나머지 게시판 API · 에러 처리 · 프론트 연결 (board_api.py, Claude 작성) ----
from board_api import create_router, install_error_handlers, mount_frontend

install_error_handlers(app)
app.include_router(create_router(posts))
mount_frontend(app, "/static")   # 게시판 화면: http://127.0.0.1:8000/static/ (GET / 는 그대로)

