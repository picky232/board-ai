"""테스트 공용 준비물(fixture)이에요. 진짜 MongoDB Atlas 대신 mongomock(메모리 안의 가짜 몽고)만 써요."""

import sys
from pathlib import Path

import mongomock
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient

# 이 tests/ 폴더 바로 위(board_api.py, main.py가 있는 폴더)를 import 경로 맨 앞에 넣어요.
# 그래야 어느 폴더에서 pytest를 돌려도 "옆에 있는" board_api.py / main.py를 불러와요.
# 단, 이미 import된 모듈이 있으면 경로와 상관없이 그걸 다시 써서, 아래에서 파일 위치를 한 번 더 확인해요.
PROJECT_DIR = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(PROJECT_DIR))

import board_api  # noqa: E402
from board_api import create_router, install_error_handlers, mount_frontend  # noqa: E402

assert Path(board_api.__file__).resolve() == PROJECT_DIR / "board_api.py", "옆 폴더가 아닌 board_api.py를 불러왔어요"


def _assert_fake(coll):
    # 안전장치: 지우기·비우기 전에 반드시 mongomock 컬렉션인지 확인해요. 진짜 DB면 여기서 멈춰요.
    assert isinstance(coll, mongomock.Collection), f"mongomock이 아닌 컬렉션이에요: {type(coll)!r}"


@pytest.fixture
def coll():
    """테스트마다 새 mongomock 클라이언트의 board.posts 컬렉션이에요."""
    collection = mongomock.MongoClient()["board"]["posts"]
    _assert_fake(collection)
    collection.delete_many({})
    yield collection
    _assert_fake(collection)
    collection.delete_many({})


def build_app(collection, mount_path="/"):
    app = FastAPI()
    install_error_handlers(app)
    app.include_router(create_router(collection))
    mount_frontend(app, mount_path)
    return app


@pytest.fixture
def client(coll):
    """main.py 연결 줄과 같은 순서로 만든 앱이에요: 에러 처리 → 라우터 → 프론트(맨 마지막)."""
    return TestClient(build_app(coll))


@pytest.fixture
def insert_post(coll):
    """글 하나를 넣고 id 문자열을 돌려줘요.

    안 준 필드는 글 쓰기 API로 만든 글과 같은 모양이 되게 채워요. title·body·author·created_at은
    테스트용 예시 값이고, view_count 0 · comment_count 0 · comments []는 글 쓰기 API가 넣는 기본값과 같아요.
    """

    def _insert(**fields):
        doc = {
            "title": "제목",
            "body": "본문",
            "author": "student01",
            "tags": [],
            "created_at": "2026-12-11T10:00:00",
            "view_count": 0,
            "comment_count": 0,
            "comments": [],
        }
        doc.update(fields)
        return str(coll.insert_one(doc).inserted_id)

    return _insert
