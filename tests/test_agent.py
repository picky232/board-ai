"""agent.BoardAgent를 가짜 Gemini(FakeClient)와 가짜 rag로 시험하는 파일이에요 (12-16 Claude 작성).

- 가짜 Gemini는 미리 정해 둔 응답을 순서대로 돌려줘요. 진짜 Gemini는 부르지 않아요
- 도구는 진짜 BoardTools + 시드를 넣은 mongomock이에요. 그래서 도구 결과는 실제 코드가 만든 값이에요
- run() 설명의 LMS §9 필수 항목 7개를 하나씩 확인해요
- 진짜 Gemini로 돌려 보는 건 이 파일 밖(스크래치 스크립트, /docs)에서 해요
"""

import json
import sys
from pathlib import Path
from types import SimpleNamespace

import pytest
from google.genai import types

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "seed"))

import seed_db  # noqa: E402
from agent import MAX_STEPS, REQUEST_TYPES, BoardAgent  # noqa: E402
from mcp_tools import BoardTools  # noqa: E402

PROCESS_TITLE = "프로세스와 스레드, 메모리 구조로 정리해 봤어요"  # 시드 0번 글
SWITCH_TITLE = "문맥 교환(context switch)은 정확히 언제 일어나나요?"  # 시드 3번 글


# ----------------------------------------------------------------------
# 가짜 Gemini
# ----------------------------------------------------------------------

def call(name, **args):
    """가짜 Gemini가 "이 도구를 이 입력으로 불러 줘"라고 할 때의 호출 하나예요."""
    return SimpleNamespace(name=name, args=args, id=None)


def reply(text=None, calls=None):
    """가짜 Gemini 응답 하나예요. run()이 쓰는 칸(text, function_calls, candidates[0].content)만 있어요."""
    model_turn = types.Content(role="model", parts=[types.Part(text="(가짜 모델 턴)")])
    return SimpleNamespace(text=text, function_calls=calls, candidates=[SimpleNamespace(content=model_turn)])


class FakeClient:
    """client.models.generate_content(...)를 흉내 내요. 받은 요청은 self.requests에 쌓아요."""

    def __init__(self, responses):
        self.models = self
        self.responses = list(responses)
        self.requests = []

    def generate_content(self, *, model, contents, config):
        self.requests.append({"contents": list(contents) if isinstance(contents, list) else contents, "config": config})
        next_one = self.responses.pop(0)
        if isinstance(next_one, Exception):
            raise next_one
        return next_one


class FakeRag:
    """rag.search()가 돌려주는 모양 그대로 (본문 청크, 댓글 청크) 두 개를 돌려줘요. post_id는 진짜처럼 ObjectId예요."""

    def __init__(self, posts):
        self.posts = posts
        self.question = None

    def search(self, question):
        self.question = question
        body_id = self.posts.find_one({"title": PROCESS_TITLE})["_id"]
        comment_id = self.posts.find_one({"title": SWITCH_TITLE})["_id"]
        return (
            {"post_id": body_id, "type": "body", "text": f"제목: {PROCESS_TITLE}\n\n본문:\n..."},
            {"post_id": comment_id, "type": "comment", "comment_ids": [], "text": f"제목: {SWITCH_TITLE}\n\n댓글:\n..."},
        )


# ----------------------------------------------------------------------
# 준비물
# ----------------------------------------------------------------------

@pytest.fixture
def seeded(coll):
    posts, comments = seed_db.load_seed()
    coll.insert_many(seed_db.build_docs(posts, comments))
    return coll


@pytest.fixture
def tool_log(tmp_path):
    return tmp_path / "tool_calls.jsonl"


@pytest.fixture
def agent_log(tmp_path):
    return tmp_path / "agent_runs.jsonl"


@pytest.fixture
def make_agent(seeded, tool_log, agent_log):
    """가짜 Gemini 응답 목록을 받아 Agent를 만들어요. 로그는 둘 다 임시 폴더에 써요."""

    def _make(responses):
        client = FakeClient(responses)
        rag = FakeRag(seeded)
        agent = BoardAgent(BoardTools(seeded, rag, log_path=tool_log), rag, client, log_path=agent_log)
        return agent, client, rag

    return _make


def id_of(seeded, title):
    return str(seeded.find_one({"title": title})["_id"])


def read_lines(path):
    return [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines()]


