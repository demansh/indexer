\pset footer off

\echo 'Status breakdown'
select coalesce(clearance_status, 'pending') as status,
       count(*) as sites,
       round(100.0 * count(*) / sum(count(*)) over (), 1) as percent
from index_plan
group by 1
order by 2 desc;

\echo 'Failure reasons'
select clearance_error as reason,
       count(*) as sites,
       round(100.0 * count(*) / sum(count(*)) over (), 1) as percent_of_failed
from index_plan
where clearance_status = 'failed'
group by 1
order by 2 desc;

\echo 'Timing'
select count(*) as checked,
       min(last_clearance_at) as first_finished,
       max(last_clearance_at) as last_finished,
       max(last_clearance_at) - min(created_at) as wall_time,
       round(count(*) / nullif(extract(epoch from max(last_clearance_at) - min(created_at)), 0), 2) as sites_per_second
from index_plan
where last_clearance_at is not null;

\echo 'Acceptance check: rows missing clearance_status or last_clearance_at'
select count(*) as incomplete_rows
from index_plan
where clearance_status is null or last_clearance_at is null;

\echo 'Random failed sample for manual check'
select domain, clearance_error
from index_plan
where clearance_status = 'failed'
order by md5(domain)
limit 30;
