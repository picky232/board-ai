#!/bin/bash
p(){ docker exec board-ai-db-1 psql -U board -d hnsw_bench -At -F'|' "$@"; }
p -qc "drop index if exists items_hnsw" -c "select fill(200000)" >/dev/null
p -c "select count(*) from items"
p -qc "set maintenance_work_mem='2GB'" -c "set max_parallel_maintenance_workers=0" -c "create index items_hnsw on items using hnsw (emb vector_cosine_ops)" -c "vacuum analyze items"
p -c "select bench2(40)" >/dev/null
echo "ef|정확ms|HNSWms|recall@10"
for ef in 40 100 200 400; do echo "$ef|$(p -c "select * from bench($ef)")"; done