def mode_of(request):
    return request["config"].tool_config.function_calling_config.mode


# ----------------------------------------------------------------------
# 1. 요청 유형 분류 (classify)
# ----------------------------------------------------------------------

def test_classify_Gemini가_고른_키(make_agent):
    agent, client, _ = make_agent([reply("duplicate_check")])

    assert agent.classify("이 질문 올려도 될까요?") == "duplicate_check"
    config = client.requests[0]["config"]
    assert config.response_mime_type == "text/x.enum"  # 4개 중 하나만 답하게 강제해요
    assert config.response_schema["enum"] == list(REQUEST_TYPES)


def test_classify_목록_밖_답이면_board_qa(make_agent):
    agent, _, _ = make_agent([reply("something_else")])

    assert agent.classify("아무 요청") == "board_qa"


def test_유형마다_Gemini_지시가_달라요(make_agent):
    agent, client, _ = make_agent([reply("duplicate_check"), reply("답"), reply("board_qa"), reply("답")])

    agent.run("이 질문 올려도 될까요?")
    agent.run("오늘 점심 뭐 먹지?")

    duplicate_instruction = client.requests[1]["config"].system_instruction
    qa_instruction = client.requests[3]["config"].system_instruction
    assert "중복 가능성" in duplicate_instruction and "중복 가능성" not in qa_instruction


# ----------------------------------------------------------------------
# 2. RAG 검색이나 도구를 최소 1번 호출
# ----------------------------------------------------------------------

def test_도구를_안_골라도_RAG는_1번_불러요(make_agent, seeded):
    request = "오늘 점심 뭐 먹지?"
    agent, client, rag = make_agent([reply("board_qa"), reply("게시판 글에서 근거를 찾지 못했어요.")])

    out = agent.run(request)

    assert rag.question == request
    assert out["steps"] == [{"step": 0, "tool": "rag_search", "args": {"question": request}, "ok": True, "error": None}]
    assert out["tools_used"] == ["rag_search"]
    first_message = client.requests[1]["contents"][0].parts[0].text
    assert id_of(seeded, PROCESS_TITLE) in first_message  # 검색 결과(글 id)가 Gemini에게 넘어가요


# ----------------------------------------------------------------------
# 과제 10절 흐름: 여러 도구를 한 번에 + 이어서 get_post
# ----------------------------------------------------------------------

def test_중복확인_흐름(make_agent, seeded, tool_log):
    draft = "프로세스와 스레드 차이를 공부했는데 문맥 교환 비용이 아직 헷갈립니다."
    switch_id = id_of(seeded, SWITCH_TITLE)
    agent, client, _ = make_agent([
        reply("duplicate_check"),
        reply(calls=[call("detect_duplicate", title="", body=draft), call("suggest_tags", title="", body=draft)]),
        reply(calls=[call("get_post", post_id=switch_id)]),
        reply("중복 가능성: 높음 ..."),
    ])

    out = agent.run(f"{draft} 이 질문을 게시판에 올려도 될까요?")

    assert out["type"] == "duplicate_check"
    assert out["tools_used"] == ["rag_search", "detect_duplicate", "suggest_tags", "get_post"]
    assert [s["ok"] for s in out["steps"]] == [True, True, True, True]
    assert out["answer"] == "중복 가능성: 높음 ...\n\n사용한 도구: rag_search, detect_duplicate, suggest_tags, get_post"

    # 한 번에 2개를 고르면 결과도 2개를 같은 순서로 돌려줘요 (수가 다르면 진짜 Gemini는 400 오류)
    returned = client.requests[2]["contents"][-1].parts
    assert [p.function_response.name for p in returned] == ["detect_duplicate", "suggest_tags"]
    assert len(read_lines(tool_log)) == 3  # 도구는 BoardTools.call()로 3번 실행됐어요


# ----------------------------------------------------------------------
# 3. 최대 반복 횟수
# ----------------------------------------------------------------------

def test_최대_반복에서_멈추고_마지막엔_도구를_막아요(make_agent):
    endless = [reply(calls=[call("detect_duplicate", title="", body=f"초안 {i}")]) for i in range(MAX_STEPS - 1)]
    agent, client, _ = make_agent([reply("board_qa"), *endless, reply("여기까지 찾은 걸로 답해요")])

    out = agent.run("비슷한 글 계속 찾아줘")

    loop_requests = client.requests[1:]
    assert len(loop_requests) == MAX_STEPS
    assert [mode_of(r) for r in loop_requests] == ["AUTO"] * (MAX_STEPS - 1) + ["NONE"]
    assert out["answer"].startswith("여기까지 찾은 걸로 답해요")


