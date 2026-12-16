"""mcp_tools.BoardTools를 가짜 DB(mongomock)와 가짜 rag로 시험하는 파일이에요.

- 12-15 밤 Claude 작성: 준비물(fixture)과 시험 함수의 이름·호출 부분만 있었어요
- 12-16 오후 분담 변경 (상철님 선택): 기대값은 13:2x부터, 도구 몸통과 시험할 경우 고르기는 13:40부터 Claude가 맡아요
- 기대값은 코드 출력이 아니라 시드 원본(seed_db.load_seed())에서 만들어요. 그래야 코드가 틀렸을 때 잡혀요
- 상철님은 한 번 읽고 발표·코어타임에서 설명할 수 있으면 돼요. 빠진 경우가 보이면 말해 주세요
- 진짜 rag(KURE)는 불러오지 않아요. 진짜 BoardRAG와 붙여 보는 건 Agent를 붙일 때 /docs에서 해요
"""

import json
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "seed"))

import seed_db  # noqa: E402
from mcp_tools import MAX_TAGS, TOOL_SPECS, BoardTools  # noqa: E402

DRAFT_BODY = "프로세스와 스레드 차이를 공부했는데 문맥 교환 비용이 아직 헷갈립니다."  # 과제 10절 예시 초안


class FakeRag:
    """main.py의 rag 자리에 끼울 가짜예요. KURE를 불러오지 않아요.

    - search()가 돌려줄 값을 테스트에서 fake_rag.result에 정해 둬요
    - 도구가 어떤 검색 문장으로 불렀는지 fake_rag.question에 남겨요
    """

    def __init__(self) -> None:
        self.result = None
        self.question = None

    def search(self, question):
        self.question = question
        return self.result


@pytest.fixture
def seeded(coll):
    """시드 글 39개(댓글 포함)를 넣은 mongomock 컬렉션이에요. coll은 conftest.py의 준비물이에요."""
    posts, comments = seed_db.load_seed()
    coll.insert_many(seed_db.build_docs(posts, comments))
    return coll


@pytest.fixture
def fake_rag():
    return FakeRag()


@pytest.fixture
def log_path(tmp_path):
    """로그는 진짜 logs/ 대신, pytest가 테스트마다 새로 만들어 주는 임시 폴더에 써요 (12-16 상철님 선택)."""
    return tmp_path / "tool_calls.jsonl"


@pytest.fixture
def tools(seeded, fake_rag, log_path):
    return BoardTools(seeded, fake_rag, log_path=log_path)


@pytest.fixture
def seed_posts():
    """시드 원본의 글 목록이에요 (posts.json 순서 그대로). 기대값은 여기서 만들어요."""
    posts, _comments = seed_db.load_seed()
    return posts


def fake_chunk(seeded, title, kind):
    """rag.search()가 돌려주는 청크와 같은 모양의 가짜 청크예요.

    진짜 청크처럼 post_id는 문자열이 아니라 ObjectId예요. 문자열로 넣으면 가짜에서는 통과하고 진짜에서는 깨질 수 있어요.
    """
    chunk = {"post_id": seeded.find_one({"title": title})["_id"], "type": kind, "text": f"제목: {title}\n..."}
    if kind == "comment":
        chunk["comment_ids"] = []
    return chunk


def read_log(log_path):
    return [json.loads(line) for line in log_path.read_text(encoding="utf-8").splitlines()]


# ----------------------------------------------------------------------
# get_post
# ----------------------------------------------------------------------

def test_get_post_있는_글(tools, seeded):
    # 기대값은 DB가 아니라 시드 원본(posts.json, comments.json)에서 만들어요.
    # DB에서 꺼낸 값으로 기대값을 만들면, get_post가 DB에서 잘못 꺼내도 둘이 똑같이 틀려서 못 잡아요
    posts, comments = seed_db.load_seed()
    post = posts[0]  # "프로세스와 스레드, 메모리 구조로 정리해 봤어요" (시드에 이 제목은 하나뿐이에요)
    post_id = str(seeded.find_one({"title": post["title"]})["_id"])

    out = tools.call("get_post", {"post_id": post_id})

    expected = {
        "ok": True,
        "result": {
            "id": post_id,
            "title": post["title"],
            "body": post["body"],
            "tags": post["tags"],
            # DB 댓글에는 id, created_at도 있지만, get_post 결과에는 author와 body만 넣기로 했어요 (mcp_tools.py get_post의 out)
            "comments": [{"author": c["author"], "body": c["body"]} for c in comments[0]],
        },
    }
    assert out == expected


