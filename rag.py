from gc import collect
from os.path import split
from bson import ObjectId
from pydantic import BaseModel
from pymongo import MongoClient
import os
import numpy as np
from sentence_transformers import SentenceTransformer

def post_to_text(title, tags, content) -> str:

    text = f"제목: {title}\n"

    if tags != []:
        tag = ", ".join(tags)
        text += f"\n태그: {tag}\n"

    if isinstance(content, list):
        comment = "\n".join(content)
        text += f"\n댓글:\n{comment}"
    else: text += f"\n본문:\n{content}"

    return text

def chunking_body(post_id: ObjectId, title: str, tags: list[str], body: str, level: int = 0, chunk_idx: int = 0, *, tokenizer) -> list[dict]:
    # tokenizer: 전역 model 대신 호출하는 쪽에서 넘겨받아요.
    chunk = []
    soft_lim = 512
    hard_lim = 640

    separator = ""
    if level == 0:
        separator = "\n\n"
    elif level == 1:
        separator = "\n"

    body = body.split(separator)
    bodies = []

    context_token = len(tokenizer.tokenize(post_to_text(title,tags,"")))

    for i in range(0, len(body)):
        token = len(tokenizer.tokenize(body[i]))

        if token >= soft_lim:
            next_body = body[i]

            chunk_data = {}
            chunk_data["post_id"] = post_id
            chunk_data["type"] = "body"
            chunk_data["chunk_index"] = chunk_idx
            chunk_data["token"] = context_token
            chunk_data["text"] = post_to_text(title, tags, separator.join(bodies))
            chunk.append(chunk_data)

            chunk.extend(chunking_body(post_id, title, tags, next_body, level + 1, chunk_idx + 1, tokenizer=tokenizer))

            bodies = []
            context_token = len(tokenizer.tokenize(post_to_text(title,tags,"")))
            chunk_idx = len(chunk) + chunk_idx

            continue

        if context_token + token >= soft_lim and i+1 != len(body):
            if context_token + token >= hard_lim:
                next_body = separator.join(body[i :])
                chunk = chunking_body(post_id, title, tags, next_body, level, chunk_idx + 1, tokenizer=tokenizer)
                break
            else:
                bodies.append(body[i])
                context_token += token
                next_body = separator.join(body[i+1 :])
                chunk = chunking_body(post_id, title, tags, next_body, level, chunk_idx + 1, tokenizer=tokenizer)
                break
        else:
            bodies.append(body[i])
            context_token += token

    chunk_data = {}
    chunk_data["post_id"] = post_id
    chunk_data["type"] = "body"
    chunk_data["chunk_index"] = chunk_idx
    chunk_data["token"] = context_token
    chunk_data["text"] = post_to_text(title, tags, separator.join(bodies))

    chunk.append(chunk_data)

    chunk.sort(key=lambda x: x["chunk_index"])
    return chunk
    
def chunking_comment(post_id: ObjectId, title: str, tags: list[str], comments: list[dict], *, tokenizer) -> list[dict]:
    # tokenizer: 전역 model 대신 호출하는 쪽에서 넘겨받아요.

    chunk = []

    if comments == []: return chunk
    soft_lim = 512
    hard_lim = 640
    fixed_context = len(tokenizer.tokenize(post_to_text(title,tags,[""])))

    bodies = []

    chunk_data = {}

    chunk_data["post_id"] = post_id
    chunk_data["type"] = "comment"

    context_token = fixed_context
    comment_ids = []
    chunk_idx = 0

    for comment in comments:
        id = comment["id"]
        body = comment["body"]
        token = len(tokenizer.tokenize(body))

        if context_token + token >= soft_lim:
            if context_token + token >= hard_lim:
                chunk_data["comment_ids"] = comment_ids
                chunk_data["text"] = post_to_text(title,tags,bodies)
                chunk_data["chunk_index"] = chunk_idx
                chunk_data["token"] = context_token

                chunk.append(chunk_data)
                bodies = []
                comment_ids = []
                chunk_idx += 1
                chunk_data = {}

                chunk_data["post_id"] = post_id
                chunk_data["type"] = "comment"

                bodies.append(body)
                comment_ids.append(id)
                context_token = fixed_context + token
            else:
                bodies.append(body)
                comment_ids.append(id)
                context_token += token

                chunk_data["comment_ids"] = comment_ids
                chunk_data["text"] = post_to_text(title,tags,bodies)
                chunk_data["chunk_index"] = chunk_idx
                chunk_data["token"] = context_token

                chunk.append(chunk_data)
                chunk_data = {}

                chunk_data["post_id"] = post_id
                chunk_data["type"] = "comment"

                chunk_idx += 1
                bodies = []
                context_token = fixed_context
                comment_ids = []
        else:
            bodies.append(body)
            comment_ids.append(id)
            context_token += token

    chunk_data["chunk_index"] = chunk_idx
    chunk_data["token"] = context_token
    chunk_data["comment_ids"] = comment_ids
    chunk_data["text"] = post_to_text(title,tags,bodies)
    chunk.append(chunk_data)
    return chunk


class BoardRAG:
    """본문과 댓글의 검색 데이터를 보관하고 질문마다 재사용해요."""

    model: SentenceTransformer
    body_chunk: list[dict]
    comment_chunk: list[dict]
    body_emb: np.ndarray
    comment_emb: np.ndarray

    def __init__(self, posts) -> None:
        """객체를 만들 때 모델과 게시글 검색 데이터를 한 번 준비해요."""
        self.model = SentenceTransformer("nlpai-lab/KURE-v1")
        tokenizer = self.model.tokenizer

        self.body_chunk = []
        self.comment_chunk = []

        for post in posts.find():
            id = post["_id"]
            title = post["title"]
            tags = post["tags"]
            body = post["body"]
            comments = post["comments"]

            self.body_chunk.extend(chunking_body(id,title,tags,body, tokenizer=tokenizer))
            self.comment_chunk.extend(chunking_comment(id,title,tags,comments, tokenizer=tokenizer))

        body_text = [body_chunk["text"] for body_chunk in self.body_chunk]
        comment_text = [comment_chunk["text"] for comment_chunk in self.comment_chunk]

        # 정규화 벡터라서 내적이 곧 코사인 유사도예요.
        self.body_emb = self.model.encode(body_text, normalize_embeddings=True)
        self.comment_emb = self.model.encode(comment_text, normalize_embeddings=True)

    def search(self, question: str) -> tuple[dict, dict]:
        """질문과 가장 가까운 본문 청크와 댓글 청크를 하나씩 돌려줘요."""
        q = self.model.encode([question], normalize_embeddings=True)

        cos_ = q @ self.body_emb.T
        cos_c = q @ self.comment_emb.T

        i = cos_.argmax(axis=1)
        j = cos_c.argmax(axis=1)

        return self.body_chunk[i[0]], self.comment_chunk[j[0]]


# 직접 실행할 때만 DB 연결, 모델 로딩, 예시 검색을 해요. (import 시에는 안 해요)
if __name__ == "__main__":
    user = os.environ["MONGODB_USER"]
    host = os.environ["MONGODB_HOST"]
    password = os.environ["MONGODB_PASSWORD"]

    client = MongoClient(f"mongodb+srv://{user}:{password}@{host}/")

    posts = client["board"]["posts"]

    rag = BoardRAG(posts)

    print(rag.body_emb.shape)
    print(rag.comment_emb.shape)

    body_top, comment_top = rag.search("프로세스와 스레드의 차이가 뭐야?")

    print(body_top["text"])
    print(body_top["post_id"])
    print(comment_top["text"])
    print(comment_top["comment_ids"])
