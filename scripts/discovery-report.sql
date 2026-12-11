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

\echo 'Failures by step'
select case
           when discovery_error = 'no_sitemap' then 'no_sitemap'
           when discovery_error like 'robots\_%' then 'robots'
           when discovery_error = 'internal' then 'internal'
           else 'site'
       end as step,
       count(*) as sites,
       round(100.0 * count(*) / sum(count(*)) over (), 1) as percent_of_failed
from index_plan
where discovery_status = 'failed'
group by 1
order by 2 desc;

\echo 'Share of no_sitemap among sites with a valid robots.txt'
select count(*) filter (where discovery_error = 'no_sitemap') as no_sitemap,
       count(*) filter (where discovery_status = 'success') as success,
       round(100.0 * count(*) filter (where discovery_error = 'no_sitemap')
                 / nullif(count(*) filter (where discovery_error = 'no_sitemap'
                                              or discovery_status = 'success'), 0), 1) as no_sitemap_percent
from index_plan;

\echo 'Sitemaps per successful site'
select sitemaps, count(*) as sites
from (select p.id, count(s.id) as sitemaps
      from index_plan p
               left join site_sitemap s on s.index_plan_id = p.id
      where p.discovery_status = 'success'
      group by p.id) per_site
group by sitemaps
order by sitemaps;

\echo 'Sitemaps by source and kind'
select source, kind, count(*) as sitemaps, count(distinct index_plan_id) as sites
from site_sitemap
group by source, kind
order by source, kind;

\echo 'robots.txt rows by status'
select coalesce(http_status::text, fetch_error) as outcome,
       count(*) as sites,
       count(*) filter (where body_truncated) as truncated
from site_robots
group by 1
order by 2 desc;
