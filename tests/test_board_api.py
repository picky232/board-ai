"""board_api.py 단위 테스트예요. conftest의 앱(mongomock + 에러 처리 + 라우터 + 프론트)을 써요."""

import re

import pytest
from bson import ObjectId
from fastapi import FastAPI
from fastapi.testclient import TestClient
from pymongo.errors import PyMongoError

from board_api import INTERNAL_ERROR_MESSAGE, create_router, install_error_handlers
from conftest import build_app

ISO_SECONDS = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$")
LIST_ITEM_KEYS = {"id", "title", "author", "tags", "view_count", "comment_count", "created_at"}
DETAIL_KEYS = LIST_ITEM_KEYS | {"body", "comments"}


def assert_error(res, status, code):
    """§5 에러 모양인지 확인하고 message를 돌려줘요."""
    assert res.status_code == status, res.text
    data = res.json()
    assert set(data) == {"error"}
    assert set(data["error"]) == {"code", "message"}
    assert data["error"]["code"] == code
    assert isinstance(data["error"]["message"], str) and data["error"]["message"]
    return data["error"]["message"]


# ---- §1 글 목록 ----

def test_목록_기본_모양(client, insert_post):
    insert_post(title="첫 글", tags=["RAG"], comments=[{"id": "c1", "author": "a", "body": "b", "created_at": None}],
                comment_count=1)
    res = client.get("/api/posts")
    assert res.status_code == 200
    data = res.json()
    assert set(data) == {"items", "page", "size", "total"}
    assert (data["page"], data["size"], data["total"]) == (1, 20, 1)
    item = data["items"][0]
    assert set(item) == LIST_ITEM_KEYS  # body, comments, _id 없음
    assert isinstance(item["id"], str) and ObjectId.is_valid(item["id"])
    assert item["title"] == "첫 글" and item["tags"] == ["RAG"] and item["comment_count"] == 1


def test_목록_글이_없으면_빈_목록(client):
    res = client.get("/api/posts")
    assert res.status_code == 200
    assert res.json() == {"items": [], "page": 1, "size": 20, "total": 0}


def test_목록_최신순(client, insert_post):
    old = insert_post(created_at="2026-12-10T09:00:00")
    new = insert_post(created_at="2026-12-11T09:00:00")
    ids = [it["id"] for it in client.get("/api/posts").json()["items"]]
    assert ids == [new, old]


def test_목록_같은_시각이면_id_내림차순(client, coll):
    same = "2026-12-11T10:00:00"
    oids = [ObjectId() for _ in range(3)]  # 만든 순서대로 커지는 id
    for oid in oids:
        coll.insert_one({"_id": oid, "title": "t", "body": "b", "author": "a", "created_at": same})
    ids = [it["id"] for it in client.get("/api/posts").json()["items"]]
    assert ids == [str(o) for o in reversed(oids)]


def test_목록_페이지를_넘겨도_겹치거나_빠지는_글이_없음(client, insert_post):
    # 시드 데이터처럼 전부 같은 초에 쓴 글 23개
    all_ids = {insert_post(title=f"글{i}", created_at="2026-12-11T10:00:00") for i in range(23)}
    seen = []
    for page in (1, 2, 3):
        data = client.get("/api/posts", params={"page": page, "size": 10}).json()
        assert data["total"] == 23 and data["page"] == page and data["size"] == 10
        seen += [it["id"] for it in data["items"]]
    assert len(seen) == 23 and set(seen) == all_ids
    assert [len(client.get("/api/posts", params={"page": p, "size": 10}).json()["items"]) for p in (1, 2, 3)] == [10, 10, 3]


def test_목록_마지막_페이지_너머는_빈_목록과_진짜_total(client, insert_post):
    for _ in range(5):
        insert_post()
    data = client.get("/api/posts", params={"page": 99, "size": 10}).json()
    assert data == {"items": [], "page": 99, "size": 10, "total": 5}


