-- 놓친 것이 실제로 얼마나 '다른' 결과인지: 1등 일치율, 10번째 거리 차이, 강제하지 않을 때 DB가 무엇을 고르는지
create or replace function bench2(ef int, out top1 numeric, out gap10 numeric, out planner text) language plpgsql as $$
declare ln text; r record; e float8[]; h float8[]; ei bigint; hi bigint; t1 int := 0; g float8 := 0; n int := 0; p text;
begin
  perform set_config('hnsw.ef_search', ef::text, true);
  for r in select v from q loop
    perform set_config('enable_indexscan','off',true); perform set_config('enable_seqscan','on',true);
    execute 'select array_agg(d order by d), (array_agg(id order by d))[1] from (select id, emb <=> $1 as d from items order by emb <=> $1 limit 10) s' into e, ei using r.v;
    perform set_config('enable_indexscan','on',true); perform set_config('enable_seqscan','off',true);
    execute 'select array_agg(d order by d), (array_agg(id order by d))[1] from (select id, emb <=> $1 as d from items order by emb <=> $1 limit 10) s' into h, hi using r.v;
    t1 := t1 + (ei = hi)::int; g := g + (h[10] - e[10]); n := n + 1;
  end loop;
  perform set_config('enable_indexscan','on',true); perform set_config('enable_seqscan','on',true);
  for ln in execute 'explain select id from items order by emb <=> ''' || (select v from q limit 1)::text || '''::vector limit 10' loop if ln ~ 'Scan' then p := coalesce(p || '; ', '') || substring(trim(ln) from '^[^(]*'); end if; end loop;
  top1 := round(t1::numeric/n, 3); gap10 := round((g/n)::numeric, 4); planner := p;
end $$;
