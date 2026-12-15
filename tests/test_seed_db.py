"""seed/seed_db.py 테스트예요. 진짜 Atlas 대신 mongomock 만 써요 (conftest.py 의 coll, client)."""

import random
import re
import sys
from datetime import datetime
from pathlib import Path

import pytest

SEED_DIR = Path(__file__).resolve().parent.parent / "seed"
sys.path.insert(0, str(SEED_DIR))

import seed_db  # noqa: E402

POST_KEYS = ["title", "body", "author", "tags", "created_at", "view_count", "comment_count", "comments"]
COMMENT_KEYS = ["id", "author", "body", "created_at"]


@pytest.fixture(scope="module")
def seed():
    return seed_db.load_seed()


@pytest.fixture
def docs(seed):
    posts, comments = seed
    return seed_db.build_docs(posts, comments, random.Random(seed_db.RANDOM_SEED))


def _dt(text):
    return datetime.fromisoformat(text)


def test_seed_files_have_39_posts_and_44_comments(seed):
    posts, comments = seed
    assert len(posts) == 39
    assert sum(len(items) for items in comments.values()) == 44


def test_doc_shape_matches_create_and_comment_api(docs, seed):
    posts, _ = seed
    assert len(docs) == len(posts)
    for doc, post in zip(docs, posts):
        assert list(doc) == POST_KEYS
        assert (doc["title"], doc["body"], doc["author"], doc["tags"]) == (
            post["title"], post["body"], post["author"], post["tags"])
        assert doc["view_count"] == 0
        assert doc["comment_count"] == len(doc["comments"])
        for comment in doc["comments"]:
            assert list(comment) == COMMENT_KEYS
            assert re.fullmatch(r"[0-9a-f]{24}", comment["id"])


def test_post_times_follow_array_order_inside_4_week_window(docs):
    times = [_dt(doc["created_at"]) for doc in docs]
    assert times == sorted(times)
    assert times[0] >= seed_db.WINDOW_START
    assert times[-1] < datetime(2026, 12, 11)
    assert all(seed_db.POST_HOUR_FROM <= t.hour < seed_db.POST_HOUR_TO for t in times)
    # 4주에 고루 퍼졌는지: 서로 다른 날짜가 15일 이상이에요.
    assert len({t.date() for t in times}) >= 15


def test_created_at_string_has_same_shape_as_create_api(docs):
    for doc in docs:
        assert re.fullmatch(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}", doc["created_at"])


def test_comments_come_after_post_in_order_and_not_in_future(docs):
    for doc in docs:
        post_time = _dt(doc["created_at"])
        comment_times = [_dt(c["created_at"]) for c in doc["comments"]]
        assert comment_times == sorted(comment_times)
        assert all(post_time < t <= seed_db.COMMENT_LIMIT for t in comment_times)


def test_same_seed_gives_same_dates(seed):
    posts, comments = seed
    first = seed_db.build_docs(posts, comments, random.Random(seed_db.RANDOM_SEED))
    second = seed_db.build_docs(posts, comments, random.Random(seed_db.RANDOM_SEED))
    assert [d["created_at"] for d in first] == [d["created_at"] for d in second]


def test_insert_seed_counts(coll, docs):
    before, inserted, after = seed_db.insert_seed(coll, docs)
    assert (before, inserted, after) == (0, 39, 39)


def test_insert_seed_refuses_second_run(coll, docs, seed):
    seed_db.insert_seed(coll, docs)
    posts, comments = seed
    with pytest.raises(RuntimeError):
        seed_db.insert_seed(coll, seed_db.build_docs(posts, comments))
    assert coll.count_documents({}) == 39


def test_seeded_posts_show_through_board_api(client, coll, docs):
    seed_db.insert_seed(coll, docs)

    listing = client.get("/api/posts", params={"page": 1, "size": 10}).json()
    assert listing["total"] == 39
    # 목록은 최신순이라 posts.json 마지막 글이 맨 위예요.
    assert listing["items"][0]["title"] == docs[-1]["title"]
    assert listing["items"][0]["created_at"] == docs[-1]["created_at"]

    # 댓글 8개짜리 15번 글: 상세에서 댓글이 시각 순서대로 다 보여요.
    post_15 = next(item for page in (1, 2, 3, 4)
                   for item in client.get("/api/posts", params={"page": page, "size": 10}).json()["items"]
                   if item["title"] == docs[15]["title"])
    detail = client.get(f"/api/posts/{post_15['id']}").json()
    assert detail["comment_count"] == 8
    assert [c["body"] for c in detail["comments"]] == [c["body"] for c in docs[15]["comments"]]
