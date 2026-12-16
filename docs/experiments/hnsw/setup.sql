-- 측정 전용 DB. 실제 board DB는 읽기만(중심 벡터 41개 복사) 한다.
create extension if not exists vector;
drop table if exists centers, items, q;
create table centers(id int primary key, v vector(1536));
create table items(id bigserial primary key, emb vector(1536));
create table q(id int primary key, v vector(1536));
-- 실제 조각 벡터 두 개를 섞고(w: 0.5~1) 잡음을 더한 벡터. 실제 임베딩 분포를 흉내 낸다.
create or replace function synth(a int, b int) returns vector language sql volatile as $$
  with w as (select 0.5 + random()*0.5 as w)
  select (select array_agg(x*w.w + y*(1-w.w) + (random()-0.5)*0.03 order by i)
          from unnest((select v from centers where id=a)::real[], (select v from centers where id=b)::real[]) with ordinality u(x,y,i))::vector
  from w $$;
create or replace function fill(n int) returns void language sql as $$
  insert into items(emb) select synth(1 + (g*7919 % 41)::int, 1 + (g*104729 % 41)::int)
  from generate_series((select count(*) from items)+1, n) g $$;
-- 질문 한 묶음: 한 질문씩 정확(순차 비교)과 HNSW top-10을 재고 겹친 비율을 센다.
create or replace function bench(ef int, out exact_ms numeric, out hnsw_ms numeric, out recall numeric) language plpgsql as $$
declare r record; t0 timestamptz; te interval := '0'; th interval := '0'; e bigint[]; h bigint[]; hit int := 0; n int := 0;
begin
  perform set_config('hnsw.ef_search', ef::text, true);
  for r in select v from q loop
    perform set_config('enable_indexscan','off',true); perform set_config('enable_seqscan','on',true);
    t0 := clock_timestamp();
    execute 'select array_agg(id) from (select id from items order by emb <=> $1 limit 10) s' into e using r.v;
    te := te + (clock_timestamp()-t0);
    perform set_config('enable_indexscan','on',true); perform set_config('enable_seqscan','off',true);
    t0 := clock_timestamp();
    execute 'select array_agg(id) from (select id from items order by emb <=> $1 limit 10) s' into h using r.v;
    th := th + (clock_timestamp()-t0);
    hit := hit + (select count(*) from unnest(h) x where x = any(e)); n := n + 1;
  end loop;
  exact_ms := round(extract(epoch from te)*1000/n, 2); hnsw_ms := round(extract(epoch from th)*1000/n, 2);
  recall := round(hit::numeric/(n*10), 3);
end $$;
