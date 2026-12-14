# FastAPI: 파이썬으로 웹 API 서버를 만드는 프레임워크.
# StaticFiles: HTML/CSS/JS 같은 "이미 만들어진 파일"을 그대로 보내 주는 도구
from fastapi import FastAPI
from fastapi.staticfiles import StaticFiles
from app.config import AI_ENABLED
from app.routes.agent import router as agent_router
from app.routes.posts import router as posts_router
from app.routes.rag import router as rag_router
# 서버 본체(애플리케이션 객체).
# 실행할 때 `uvicorn app.main:app` 의 마지막 `app` 이 바로 이 변수를 가리킨다.
# (app 폴더 → main.py 파일 → 그 안의 app 변수)
app = FastAPI()

# mount = "이 주소 아래로 오는 요청은 함수 대신 폴더에서 파일을 찾아 보내 줘".
# - "/static"            : 브라우저 주소의 시작 부분 (예: /static/index.html)
# - directory="static"   : 실제 파일이 있는 폴더. 서버를 "실행한 위치" 기준 경로라서
#                          board-ai 폴더에서 서버를 켜야 찾을 수 있다.
# - name="static"        : 이 mount 의 이름표 (나중에 템플릿에서 주소를 만들 때 사용).
app.mount("/static", StaticFiles(directory="static"), name="static")

app.include_router(agent_router)
app.include_router(posts_router)
app.include_router(rag_router)

# 데코레이터(@) = 주소와 함수를 연결하는 표시.
# "GET 방식으로 / 주소에 요청이 오면 바로 아래 함수를 실행해라" 라는 뜻.
@app.get("/")
def read_root():
    # 함수가 dict 를 돌려주면 FastAPI 가 자동으로 JSON 으로 바꿔 브라우저에 보낸다.
    return {"Hello": "World"}


# {item_id} = 경로 매개변수. /items/5 로 오면 item_id 에 5 가 들어간다.
@app.get("/items/{item_id}")
def read_item(item_id: int, q: str | None = None):
    # item_id: int        → 타입 힌트. 숫자가 아니면 FastAPI 가 알아서 422 에러를 돌려준다.
    # q: str | None = None → 쿼리 매개변수 (/items/5?q=abc 의 abc). 없어도 되는 선택값.
    return {"item_id": item_id, "q": q}


# 헬스 체크: "서버가 살아 있나?" 를 확인하는 가장 단순한 주소.
# 배포·모니터링 도구가 주기적으로 찔러 보고 200 응답이 오면 정상으로 본다.
@app.get("/health")
def health():
    return {"status": "ok", "ai_enabled": AI_ENABLED}