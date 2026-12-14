from openai import OpenAI                       # ① 스파이크에서 import한 클래스
from app.config import OPENAI_API_KEY

client = OpenAI(api_key=OPENAI_API_KEY)         # ② 파일 위쪽에서 한 번만 생성
                                                #    키는 .env의 OPENAI_API_KEY를 자동으로 읽어요

CHAT_MODEL = "gpt-4o-mini"                           # ③ BOARD-8 스파이크에서 쓴 모델
EMBED_MODEL = "text-embedding-3-small"          # ④ BOARD-7 스파이크에서 쓴 임베딩 모델

def chat(prompt: str) -> str:
    res = client.chat.completions.create(
        model=CHAT_MODEL,
        messages=[{"role": "user", "content": prompt}],
    )
    return res.choices[0].message.content       # 답변 텍스트만 꺼내기

def embed(text: str) -> list[float]:
    res = client.embeddings.create(model=EMBED_MODEL, input=text)
    return res.data[0].embedding                # ⑤ 벡터가 들어 있는 속성