def test_목록_아주_큰_page도_200(client, insert_post):
    insert_post()
    huge = 10**22
    res = client.get("/api/posts", params={"page": huge})
    assert res.status_code == 200
    assert res.json()["items"] == [] and res.json()["total"] == 1


def test_목록_size_경계(client, insert_post):
    insert_post()
    assert client.get("/api/posts", params={"size": 100}).status_code == 200
    assert client.get("/api/posts", params={"size": 1}).status_code == 200
    msg = assert_error(client.get("/api/posts", params={"size": 101}), 400, "VALIDATION_ERROR")
    assert "size" in msg and "100" in msg
    assert "size" in assert_error(client.get("/api/posts", params={"size": 0}), 400, "VALIDATION_ERROR")


@pytest.mark.parametrize("params, field", [({"page": 0}, "page"), ({"page": -3}, "page"),
                                           ({"size": "abc"}, "size"), ({"page": "1.5"}, "page")])
def test_목록_잘못된_쿼리는_400(client, params, field):
    msg = assert_error(client.get("/api/posts", params=params), 400, "VALIDATION_ERROR")
    assert field in msg


# ---- §2 글 상세 ----

def test_상세_기본_모양(client, insert_post):
    pid = insert_post(title="상세", body="본문입니다", tags=["OS"],
                      comments=[{"id": "c1", "author": "s2", "body": "댓글", "created_at": "2026-12-11T10:05:00"}],
                      comment_count=1)
    res = client.get(f"/api/posts/{pid}")
    assert res.status_code == 200
    data = res.json()
    assert set(data) == DETAIL_KEYS and "_id" not in data
    assert data["id"] == pid and data["body"] == "본문입니다" and data["tags"] == ["OS"]
    assert data["comments"] == [{"id": "c1", "author": "s2", "body": "댓글", "created_at": "2026-12-11T10:05:00"}]


def test_상세_볼_때마다_조회수_1씩(client, coll, insert_post):
    pid = insert_post()
    assert client.get(f"/api/posts/{pid}").json()["view_count"] == 1
    assert client.get(f"/api/posts/{pid}").json()["view_count"] == 2
    assert coll.find_one({"_id": ObjectId(pid)})["view_count"] == 2
    assert client.get("/api/posts").json()["items"][0]["view_count"] == 2


def test_상세_없는_글은_404(client):
    msg = assert_error(client.get(f"/api/posts/{ObjectId()}"), 404, "NOT_FOUND")
    assert msg == "글을 찾을 수 없어요"


@pytest.mark.parametrize("bad_id", ["abc", "z" * 24, "a" * 12, "665f1c2e9b1e8a3d4c5b6a7"])
def test_상세_형식이_틀린_id도_404(client, bad_id):
    assert_error(client.get(f"/api/posts/{bad_id}"), 404, "NOT_FOUND")


# ---- §4 댓글 쓰기 ----

def test_댓글_쓰기(client, coll, insert_post):
    pid = insert_post()
    res = client.post(f"/api/posts/{pid}/comments", json={"author": "  student04 ", "body": " 좋은 글이에요\n"})
    assert res.status_code == 201
    created = res.json()
    assert set(created) == {"id", "author", "body", "created_at"}  # 새 댓글만
    assert isinstance(created["id"], str) and created["id"]
    assert ISO_SECONDS.match(created["created_at"])
    assert created["author"] == "student04" and created["body"] == "좋은 글이에요"
    stored = coll.find_one({"_id": ObjectId(pid)})
    assert stored["comments"][0]["author"] == "student04"  # 공백을 뺀 값으로 저장
    assert stored["comments"][0]["body"] == "좋은 글이에요"


def test_댓글_두_개는_오래된_순_그리고_개수_증가(client, insert_post):
    pid = insert_post()
    first = client.post(f"/api/posts/{pid}/comments", json={"author": "a", "body": "첫째"}).json()
    second = client.post(f"/api/posts/{pid}/comments", json={"author": "b", "body": "둘째"}).json()
    detail = client.get(f"/api/posts/{pid}").json()
    assert detail["comment_count"] == 2
    assert [c["id"] for c in detail["comments"]] == [first["id"], second["id"]]
    assert first["id"] != second["id"]


