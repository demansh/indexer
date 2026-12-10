\pset footer off

\echo 'Status breakdown'
select case
           when discovery_status is null then 'pending'
           when next_discovery_at is null then discovery_status || ' (retired)'
           else discovery_status
       end as status,
       count(*) as sites,
       round(100.0 * count(*) / sum(count(*)) over (), 1) as percent
from index_plan
group by 1
order by 2 desc;

\echo 'Failure reasons'
select discovery_error as reason,
       count(*) as sites,
       round(100.0 * count(*) / sum(count(*)) over (), 1) as percent_of_failed
from index_plan
where discovery_status = 'failed'
group by 1
order by 2 desc;

\echo 'Schedule'
select count(*) filter (where discovery_status is null or next_discovery_at <= now()) as due_now,
       count(*) filter (where next_discovery_at > now()
                          and next_discovery_at <= now() + interval '24 hours') as due_in_next_24_hours,
       count(*) filter (where discovery_status is not null and next_discovery_at is null) as retired
from index_plan;

\echo 'Retired sites'
select domain, discovery_error, discovery_failures, last_discovery_at
from index_plan
where discovery_status is not null and next_discovery_at is null
order by last_discovery_at desc
limit 30;

\echo 'Timing'
select count(*) as checked,
       min(last_discovery_at) as first_finished,
       max(last_discovery_at) as last_finished,
       max(last_discovery_at) - min(created_at) as wall_time,
       round(count(*) / nullif(extract(epoch from max(last_discovery_at) - min(created_at)), 0), 2) as sites_per_second
from index_plan
where last_discovery_at is not null;

\echo 'Random failed sample for manual check'
select domain, discovery_error, discovery_failures
from index_plan
where discovery_status = 'failed'
order by md5(domain)
limit 30;
