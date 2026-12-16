#!/bin/bash
# 같은 조건(병렬 없이 색인 생성)으로 큰 규모부터 줄여 가며 다시 잰다.
C=board-ai-db-1; P="docker exec $C psql -U board -d hnsw_bench -At -F|"
echo "N|색인초|색인MB|표MB|정확ms(ef40)|HNSWms(ef40)|recall40|정확ms(ef100)|HNSWms(ef100)|recall100|1등일치(ef40)|10번째거리차|DB기본선택"
for N in 200000 100000 50000 10000 1000; do
  $P -qc "delete from items where id > $N" -c "drop index if exists items_hnsw" >/dev/null
  s=$(python3 -c "import time;print(time.time())")
  $P -qc "set maintenance_work_mem='2GB'" -c "set max_parallel_maintenance_workers=0" -c "create index items_hnsw on items using hnsw (emb vector_cosine_ops)" || { echo "$N 색인 실패"; continue; }
  b=$(python3 -c "import time;print(round(time.time()-$s,1))")
  $P -qc "vacuum analyze items"
  sz=$($P -c "select pg_relation_size('items_hnsw')/1048576, pg_relation_size('items')/1048576 + coalesce(pg_total_relation_size(reltoastrelid)/1048576,0) from pg_class where relname='items'")
  b2=$($P -c "select top1, gap10, planner from bench2(40)")   # 캐시도 데운다
  r40=$($P -c "select * from bench(40)"); r100=$($P -c "select * from bench(100)")
  echo "$N|$b|$sz|$r40|$r100|$b2"
done