def test_get_post_댓글_없는_글(tools, seeded, seed_posts):
    post = seed_posts[5]  # "가상 메모리와 페이지 폴트, ..." (시드에서 댓글 0개)
    post_id = str(seeded.find_one({"title": post["title"]})["_id"])

    out = tools.call("get_post", {"post_id": post_id})

    assert out["ok"] is True
    assert out["result"]["comments"] == []


def test_get_post_없는_글(tools):
    out = tools.call("get_post", {"post_id": "0123456789abcdef01234567"})  # 모양은 맞지만 DB에 없는 id

    assert out == {"ok": False, "error": {"code": "NOT_FOUND", "message": "글을 찾을 수 없어요"}}


def test_get_post_id_모양이_틀림(tools):
    # Gemini가 id 대신 글 제목을 넣은 경우예요. 없는 글(NOT_FOUND)과 구분해요 (12-16 상철님 선택)
    out = tools.call("get_post", {"post_id": "프로세스와 스레드, 메모리 구조로 정리해 봤어요"})

    assert out == {"ok": False, "error": {"code": "VALIDATION_ERROR", "message": "post_id는 24자리 16진수 글 id여야 해요"}}


# ----------------------------------------------------------------------
# detect_duplicate
# ----------------------------------------------------------------------

def test_detect_duplicate_비슷한_초안(tools, fake_rag, seeded, seed_posts):
    body_post, comment_post = seed_posts[0], seed_posts[3]  # 프로세스와 스레드 글, 문맥 교환 글
    fake_rag.result = (fake_chunk(seeded, body_post["title"], "body"), fake_chunk(seeded, comment_post["title"], "comment"))

    out = tools.call("detect_duplicate", {"title": "", "body": DRAFT_BODY})

    expected = {
        "ok": True,
        "result": {
            "candidates": [  # 본문 청크의 글 먼저, 댓글 청크의 글 다음
                {"id": str(seeded.find_one({"title": body_post["title"]})["_id"]), "title": body_post["title"]},
                {"id": str(seeded.find_one({"title": comment_post["title"]})["_id"]), "title": comment_post["title"]},
            ]
        },
    }
    assert out == expected
    assert fake_rag.question == DRAFT_BODY  # 제목이 빈 문자열이면 본문만으로 검색해요


def test_detect_duplicate_제목이_있으면_같이_검색(tools, fake_rag, seeded, seed_posts):
    fake_rag.result = (fake_chunk(seeded, seed_posts[0]["title"], "body"), fake_chunk(seeded, seed_posts[3]["title"], "comment"))

    tools.call("detect_duplicate", {"title": "문맥 교환 질문", "body": DRAFT_BODY})

    assert fake_rag.question == "문맥 교환 질문\n" + DRAFT_BODY


def test_detect_duplicate_두_청크가_같은_글이면_1개(tools, fake_rag, seeded, seed_posts):
    post = seed_posts[0]
    fake_rag.result = (fake_chunk(seeded, post["title"], "body"), fake_chunk(seeded, post["title"], "comment"))

    out = tools.call("detect_duplicate", {"title": "", "body": DRAFT_BODY})

    expected_id = str(seeded.find_one({"title": post["title"]})["_id"])
    assert out == {"ok": True, "result": {"candidates": [{"id": expected_id, "title": post["title"]}]}}


# ----------------------------------------------------------------------
# suggest_tags
# ----------------------------------------------------------------------

def test_suggest_tags_초안(tools, fake_rag, seeded, seed_posts):
    # 후보 글 2개의 태그 (seed/posts.json):
    #   본문 후보 0번 글: OS, process, thread, memory
    #   댓글 후보 2번 글: OS, thread, synchronization, mutex
    # 나온 횟수: OS 2, thread 2, 나머지 1
    # → 2번 나온 것 먼저 (먼저 나온 순서: OS, thread), 1번 나온 것은 먼저 나온 순서 (process, memory, synchronization, mutex)
    # → 최대 5개라서 mutex는 잘려요
    fake_rag.result = (fake_chunk(seeded, seed_posts[0]["title"], "body"), fake_chunk(seeded, seed_posts[2]["title"], "comment"))

    out = tools.call("suggest_tags", {"title": "", "body": DRAFT_BODY})

    assert MAX_TAGS == 5  # 아래 기대값은 5개 기준이에요. 개수를 바꾸면 기대값도 같이 바꿔요
    assert out == {"ok": True, "result": {"tags": ["OS", "thread", "process", "memory", "synchronization"]}}


