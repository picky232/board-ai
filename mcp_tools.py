"""게시판 기능을 AI가 부를 수 있는 '도구'로 묶은 파일이에요 (LMS §8 MCP).

- 도구 3개: detect_duplicate, get_post, suggest_tags (12-15 밤 상철님 선택)
- 형태: 일반 파이썬 함수 + 테스트로 확인해요. MCP SDK 서버는 쓰지 않아요 (12-15 밤 상철님 선택)
- Agent(agent.py)와 테스트(tests/test_mcp_tools.py)는 BoardTools 객체의 call()로 도구를 불러요
- 누가 썼나: 뼈대(이름·입출력·TOOL_SPECS)는 Claude가 12-15 밤에 썼어요. __init__, get_post 첫 버전, call() 성공 경로는
  상철님이 12-16 오전에 썼어요. 나머지 몸통은 12-16 13:40부터 Claude가 마무리했어요
  (상철님 선택 "Claude가 마무리". 이유: MCP는 캡스톤에서 이미 써 봤고 여기서는 DB를 꺼내는 함수뿐이에요)
- 계약은 api-design.md §10
- import할 때 실행되는 코드는 두지 않아요. DB 컬렉션과 rag 객체는 main.py가 만들어서 넘겨줘요
"""
import json
import logging
import time
from collections import Counter
from datetime import datetime
from pathlib import Path

from bson import ObjectId
from bson.errors import InvalidId

# 도구 호출 로그의 기본 위치예요. 이 파일 옆 logs/tool_calls.jsonl이에요 (12-16 11:05 상철님 선택)
# 서버를 어느 폴더에서 켜도 같은 곳에 쌓이게, 현재 폴더가 아니라 이 파일 위치를 기준으로 잡아요.
DEFAULT_LOG_PATH = Path(__file__).resolve().parent / "logs" / "tool_calls.jsonl"

# suggest_tags가 돌려주는 태그 최대 개수 (12-16 13:3x 상철님 선택 5개)
MAX_TAGS = 5

_logger = logging.getLogger(__name__)

# Gemini 함수 호출에 넘길 도구 설명이에요: 이름 · 설명 · 입력 모양(JSON Schema) — [Claude 제안, 확인 필요]
# Gemini는 이 설명만 보고 어떤 도구를 언제 부를지 골라요. description 문장이 곧 모델이 읽는 사용 설명서예요.
TOOL_SPECS = [
    {
        "name": "detect_duplicate",
        "description": "새 글 초안(제목·본문)과 비슷한 기존 게시글을 찾아요. 이미 같은 질문이 올라왔는지 판단할 때 써요.",
        "parameters": {
            "type": "object",
            "properties": {
                "title": {"type": "string", "description": "새 글 제목. 없으면 빈 문자열"},
                "body": {"type": "string", "description": "새 글 본문"},
            },
            "required": ["body"],
        },
    },
    {
        "name": "get_post",
        "description": "게시글 id로 제목·본문·태그·댓글을 가져와요. 비슷한 글의 내용을 자세히 확인할 때 써요.",
        "parameters": {
            "type": "object",
            "properties": {
                "post_id": {"type": "string", "description": "게시글 id (24자리 16진수 문자열)"},
            },
            "required": ["post_id"],
        },
    },
    {
        "name": "suggest_tags",
        "description": "새 글 초안(제목·본문)과 비슷한 기존 글들의 태그를 많이 나온 순서로 추천해요.",
        "parameters": {
            "type": "object",
            "properties": {
                "title": {"type": "string", "description": "새 글 제목. 없으면 빈 문자열"},
                "body": {"type": "string", "description": "새 글 본문"},
            },
            "required": ["body"],
        },
    },
]


class ToolError(Exception):
    """도구가 실패했을 때 던지는 예외예요. call()이 잡아서 실패 응답 모양으로 바꿔요.

    code는 api-design.md §5와 같은 값을 써요: VALIDATION_ERROR, NOT_FOUND, INTERNAL_ERROR.
    도구 이름이 TOOL_SPECS에 없을 때는 UNKNOWN_TOOL — [Claude 제안, 확인 필요]
    """

    def __init__(self, code: str, message: str) -> None:
        super().__init__(message)
        self.code = code
        self.message = message


