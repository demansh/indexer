alter table index_plan rename column clearance_status to discovery_status;
alter table index_plan rename column clearance_error to discovery_error;
alter table index_plan rename column last_clearance_at to last_discovery_at;
alter table index_plan rename constraint index_plan_clearance_status_check to index_plan_discovery_status_check;
alter table index_plan rename constraint index_plan_clearance_attempt_check to index_plan_discovery_attempt_check;

alter table index_plan
    add column next_discovery_at timestamptz,
    add column discovery_failures integer not null default 0;

update index_plan
set next_discovery_at = last_discovery_at + interval '30 days'
where discovery_status = 'success';

update index_plan
set next_discovery_at = last_discovery_at + interval '1 day',
    discovery_failures = 1
where discovery_status = 'failed';

alter table index_plan
    add constraint index_plan_discovery_failures_check check (discovery_failures >= 0),
    add constraint index_plan_discovery_schedule_check
        check (discovery_status is not null or (next_discovery_at is null and discovery_failures = 0));

drop index index_plan_pending_idx;

create index index_plan_due_idx
    on index_plan ((coalesce(next_discovery_at, timestamptz '1970-01-01 00:00:00+00')), id)
    where discovery_status is null or next_discovery_at is not null;