def test_suggest_tags_태그_없는_글(tools, fake_rag, seeded, seed_posts):
    # 시드 34번 "질문 있어요"는 태그가 []예요. 태그 없는 글이 섞여도 깨지지 않고 다른 글 태그만 나와요
    fake_rag.result = (fake_chunk(seeded, seed_posts[34]["title"], "body"), fake_chunk(seeded, seed_posts[7]["title"], "comment"))

    out = tools.call("suggest_tags", {"title": "", "body": DRAFT_BODY})

    assert out == {"ok": True, "result": {"tags": ["OS", "scheduling"]}}  # 7번 글 태그 그대로


# ----------------------------------------------------------------------
# call(): 입력 검증 · 에러 응답 · 호출 로그 (LMS §8)
# ----------------------------------------------------------------------

def test_call_없는_도구(tools):
    out = tools.call("delete_post", {"post_id": "0123456789abcdef01234567"})

    assert out == {"ok": False, "error": {"code": "UNKNOWN_TOOL", "message": "없는 도구예요: delete_post"}}


def test_call_필수_칸이_없음(tools):
    out = tools.call("detect_duplicate", {"title": "제목만 있어요"})

    assert out == {"ok": False, "error": {"code": "VALIDATION_ERROR", "message": "body 칸이 없어요"}}


def test_call_필수_칸이_공백뿐(tools):
    out = tools.call("detect_duplicate", {"title": "", "body": "   "})

    assert out == {"ok": False, "error": {"code": "VALIDATION_ERROR", "message": "body 칸이 비어 있어요"}}


def test_call_문자열이_아님(tools):
    out = tools.call("get_post", {"post_id": 123})

    assert out == {"ok": False, "error": {"code": "VALIDATION_ERROR", "message": "post_id 칸은 문자열이어야 해요"}}


def test_call_예상하지_못한_오류도_던지지_않음(tools, fake_rag):
    fake_rag.result = None  # 검색 결과가 이상하면 도구 안에서 TypeError가 나요

    out = tools.call("detect_duplicate", {"title": "", "body": DRAFT_BODY})  # 예외가 밖으로 나오면 여기서 테스트가 터져요

    assert out == {"ok": False, "error": {"code": "INTERNAL_ERROR", "message": "도구를 실행하다 예상하지 못한 오류가 났어요"}}


def test_call_호출마다_로그_한_줄(tools, log_path):
    tools.call("get_post", {"post_id": "0123456789abcdef01234567"})  # 실패 (NOT_FOUND)
    tools.call("delete_post", {})  # 실패 (UNKNOWN_TOOL)

    lines = read_log(log_path)

    assert len(lines) == 2
    assert [(line["tool"], line["ok"], line["error"]["code"]) for line in lines] == [
        ("get_post", False, "NOT_FOUND"),
        ("delete_post", False, "UNKNOWN_TOOL"),
    ]
    assert lines[0]["args"] == {"post_id": "0123456789abcdef01234567"}


def test_call_성공도_로그에_남고_한글이_그대로(tools, fake_rag, seeded, seed_posts, log_path):
    fake_rag.result = (fake_chunk(seeded, seed_posts[0]["title"], "body"), fake_chunk(seeded, seed_posts[3]["title"], "comment"))

    tools.call("detect_duplicate", {"title": "", "body": DRAFT_BODY})

    (line,) = read_log(log_path)
    assert line["ok"] is True and line["error"] is None
    assert DRAFT_BODY in log_path.read_text(encoding="utf-8")  # \uXXXX로 바뀌지 않고 한글 그대로 적혀요


def test_call_로그를_못_써도_던지지_않음(seeded, fake_rag, tmp_path):
    # 로그 경로에 폴더를 주면 파일로 열 수 없어서 OSError가 나요. 그래도 도구 결과는 그대로 돌려줘야 해요
    tools = BoardTools(seeded, fake_rag, log_path=tmp_path)

    out = tools.call("get_post", {"post_id": "0123456789abcdef01234567"})

    assert out["error"]["code"] == "NOT_FOUND"


def test_TOOL_SPECS_이름마다_도구_메서드가_있음():
    # Gemini는 TOOL_SPECS만 보고 도구를 불러요. 이름이 메서드와 어긋나면 call()이 못 찾아요
    for spec in TOOL_SPECS:
        assert callable(getattr(BoardTools, spec["name"], None)), spec["name"]
        assert set(spec["parameters"]["required"]) <= set(spec["parameters"]["properties"]), spec["name"]
