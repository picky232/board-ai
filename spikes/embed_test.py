from openai import OpenAI
from app.config import OPENAI_API_KEY   # 키는 config에서 가져옴 (코드에 직접 쓰지 않기)

client = OpenAI(api_key=OPENAI_API_KEY)  # OpenAI 서버와 대화할 창구

res = client.embeddings.create(
    model="text-embedding-3-small",       # 임베딩 전용 모델 (싸고 빠름)
    input="프로세스와 스레드의 차이",        # 벡터로 바꿀 문장
)

vector = res.data[0].embedding            # 결과에서 벡터(숫자 리스트)만 꺼냄
print(len(vector))                        # 벡터 길이 = 차원 수
print(vector[:5])                         # 앞 5개 숫자만 구경