def test_댓글_없는_글이면_404(client, coll):
    oid = ObjectId()
    assert_error(client.post(f"/api/posts/{oid}/comments", json={"author": "a", "body": "b"}), 404, "NOT_FOUND")
    assert coll.count_documents({}) == 0  # 없는 글을 새로 만들지 않아요


@pytest.mark.parametrize("bad_id", ["abc", "z" * 24, "a" * 12])
def test_댓글_형식이_틀린_id도_404(client, bad_id):
    assert_error(client.post(f"/api/posts/{bad_id}/comments", json={"author": "a", "body": "b"}), 404, "NOT_FOUND")


@pytest.mark.parametrize("payload, field", [
    ({"body": "내용"}, "author"),
    ({"author": "a", "body": "   "}, "body"),
    ({"author": "", "body": "내용"}, "author"),
    ({"author": 123, "body": "내용"}, "author"),
])
def test_댓글_검증_실패는_400과_필드_이름(client, insert_post, payload, field):
    pid = insert_post()
    msg = assert_error(client.post(f"/api/posts/{pid}/comments", json=payload), 400, "VALIDATION_ERROR")
    assert field in msg


def test_댓글_본문이_JSON이_아니면_400(client, insert_post):
    pid = insert_post()
    res = client.post(f"/api/posts/{pid}/comments", content=b"not json",
                      headers={"Content-Type": "application/json"})
    assert "요청 본문" in assert_error(res, 400, "VALIDATION_ERROR")


def test_댓글_본문이_UTF8도_아니면_400_한국어(client, insert_post):
    """UTF-8로도 못 읽는 바이트는 FastAPI가 검증 전에 HTTPException(400)을 던져요. 그때도 한국어 문구인지 봐요."""
    pid = insert_post()
    res = client.post(f"/api/posts/{pid}/comments", content=b'{"author": "\x80", "body": "b"}',
                      headers={"Content-Type": "application/json"})
    assert assert_error(res, 400, "VALIDATION_ERROR").startswith("요청 본문")


def test_상세_댓글은_시각_순서(client, insert_post):
    """거의 동시에 온 댓글 두 개는 배열 순서와 시각이 뒤바뀔 수 있어요. 응답은 시각 순서예요."""
    pid = insert_post(comments=[
        {"id": "late", "author": "a", "body": "1", "created_at": "2026-12-11T10:00:01"},
        {"id": "early", "author": "b", "body": "2", "created_at": "2026-12-11T10:00:00"},
        {"id": "same", "author": "c", "body": "3", "created_at": "2026-12-11T10:00:01"},
    ], comment_count=3)
    ids = [c["id"] for c in client.get(f"/api/posts/{pid}").json()["comments"]]
    assert ids == ["early", "late", "same"]  # 같은 초(late, same)는 배열 순서를 지켜요


def test_댓글_실패하면_저장도_안_됨(client, coll, insert_post):
    pid = insert_post()
    client.post(f"/api/posts/{pid}/comments", json={"author": "a", "body": " "})
    stored = coll.find_one({"_id": ObjectId(pid)})
    assert stored["comments"] == [] and stored["comment_count"] == 0


# ---- 옛날 모양 문서 (title/body/author/tags만 있는 글) ----