# 도구 이름 → TOOL_SPECS 항목. call()이 입력 검증할 때 찾아봐요.
_SPECS_BY_NAME = {spec["name"]: spec for spec in TOOL_SPECS}


class BoardTools:
    """게시판 도구 3개와, 도구를 부르는 입구 call()을 가진 객체예요.

    main.py에서 rag처럼 맨 바깥에서 한 번 만들어 두고, agent.BoardAgent에 넘겨요.
    """

    def __init__(self, posts, rag, log_path=DEFAULT_LOG_PATH) -> None:
        """도구들이 같이 쓸 재료를 객체에 담아 둬요.

        - posts: main.py의 posts 컬렉션 (pymongo Collection)
        - rag: main.py의 rag (BoardRAG 객체). detect_duplicate와 suggest_tags가 검색에 써요
        - log_path: 도구 호출 로그 파일. 테스트는 pytest의 tmp_path 안 경로를 넘겨서 진짜 logs/에 안 써요
          (12-16 13:3x 상철님 선택)
        """
        self.posts = posts
        self.rag = rag
        self.log_path = Path(log_path)

    # ------------------------------------------------------------------
    # 도구 3개 (call()이 입력을 검증한 뒤에 불러요)
    # ------------------------------------------------------------------

    def get_post(self, post_id: str) -> dict:
        """글 id 하나 → 그 글의 제목·본문·태그·댓글.

        in:  post_id (24자리 16진수 문자열)
        out: {"id": str, "title": str, "body": str, "tags": [str, ...],
              "comments": [{"author": str, "body": str}, ...]}
        실패: id 모양이 틀림 → ToolError("VALIDATION_ERROR", "post_id는 24자리 16진수 글 id여야 해요")
              없는 글 → ToolError("NOT_FOUND", "글을 찾을 수 없어요")

        정한 것: 모양이 틀린 id는 없는 글(NOT_FOUND)과 구분해서 VALIDATION_ERROR예요 (12-16 13:3x 상철님 선택).
                 부르는 쪽이 Gemini라서, 제목을 id 칸에 잘못 넣었다는 걸 알아채고 다시 부를 수 있게요.
                 사람이 보는 상세 화면 API(board_api._parse_object_id)는 그대로 404예요.
        """
        try:
            object_id = ObjectId(post_id)
        except (InvalidId, TypeError):
            raise ToolError("VALIDATION_ERROR", "post_id는 24자리 16진수 글 id여야 해요")

        doc = self.posts.find_one({"_id": object_id})
        if doc is None:
            raise ToolError("NOT_FOUND", "글을 찾을 수 없어요")

        # DB 문서를 그대로 돌려주지 않고 out 모양으로 다시 만들어요.
        # _id(ObjectId)가 섞이면 Gemini에 넘길 때와 로그(JSON)에 쓸 때 깨져요. created_at·view_count 같은 칸도 빼요.
        return {
            "id": str(doc["_id"]),
            "title": doc["title"],
            "body": doc["body"],
            "tags": list(doc.get("tags") or []),
            "comments": [{"author": c["author"], "body": c["body"]} for c in doc.get("comments", [])],
        }

    def detect_duplicate(self, title: str, body: str) -> dict:
        """새 글 초안 → 비슷한 기존 글 후보.

        in:  title (빈 문자열 가능), body
        out: {"candidates": [{"id": str, "title": str}, ...]}
             최대 2개, 점수 없음. "중복 가능성" 판단은 Agent가 get_post로 원글을 읽고 최종 답에서 해요

        정한 것: 후보는 rag.search() 그대로, 점수 없이 (12-16 10:47 상철님 선택 B)
        후보를 고르는 규칙은 _candidate_posts()에 있어요 (suggest_tags와 같이 써요)
        """
        posts = self._candidate_posts(title, body)
        return {"candidates": [{"id": str(post["_id"]), "title": post["title"]} for post in posts]}

    def suggest_tags(self, title: str, body: str) -> dict:
        """새 글 초안 → 추천 태그.

        in:  title (빈 문자열 가능), body
        out: {"tags": [str, ...]}
             rag.search() 후보 글(최대 2개, detect_duplicate와 같아요)의 태그를 많이 나온 순서로

        정한 것:
        - 추천 방법은 (A) 비슷한 글들의 태그를 많이 나온 순서로 (12-16 10:57 상철님 선택 A)
        - 최대 MAX_TAGS(5)개, 나온 횟수가 같으면 먼저 나온 순서 (본문 후보 글의 태그 순서 → 댓글 후보 글)
          (12-16 13:3x 상철님 선택)
        """
        counts = Counter()
        for post in self._candidate_posts(title, body):
            counts.update(post.get("tags") or [])

        # most_common()은 횟수가 같으면 먼저 센 순서를 그대로 지켜요 (파이썬 공식 문서에 적힌 동작이에요).
        # 그래서 따로 정렬하지 않아도 "먼저 나온 순서"가 돼요.
        return {"tags": [tag for tag, _count in counts.most_common(MAX_TAGS)]}

    # ------------------------------------------------------------------
    # 도구를 부르는 입구
    # ------------------------------------------------------------------

    def call(self, name: str, args: dict) -> dict:
        """Agent와 테스트가 도구를 부르는 입구 하나예요.

        in:  name (TOOL_SPECS에 있는 도구 이름), args (그 도구의 입력 dict)
        out: 성공 {"ok": True, "result": 도구가 돌려준 dict}
             실패 {"ok": False, "error": {"code": str, "message": str}}
             실패해도 예외를 밖으로 던지지 않고 이 모양으로 돌려줘요. Agent가 실패 이유를 최종 답에 넣어야 해서요.

        LMS §8 필수 항목:
        - [x] 입력 검증 (_validate)
        - [x] 에러 응답 (위 실패 모양)
        - [x] 호출 로그 (_write_log)

        정한 것:
        - 로그는 logs/tool_calls.jsonl 파일에 호출 1번당 JSON 한 줄씩 (12-16 11:05 상철님 선택 A)
        - 테스트는 log_path로 임시 폴더를 넘겨요 (12-16 13:3x 상철님 선택)
        - 예상하지 못한 예외는 INTERNAL_ERROR로 바꾸고, 자세한 내용은 로그의 detail 칸에만 남겨요 — [Claude 제안, 확인 필요]
        """
        started = time.perf_counter()
        detail = None
        try:
            clean_args = self._validate(name, args)
            # name은 _validate에서 TOOL_SPECS에 있는 이름인지 확인했어요. 그래서 도구 3개 말고 다른 메서드는 못 불러요.
            result = getattr(self, name)(**clean_args)
            out = {"ok": True, "result": result}
        except ToolError as error:
            out = {"ok": False, "error": {"code": error.code, "message": error.message}}
        except Exception as error:  # "어떤 실패든 밖으로 던지지 않는다"는 계약이라 넓게 잡아요
            out = {"ok": False, "error": {"code": "INTERNAL_ERROR", "message": "도구를 실행하다 예상하지 못한 오류가 났어요"}}
            detail = repr(error)

        self._write_log(name, args, out, detail, started)
        return out

    # ------------------------------------------------------------------
    # 도우미 (이름이 _로 시작해요. 도구가 아니라서 Gemini에게 안 보여요)
    # ------------------------------------------------------------------

    def _validate(self, name, args) -> dict:
        """call()의 입력 검증이에요. 통과하면 도구 함수에 넘길 dict를 돌려줘요.

        규칙은 TOOL_SPECS의 parameters를 그대로 따라요 — [Claude 제안, 확인 필요]
        - TOOL_SPECS에 없는 도구 이름 → UNKNOWN_TOOL
        - 필수 칸(required)이 없거나, 문자열이 아니거나, 앞뒤 공백을 빼면 비었음 → VALIDATION_ERROR
        - 필수가 아닌 칸(title)은 없으면 ""
        - 앞뒤 공백은 빼고 넘겨요 (board_api의 글·댓글 검증과 같아요)
        - TOOL_SPECS에 없는 칸은 무시해요. Gemini가 가끔 칸을 덧붙여도 실패하지 않게요
        """
        spec = _SPECS_BY_NAME.get(name)
        if spec is None:
            raise ToolError("UNKNOWN_TOOL", f"없는 도구예요: {name}")
        if not isinstance(args, dict):
            raise ToolError("VALIDATION_ERROR", "args는 dict여야 해요")

        params = spec["parameters"]
        clean = {}
        for field in params["properties"]:
            value = args.get(field)
            if value is None:
                if field in params["required"]:
                    raise ToolError("VALIDATION_ERROR", f"{field} 칸이 없어요")
                value = ""
            if not isinstance(value, str):
                raise ToolError("VALIDATION_ERROR", f"{field} 칸은 문자열이어야 해요")
            value = value.strip()
            if field in params["required"] and not value:
                raise ToolError("VALIDATION_ERROR", f"{field} 칸이 비어 있어요")
            clean[field] = value
        return clean

    def _candidate_posts(self, title: str, body: str) -> list[dict]:
        """rag.search()의 본문 1위 청크와 댓글 1위 청크가 가리키는 글 문서들이에요 (최대 2개).

        - 검색 문장: 제목이 있으면 "제목\\n본문", 없으면 본문만 — [Claude 제안, 확인 필요]
        - 순서: 본문 청크의 글 먼저, 댓글 청크의 글 다음 — [Claude 제안, 확인 필요]
        - 두 청크가 같은 글을 가리키면 1개만 넣어요 — [Claude 제안, 확인 필요]
        - 청크에는 post_id(ObjectId)와 text만 있고 제목·태그 칸이 따로 없어서, DB에서 글을 다시 꺼내요
        """
        query = f"{title}\n{body}" if title else body

        posts = []
        seen_ids = set()
        for chunk in self.rag.search(query):
            post_id = chunk["post_id"]
            if post_id in seen_ids:
                continue
            seen_ids.add(post_id)

            doc = self.posts.find_one({"_id": post_id}, {"title": 1, "tags": 1})
            if doc is not None:  # 검색 데이터를 만든 뒤에 지워진 글이면 건너뛰어요
                posts.append(doc)
        return posts

    def _write_log(self, name, args, out, detail, started) -> None:
        """호출 1번을 log_path 파일에 JSON 한 줄로 붙여요. 실패한 호출도 남겨요.

        한 줄 모양 — [Claude 제안, 확인 필요]:
        {"time": "2026-12-16T13:50:00", "tool": "get_post", "args": {...}, "ok": true,
         "error": null 또는 {"code", "message"}, "detail": null 또는 예외 내용, "ms": 걸린 시간(밀리초)}
        결과(result)는 길어서(본문 900자 등) 남기지 않아요.
        """
        record = {
            "time": datetime.now().isoformat(timespec="seconds"),  # 게시판 글과 같은 한국 시간, 시간대 표시 없음
            "tool": name,
            "args": args,
            "ok": out["ok"],
            "error": out.get("error"),
            "detail": detail,
            "ms": round((time.perf_counter() - started) * 1000, 1),
        }
        try:
            self.log_path.parent.mkdir(parents=True, exist_ok=True)
            # ensure_ascii=False: 한글을 \uXXXX로 바꾸지 않고 그대로 써요. encoding="utf-8": 윈도우 기본 인코딩으로 깨지지 않게요.
            with self.log_path.open("a", encoding="utf-8") as file:
                file.write(json.dumps(record, ensure_ascii=False, default=str) + "\n")
        except (OSError, TypeError, ValueError) as error:
            # 로그를 못 써도 call()은 예외를 던지지 않는다는 계약을 지켜요. 대신 서버 콘솔에 경고를 남겨요.
            _logger.warning("도구 호출 로그를 못 썼어요: %r", error)
