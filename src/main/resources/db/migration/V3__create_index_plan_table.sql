create table index_plan (
    id bigint generated always as identity primary key,
    domain text not null,
    canonical_url text,
    robots_txt_url text,
    last_clearance_at timestamptz,
    clearance_status text,
    clearance_error text,
    created_at timestamptz not null default now(),
    constraint index_plan_domain_key unique (domain),
    constraint index_plan_clearance_status_check check (clearance_status in ('success', 'failed')),
    constraint index_plan_clearance_attempt_check check ((clearance_status is null) = (last_clearance_at is null))
);

create index index_plan_pending_idx on index_plan (id) where clearance_status is null;
