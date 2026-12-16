-- 섞어 만든 벡터마다 가장 가까운 실제 청크(중심)의 글을 붙여, HNSW가 놓친 자리가 같은 글로 채워졌는지 잰다.
-- chunkmap: 실제 board DB의 post_chunks(id, post_id, embedding) 복사본.
drop table if exists centerpost;
create table centerpost as select c.id cid, (select post_id from chunkmap m order by m.v <=> c.v limit 1) post_id from centers c;
create or replace function post_of(e vector) returns bigint language sql stable as
  $$ select cp.post_id from centers c join centerpost cp on cp.cid = c.id order by c.v <=> e limit 1 $$;
-- 앞에서부터 서로 다른 글 n개 (RAG가 청크 10개를 글 최대 3개로 묶는 방식)
create or replace function first_posts(ids bigint[], n int) returns bigint[] language sql stable as $$
  select coalesce(array_agg(p order by pos), '{}') from (
    select p, min(pos) pos from (select post_of(i.emb) p, u.pos from unnest(ids) with ordinality u(id, pos) join items i on i.id = u.id) s
    group by p order by min(pos) limit n) t $$;
create or replace function bench_post(ef int, out chunk_recall numeric, out swapped int, out swapped_same_post numeric,
  out top1_post numeric, out top3_posts_same numeric) language plpgsql as $$
declare r record; e bigint[]; h bigint[]; ep bigint[]; hit int := 0; n int := 0; sw int := 0; sws int := 0; t1 int := 0; t3 int := 0; eps bigint[]; hp bigint[];
begin
  perform set_config('hnsw.ef_search', ef::text, true);
  for r in select v from q loop
    perform set_config('enable_indexscan','off',true); perform set_config('enable_seqscan','on',true);
    execute 'select array_agg(id order by d) from (select id, emb <=> $1 d from items order by emb <=> $1 limit 10) s' into e using r.v;
    perform set_config('enable_indexscan','on',true); perform set_config('enable_seqscan','off',true);
    execute 'select array_agg(id order by d) from (select id, emb <=> $1 d from items order by emb <=> $1 limit 10) s' into h using r.v;
    hit := hit + (select count(*) from unnest(h) x where x = any(e));
    -- 정확 검색 10개가 속한 글들
    select array_agg(distinct post_of(i.emb)) into ep from items i where i.id = any(e);
    -- HNSW가 대신 넣은 벡터가 그 글들 안에 있는지
    sw := sw + (select count(*) from unnest(h) x where not x = any(e));
    sws := sws + (select count(*) from unnest(h) x join items i on i.id = x where not x = any(e) and post_of(i.emb) = any(ep));
    eps := first_posts(e, 3); hp := first_posts(h, 3);
    t1 := t1 + (eps[1] = hp[1])::int;
    t3 := t3 + (eps @> hp and hp @> eps)::int;
    n := n + 1;
  end loop;
  chunk_recall := round(hit::numeric/(n*10), 3); swapped := sw;
  swapped_same_post := round(sws::numeric/nullif(sw,0), 3);
  top1_post := round(t1::numeric/n, 3); top3_posts_same := round(t3::numeric/n, 3);
end $$;
-- 글이 달라진 질문만 자세히: 1등 벡터 거리와 글 3개
create or replace function post_diff(ef int) returns table(qid int, e_d1 numeric, h_d1 numeric, e_p bigint[], h_p bigint[]) language plpgsql as $$
declare r record; e bigint[]; h bigint[]; ed float8; hd float8;
begin
  perform set_config('hnsw.ef_search', ef::text, true);
  for r in select id, v from q order by id loop
    perform set_config('enable_indexscan','off',true); perform set_config('enable_seqscan','on',true);
    execute 'select array_agg(id order by d), min(d) from (select id, emb <=> $1 d from items order by emb <=> $1 limit 10) s' into e, ed using r.v;
    perform set_config('enable_indexscan','on',true); perform set_config('enable_seqscan','off',true);
    execute 'select array_agg(id order by d), min(d) from (select id, emb <=> $1 d from items order by emb <=> $1 limit 10) s' into h, hd using r.v;
    e_p := first_posts(e, 3); h_p := first_posts(h, 3);
    if not (e_p @> h_p and h_p @> e_p) or e_p[1] <> h_p[1] then
      qid := r.id; e_d1 := round(ed::numeric, 4); h_d1 := round(hd::numeric, 4); return next;
    end if;
  end loop;
end $$;