def test_옛날_모양_문서도_목록_상세_댓글이_동작(client, coll):
    oid = coll.insert_one({"title": "옛 글", "body": "옛 본문", "author": "old", "tags": ["x"]}).inserted_id
    coll.insert_one({"title": None, "body": "태그 없음", "author": "old2", "tags": None, "comments": [None]})

    items = client.get("/api/posts").json()["items"]
    assert len(items) == 2
    for item in items:
        assert set(item) == LIST_ITEM_KEYS
        assert isinstance(item["view_count"], int) and isinstance(item["comment_count"], int)
        assert isinstance(item["tags"], list) and isinstance(item["title"], str)
    old_item = next(it for it in items if it["id"] == str(oid))
    assert old_item == {"id": str(oid), "title": "옛 글", "author": "old", "tags": ["x"],
                        "view_count": 0, "comment_count": 0, "created_at": None}

    detail = client.get(f"/api/posts/{oid}").json()
    assert detail["view_count"] == 1 and detail["comment_count"] == 0
    assert detail["comments"] == [] and detail["created_at"] is None

    assert client.post(f"/api/posts/{oid}/comments", json={"author": "a", "body": "b"}).status_code == 201
    detail = client.get(f"/api/posts/{oid}").json()
    assert detail["comment_count"] == 1 and len(detail["comments"]) == 1

    other = next(it for it in items if it["id"] != str(oid))
    other_detail = client.get(f"/api/posts/{other['id']}").json()
    assert other_detail["title"] == "" and other_detail["tags"] == [] and other_detail["comments"] == []


def test_응답의_기본값은_DB에_다시_쓰지_않음(client, coll):
    oid = coll.insert_one({"title": "옛 글", "body": "b", "author": "a", "tags": []}).inserted_id
    client.get("/api/posts")
    assert set(coll.find_one({"_id": oid})) == {"_id", "title", "body", "author", "tags"}


# ---- §5 공통 에러 ----

def test_없는_주소는_404_우리_모양(client):
    msg = assert_error(client.get("/api/nothing-here"), 404, "NOT_FOUND")
    assert msg != "Not Found"
    assert_error(client.get("/no-such-page.html"), 404, "NOT_FOUND")


def test_허용_안_된_메서드는_405_우리_모양_그리고_Allow(client, insert_post):
    pid = insert_post()
    res = client.delete(f"/api/posts/{pid}")
    msg = assert_error(res, 405, "METHOD_NOT_ALLOWED")
    assert msg != "Method Not Allowed"
    assert "allow" in res.headers


def test_405_Allow_값은_프론트를_안_붙인_앱에서_정확(coll):
    app = FastAPI()
    install_error_handlers(app)
    app.include_router(create_router(coll))
    res = TestClient(app).post("/api/posts")  # 이 라우터의 /api/posts는 GET만 있어요
    assert_error(res, 405, "METHOD_NOT_ALLOWED")
    assert res.headers["allow"] == "GET"


def _app_that_explodes():
    app = FastAPI()
    install_error_handlers(app)

    @app.get("/boom")
    def boom():
        raise RuntimeError("mongodb+srv://user:pw@cluster0.secret-host.mongodb.net/ 연결 실패")

    return app


def test_예상_못_한_예외는_500_고정_문구():
    res = TestClient(_app_that_explodes(), raise_server_exceptions=False).get("/boom")
    msg = assert_error(res, 500, "INTERNAL_ERROR")
    assert msg == INTERNAL_ERROR_MESSAGE
    assert "secret-host" not in res.text and "pw" not in res.text and "RuntimeError" not in res.text


def test_예상_못_한_예외는_응답_뒤에_다시_던져짐():
    """Starlette가 500 응답을 보낸 뒤 예외를 다시 던져서 uvicorn이 traceback을 남겨요. 그 동작에 기대고 있어서 확인해요."""
    with pytest.raises(RuntimeError):
        TestClient(_app_that_explodes()).get("/boom")


class _BrokenCollection:
    """DB가 죽었을 때처럼 모든 호출에서 드라이버 에러를 던지는 가짜 컬렉션이에요."""

    def __getattr__(self, name):
        def fail(*args, **kwargs):
            raise PyMongoError("connection to mongodb+srv://user:pw@cluster0.secret-host.mongodb.net/ refused")
        return fail


