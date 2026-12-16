"""상철님 main.py에 board_api 연결 줄이 붙었을 때, main.app 전체가 계약대로 도는지 보는 테스트예요.

main.py는 import하는 순간 진짜 Atlas 주소로 MongoClient를 만들어요. 그래서 import 전에
- 접속 정보 환경변수 3개를 가짜 값으로 덮어쓰고(setenv),
- pymongo.MongoClient를 "인자를 전부 무시하고 mongomock 클라이언트를 돌려주는 함수"로 바꿔요.
main.py가 `from pymongo import MongoClient`로 import 시점에 이름을 가져가니까, 그 전에 바꿔 두면 돼요.

main.py는 import할 때 `ai`(Gemini 클라이언트를 바로 만들어요)와 `rag.BoardRAG`(KURE를 불러와요)도 써요.
테스트에는 Gemini 설정이 없고 KURE 로딩은 느려서, 두 모듈도 가짜 모듈로 바꿔 끼운 다음 import해요.
이 파일은 게시판 API 연결만 봐서 질문 API(/api/rag/ask)는 부르지 않아요.
"""

import importlib
import sys
import types
from pathlib import Path

import mongomock
import pymongo
import pytest
from fastapi.testclient import TestClient
from starlette.routing import Mount

PROJECT_DIR = Path(__file__).resolve().parent.parent


def _fake_mongo_client(*args, **kwargs):
    return mongomock.MongoClient()  # 주소·옵션은 전부 무시해요 (mongomock은 주소를 주면 DNS 조회를 시도해요)


class _FakeBoardRAG:
    """KURE를 불러오지 않는 가짜 BoardRAG예요. 이 파일은 질문 API를 안 불러서 search()는 필요 없어요."""

    def __init__(self, posts):
        self.posts = posts


def _fake_rag_modules():
    """main.py가 import할 ai·rag 자리에 끼울 가짜 모듈 두 개예요."""
    fake_ai = types.ModuleType("ai")
    fake_ai.generate_answer = lambda question, body_top, comment_top: "가짜 답변"
    fake_ai.client = None  # main.py가 BoardAgent에 ai.client를 넘길 자리예요. 이 파일은 Gemini를 부르지 않아요
    fake_rag = types.ModuleType("rag")
    fake_rag.BoardRAG = _FakeBoardRAG
    return fake_ai, fake_rag


@pytest.fixture(scope="module")
def main_module():
    # 앞에서 이미 import된 main이 있으면 잠깐 치워 두고, 아래에서 가짜 설정으로 새로 import해요.
    # 끝나면(건너뛰거나 실패해도) finally에서 원래 상태로 돌려놔요.
    original = sys.modules.pop("main", None)
    try:
        with pytest.MonkeyPatch.context() as mp:
            mp.setenv("MONGODB_USER", "dummy-user")
            mp.setenv("MONGODB_HOST", "dummy.invalid")
            mp.setenv("MONGODB_PASSWORD", "dummy-password")
            mp.setattr(pymongo, "MongoClient", _fake_mongo_client)
            fake_ai, fake_rag = _fake_rag_modules()
            mp.setitem(sys.modules, "ai", fake_ai)    # with 블록이 끝나면 원래 sys.modules 상태로 돌아가요
            mp.setitem(sys.modules, "rag", fake_rag)
            module = importlib.import_module("main")

        # 안전장치: 어떤 요청도 보내기 전에 가짜 DB인지, 옆에 있는 main.py인지 확인해요.
        assert isinstance(module.posts, mongomock.Collection), "main.posts가 mongomock이 아니에요"
        assert Path(module.__file__).resolve() == PROJECT_DIR / "main.py"

        # 연결 줄이 있는지는 OpenAPI 문서(/docs가 쓰는 경로 목록)로 봐요. FastAPI 0.166은 include_router로 넣은
        # 경로를 app.routes에 하나하나 펼쳐 두지 않아서, app.routes의 path만 보면 연결돼 있어도 못 찾아요.
        if "/api/posts/{post_id}" not in module.app.openapi()["paths"]:
            pytest.skip("main.py에 연결 줄이 아직 없어요 (board_api 연결 전)")

        yield module
    finally:
        sys.modules.pop("main", None)
        if original is not None:
            sys.modules["main"] = original


