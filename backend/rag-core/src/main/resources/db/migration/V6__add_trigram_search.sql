-- 키워드 검색: 조각 본문과 질문의 글자 3개 묶음(trigram) 유사도. 벡터 검색이 약한 함수 이름·명령어(timer_sleep, PCID)를 찾는다.
-- PostgreSQL 기본 확장이라 따로 설치할 것이 없다. 한글도 trigram으로 나뉜다(en_US.utf8에서 확인).
CREATE EXTENSION IF NOT EXISTS pg_trgm;
