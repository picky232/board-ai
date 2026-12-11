from openai import OpenAI
from app.config import OPENAI_API_KEY
from pymongo import MongoClient
from app.config import MONGODB_URI

docs = [
    {"title": "프로세스와 스레드", "content": "프로세스는 실행 중인 프로그램으로 독립된 메모리 공간을 가진다. 스레드는 프로세스 안에서 실행되는 흐름으로, 같은 프로세스의 스레드끼리는 메모리를 공유한다."},
    {"title": "교착 상태(Deadlock)", "content": "두 개 이상의 프로세스가 서로 상대가 가진 자원을 기다리며 영원히 멈춘 상태. 상호 배제, 점유와 대기, 비선점, 순환 대기 네 조건이 모두 성립할 때 발생한다."},
    {"title": "TCP와 UDP", "content": "TCP는 연결을 맺고 순서와 전달을 보장하는 신뢰성 있는 프로토콜이다. UDP는 연결 없이 빠르게 보내지만 손실이나 순서 뒤바뀜을 보장하지 않는다."},
    {"title": "HTTP 상태 코드", "content": "200은 성공, 404는 리소스 없음, 500은 서버 내부 오류, 503은 서비스 일시 사용 불가를 뜻한다. 클라이언트는 상태 코드로 요청 결과를 판단한다."},
    {"title": "파이썬 리스트 컴프리헨션", "content": "[x * 2 for x in nums]처럼 반복문과 조건을 한 줄로 써서 새 리스트를 만드는 문법이다. 일반 for문보다 짧고 읽기 쉽다."},
    {"title": "파이썬 가상환경", "content": "venv는 프로젝트마다 독립된 파이썬 패키지 공간을 만든다. 프로젝트끼리 라이브러리 버전이 충돌하지 않게 해 준다."},
]

client = OpenAI(api_key=OPENAI_API_KEY)
res = client.embeddings.create(
    model="text-embedding-3-small",
    input=[d["content"] for d in docs],
)

for d, item in zip(docs, res.data):
    d["embedding"]= item.embedding

mongo = MongoClient(MONGODB_URI)
col = mongo["spike"]["posts_test"]
col.delete_many({})
col.insert_many(docs)
print(col.count_documents({}))