def test_마지막에도_도구를_고르면_대신_답을_채워요(make_agent):
    stubborn = [reply(calls=[call("detect_duplicate", title="", body=f"초안 {i}")]) for i in range(MAX_STEPS)]
    agent, _, _ = make_agent([reply("board_qa"), *stubborn])

    out = agent.run("비슷한 글 계속 찾아줘")

    assert out["answer"].startswith("답을 만들지 못했어요.")


# ----------------------------------------------------------------------
# 4. 같은 도구 무한 반복 막기
# ----------------------------------------------------------------------

def test_같은_호출은_다시_실행하지_않아요(make_agent, seeded, tool_log):
    post_id = id_of(seeded, PROCESS_TITLE)
    agent, _, _ = make_agent([
        reply("comment_summary"),
        reply(calls=[call("get_post", post_id=post_id)]),
        reply(calls=[call("get_post", post_id=post_id)]),  # 똑같은 호출을 또 해요
        reply("댓글 정리 ..."),
    ])

    out = agent.run("프로세스와 스레드 글 댓글 정리해줘")

    assert len(read_lines(tool_log)) == 1  # 진짜 실행은 1번뿐이에요
    assert out["steps"][2]["error"]["code"] == "REPEATED_CALL"
    assert out["tools_used"] == ["rag_search", "get_post"]
    assert "도구 실패" not in out["answer"]  # 막은 건 도구가 실패한 게 아니라서 실패 줄에는 안 넣어요


# ----------------------------------------------------------------------
# 5·6. 도구 실패 이유와 사용한 도구 목록을 최종 답에
# ----------------------------------------------------------------------

def test_도구_실패_이유가_답_끝에_붙어요(make_agent):
    agent, _, _ = make_agent([
        reply("comment_summary"),
        reply(calls=[call("get_post", post_id="프로세스 글")]),  # id 자리에 제목을 넣은 경우
        reply("글을 못 찾았어요."),
    ])

    out = agent.run("프로세스 글 댓글 정리해줘")

    assert out["answer"] == (
        "글을 못 찾았어요.\n\n사용한 도구: rag_search, get_post\n"
        "도구 실패: get_post — post_id는 24자리 16진수 글 id여야 해요 (VALIDATION_ERROR)"
    )


# ----------------------------------------------------------------------
# 7. 실행 과정 로그 저장
# ----------------------------------------------------------------------

def test_실행마다_로그_한_줄(make_agent, agent_log):
    agent, _, _ = make_agent([reply("board_qa"), reply("답이에요")])

    out = agent.run("프로세스와 스레드 차이가 뭐야?")

    (line,) = read_lines(agent_log)
    assert line["request"] == "프로세스와 스레드 차이가 뭐야?"
    assert line["type"] == "board_qa" and line["answer"] == out["answer"] and line["steps"] == out["steps"]
    assert "프로세스" in agent_log.read_text(encoding="utf-8")  # 한글이 \uXXXX로 안 바뀌어요


def test_Gemini가_실패하면_로그를_남기고_예외를_던져요(make_agent, agent_log):
    agent, _, _ = make_agent([reply("board_qa"), RuntimeError("Gemini 연결 실패")])

    with pytest.raises(RuntimeError):
        agent.run("프로세스와 스레드 차이가 뭐야?")

    (line,) = read_lines(agent_log)
    assert "Gemini 연결 실패" in line["error"]


def test_결과는_JSON으로_바꿀_수_있어요(make_agent):
    # rag 청크의 ObjectId가 결과에 섞이면 FastAPI가 응답을 못 만들고 500이 나요
    agent, _, _ = make_agent([reply("board_qa"), reply("답")])

    json.dumps(agent.run("질문"), ensure_ascii=False)


def test_만들_때는_아무것도_부르지_않아요():
    # main.py는 테스트에서 ai.client=None, search() 없는 가짜 rag로 import돼요. 만들기만 해서는 깨지면 안 돼요
    BoardAgent(tools=None, rag=None, client=None)