@pytest.fixture
def client(main_module):
    assert isinstance(main_module.posts, mongomock.Collection)
    return TestClient(main_module.app)


def test_연결된_board_api는_옆의_파일(main_module):
    import board_api
    assert Path(board_api.__file__).resolve() == PROJECT_DIR / "board_api.py"


def test_글_쓰기_필드_누락은_400(client):
    res = client.post("/api/posts", json={"body": "본문", "author": "a", "tags": []})
    assert res.status_code == 400  # FastAPI 기본 422가 아니라 §5의 400이에요
    error = res.json()["error"]
    assert error["code"] == "VALIDATION_ERROR" and "title" in error["message"]


def test_글_쓰기_다음_상세와_목록(client):
    res = client.post("/api/posts", json={"title": "연결 확인", "body": "본문", "author": "s1", "tags": ["t"]})
    assert res.status_code == 201
    created = res.json()
    assert created["view_count"] == 0 and created["comments"] == []

    detail = client.get(f"/api/posts/{created['id']}").json()
    assert detail["title"] == "연결 확인" and detail["view_count"] == 1

    ids = [it["id"] for it in client.get("/api/posts", params={"size": 100}).json()["items"]]
    assert created["id"] in ids

    comment = client.post(f"/api/posts/{created['id']}/comments", json={"author": "s2", "body": "댓글"})
    assert comment.status_code == 201



def test_프론트가_붙어_있음(client, main_module):
    mounts = [r for r in main_module.app.routes if isinstance(r, Mount) and r.name == "frontend"]
    assert len(mounts) == 1
    assert main_module.app.routes[-1] is mounts[0]  # 맨 마지막에 붙어 있어야 /api 경로를 가로채지 않아요
    res = client.get(f"{mounts[0].path}/index.html")  # "/"에 붙이면 path가 "", "/static"이면 "/static"
    assert res.status_code == 200 and res.headers["content-type"].startswith("text/html")


def test_없는_주소도_우리_에러_모양(client):
    res = client.get("/api/does-not-exist")
    assert res.status_code == 404 and res.json()["error"]["code"] == "NOT_FOUND"


# ---- Agent API 연결 (12-16 Claude 추가) ----
# 여기서는 Gemini가 없어서(ai.client=None) run()을 가짜로 바꿔 끼우고 "주소 → run() → 응답" 연결만 봐요.
# run() 자체는 tests/test_agent.py가 가짜 Gemini로 시험해요.

def test_Agent는_main의_도구로_만들어져요(main_module):
    assert main_module.agent.tools is main_module.tools
    assert main_module.tools.posts is main_module.posts


def test_Agent_API는_run_결과를_그대로_돌려줘요(client, main_module, monkeypatch):
    seen = {}

    def fake_run(request):
        seen["request"] = request
        return {"type": "board_qa", "answer": "답", "tools_used": ["rag_search"], "steps": []}

    monkeypatch.setattr(main_module.agent, "run", fake_run)
    res = client.post("/api/agent/run", json={"request": "프로세스와 스레드 차이가 뭐야?"})

    assert res.status_code == 200
    assert res.json() == {"type": "board_qa", "answer": "답", "tools_used": ["rag_search"], "steps": []}
    assert seen["request"] == "프로세스와 스레드 차이가 뭐야?"


def test_Agent_run이_예외를_던지면_500_우리_모양(main_module, monkeypatch):
    # Gemini가 실패하면 run()은 로그를 남기고 예외를 다시 던져요. 그때 응답이 §5 모양의 500인지 봐요.
    # raise_server_exceptions=False: 테스트가 예외로 터지지 않고, 실제 서버처럼 에러 처리가 만든 응답을 받아요
    def broken_run(request):
        raise RuntimeError("Gemini 연결 실패")

    monkeypatch.setattr(main_module.agent, "run", broken_run)
    res = TestClient(main_module.app, raise_server_exceptions=False).post("/api/agent/run", json={"request": "질문"})

    assert res.status_code == 500 and res.json()["error"]["code"] == "INTERNAL_ERROR"


def test_Agent_API_빈_요청은_400(client):
    res = client.post("/api/agent/run", json={"request": ""})
    assert res.status_code == 400 and res.json()["error"]["code"] == "VALIDATION_ERROR"
