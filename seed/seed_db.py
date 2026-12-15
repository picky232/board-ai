"""seed_db.py — seed/posts.json 글 39개와 seed/comments.json 댓글 44개를 MongoDB에 넣는 스크립트예요.

Claude 작성 (2026-12-11, 상철님 결정: 넣는 코드 = Claude, 작성 시각 = 지난 4주에 흩뿌림).

왜 글쓰기 API(POST /api/posts)를 안 거치나요?
- API로 넣으면 created_at이 "넣은 시각"이 돼서 39개가 몇 초 안에 몰려요.
- 주간 리포트·기간 검색을 시연하려면 날짜가 퍼져 있어야 해서, DB에 직접 넣으면서 날짜를 정해요.
- 대신 문서 모양은 main.py 글쓰기 API와 board_api.py 댓글 API가 만드는 모양과 똑같이 맞춰요.

실행 (Week16\\board-ai 폴더에서, Terminal 탭):
    & "C:\\Users\\Beak\\tools\\op\\op.exe" run --env-file ..\\.env -- python seed\\seed_db.py

안전장치:
- seed 글 제목이 하나라도 이미 DB에 있으면 아무것도 안 넣고 멈춰요. (두 번 넣기 방지)
- 이 스크립트는 아무것도 지우지 않아요.
- 접속 주소와 비밀번호는 출력하지 않아요.
"""

import json
import os
import random
import sys
from datetime import datetime, timedelta
from pathlib import Path

from bson import ObjectId

SEED_DIR = Path(__file__).resolve().parent

# ---- 날짜 규칙 ----
# 글: 2026-11-13 ~ 2026-12-10 (28일) 사이, 하루 중 09:00 ~ 22:59 에 쓴 것으로 해요.
# 배열 순서 = 시간 순서라서, posts.json 마지막 글이 가장 최근 글이 돼요 (seed/README.md 약속 그대로).
WINDOW_START = datetime(2026, 11, 13)
WINDOW_DAYS = 28
POST_HOUR_FROM, POST_HOUR_TO = 9, 23

# 댓글: 글을 쓴 뒤 최대 48시간 안에 달린 것으로 하되, COMMENT_LIMIT 은 넘지 않게 해요 (미래 시각 방지).
COMMENT_SPAN_MAX = timedelta(hours=48)
COMMENT_LIMIT = datetime(2026, 12, 11, 18, 0)

# 같은 seed 값이면 몇 번을 돌려도 같은 날짜가 나와요. (테스트·재현용)
RANDOM_SEED = 1211


def load_seed(seed_dir=SEED_DIR):
    """posts.json, comments.json 을 읽어서 (글 목록, {글 번호: 댓글 목록}) 으로 돌려줘요."""
    posts = json.loads((seed_dir / "posts.json").read_text(encoding="utf-8"))
    raw_comments = json.loads((seed_dir / "comments.json").read_text(encoding="utf-8"))
    comments = {int(index): items for index, items in raw_comments.items()}

    for index in comments:
        if not 0 <= index < len(posts):
            raise ValueError(f"comments.json 의 글 번호 {index} 가 posts.json 범위 밖이에요")
    return posts, comments


def _iso(moment):
    # main.py 글쓰기 API와 같은 모양: 한국 시간, 초 단위, 시간대 표시 없음 (예: "2026-12-11T17:13:56")
    return moment.isoformat(timespec="seconds")


def _post_times(count, rng):
    """글 count 개의 작성 시각을 만들어요. 오래된 것부터 정렬해서 돌려줘요."""
    times = []
    for _ in range(count):
        day = WINDOW_START + timedelta(days=rng.randrange(WINDOW_DAYS))
        seconds = rng.randrange(POST_HOUR_FROM * 3600, POST_HOUR_TO * 3600)
        times.append(day + timedelta(seconds=seconds))
    return sorted(times)


def _comment_times(post_time, count, rng):
    """글 하나에 달린 댓글 count 개의 시각이에요. 글보다 늦고, 순서대로 늘어나요."""
    span = min(COMMENT_SPAN_MAX, COMMENT_LIMIT - post_time)
    offsets = sorted(rng.uniform(60, span.total_seconds()) for _ in range(count))
    return [post_time + timedelta(seconds=offset) for offset in offsets]


def build_docs(posts, comments, rng=None):
    """DB에 넣을 글 문서 목록을 만들어요. DB에는 아직 안 넣어요.

    문서 모양:
    - 글: main.py 글쓰기 API와 같은 8칸 (title, body, author, tags, created_at, view_count, comment_count, comments)
    - 댓글: board_api.py 댓글 API와 같은 4칸 (id, author, body, created_at)
    """
    rng = rng or random.Random(RANDOM_SEED)
    docs = []
    for index, (post, post_time) in enumerate(zip(posts, _post_times(len(posts), rng))):
        post_comments = comments.get(index, [])
        comment_docs = [
            {
                "id": str(ObjectId()),
                "author": comment["author"],
                "body": comment["body"],
                "created_at": _iso(moment),
            }
            for comment, moment in zip(post_comments, _comment_times(post_time, len(post_comments), rng))
        ]
        docs.append(
            {
                "title": post["title"],
                "body": post["body"],
                "author": post["author"],
                "tags": list(post.get("tags") or []),
                "created_at": _iso(post_time),
                "view_count": 0,
                "comment_count": len(comment_docs),
                "comments": comment_docs,
            }
        )
    return docs


def insert_seed(posts_collection, docs):
    """docs 를 넣고 (넣기 전 글 수, 넣은 글 수, 넣은 뒤 글 수) 를 돌려줘요.

    seed 제목이 하나라도 이미 있으면 아무것도 안 넣고 RuntimeError 를 던져요.
    """
    titles = [doc["title"] for doc in docs]
    already = posts_collection.count_documents({"title": {"$in": titles}})
    if already:
        raise RuntimeError(f"seed 글 제목이 이미 {already}개 들어 있어요. 두 번 넣지 않으려고 멈췄어요.")

    before = posts_collection.count_documents({})
    result = posts_collection.insert_many(docs, ordered=True)
    after = posts_collection.count_documents({})
    return before, len(result.inserted_ids), after


def main():
    from pymongo import MongoClient

    # main.py 와 같은 환경 변수 3개로 같은 주소를 만들어요. (op run 이 비밀번호를 채워 줘요)
    user = os.environ["MONGODB_USER"]
    host = os.environ["MONGODB_HOST"]
    password = os.environ["MONGODB_PASSWORD"]
    client = MongoClient(f"mongodb+srv://{user}:{password}@{host}/")
    posts_collection = client["board"]["posts"]

    posts, comments = load_seed()
    docs = build_docs(posts, comments)
    try:
        before, inserted, after = insert_seed(posts_collection, docs)
    except RuntimeError as error:
        print(error)
        sys.exit(1)

    comment_total = sum(doc["comment_count"] for doc in docs)
    print(f"글 수: 넣기 전 {before} → 넣은 글 {inserted} → 넣은 뒤 {after}")
    print(f"댓글: {comment_total}개 (글 {sum(1 for doc in docs if doc['comments'])}개에 나눠 달림)")
    print(f"글 작성 시각 범위: {docs[0]['created_at']} ~ {docs[-1]['created_at']}")


if __name__ == "__main__":
    main()