@pytest.mark.parametrize("method, path", [
    ("GET", "/api/posts"),
    ("GET", f"/api/posts/{ObjectId()}"),
    ("POST", f"/api/posts/{ObjectId()}/comments"),
])
def test_DB_에러도_500_고정_문구(method, path):
    client = TestClient(build_app(_BrokenCollection()), raise_server_exceptions=False)
    res = client.request(method, path, json={"author": "a", "body": "b"} if method == "POST" else None)
    assert assert_error(res, 500, "INTERNAL_ERROR") == INTERNAL_ERROR_MESSAGE
    assert "secret-host" not in res.text


# ---- DB 명령을 몇 번, 어떻게 보내는지 (응답만 봐서는 안 보이는 성질) ----

class _RecordingCollection:
    """실제 일은 mongomock 컬렉션에 넘기고, 어떤 메서드를 어떤 인자로 불렀는지 적어 두는 감시용 포장이에요.

    "조회수를 한 번의 명령으로 올리는가" 같은 성질은 요청을 하나씩 보내는 테스트로는 안 보여요.
    두 번으로 나눠도 응답 숫자는 같게 나오거든요. 그래서 보낸 명령 자체를 확인해요.
    """

    def __init__(self, inner):
        self.inner = inner
        self.calls = []

    def __getattr__(self, name):
        target = getattr(self.inner, name)
        if not callable(target):
            return target

        def record(*args, **kwargs):
            self.calls.append((name, args, kwargs))
            return target(*args, **kwargs)

        return record

    def names(self):
        return [name for name, _, _ in self.calls]


def test_상세는_명령_한_번으로_조회수를_올리고_읽음(coll, insert_post):
    pid = insert_post()
    rec = _RecordingCollection(coll)
    assert TestClient(build_app(rec)).get(f"/api/posts/{pid}").json()["view_count"] == 1
    assert rec.names() == ["find_one_and_update"]  # find_one + update_one 두 번이 아니에요
    _, args, _ = rec.calls[0]
    assert args[1] == {"$inc": {"view_count": 1}}


def test_댓글은_push와_inc를_update_한_번에(coll, insert_post):
    pid = insert_post()
    rec = _RecordingCollection(coll)
    res = TestClient(build_app(rec)).post(f"/api/posts/{pid}/comments", json={"author": "a", "body": "b"})
    assert res.status_code == 201
    assert rec.names() == ["update_one"]
    _, args, _ = rec.calls[0]
    assert set(args[1]) == {"$push", "$inc"} and args[1]["$inc"] == {"comment_count": 1}


def test_마지막_페이지_너머는_skip_쿼리를_안_보냄(coll, insert_post):
    insert_post()
    rec = _RecordingCollection(coll)
    res = TestClient(build_app(rec)).get("/api/posts", params={"page": 10**22})
    assert res.status_code == 200 and res.json()["items"] == []
    assert rec.names() == ["count_documents"]  # find(…).skip(아주 큰 수)를 만들지 않아요


# ---- 프론트 연결 ----

def test_프론트_루트에_붙이면_파일이_보임(client):
    res = client.get("/index.html")
    assert res.status_code == 200 and res.headers["content-type"].startswith("text/html")
    assert client.get("/").content == res.content  # @app.get("/")이 없는 앱이라 "/"에서 index.html이 나와요
    res = client.get("/style.css")
    assert res.status_code == 200 and res.headers["content-type"].startswith("text/css")
    assert client.get("/api.js").status_code == 200


def test_프론트_static에_붙이면_static_아래에서_보임(coll):
    client = TestClient(build_app(coll, "/static"))
    assert client.get("/static/index.html").status_code == 200
    res = client.get("/static/")
    assert res.status_code == 200 and res.headers["content-type"].startswith("text/html")
    assert res.content == client.get("/static/index.html").content
    assert client.get("/static/style.css").status_code == 200
    assert_error(client.get("/index.html"), 404, "NOT_FOUND")
    assert client.get("/api/posts").status_code == 200
