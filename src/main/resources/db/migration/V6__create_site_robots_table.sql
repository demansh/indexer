create table site_robots (
    index_plan_id bigint primary key,
    url text not null,
    http_status integer,
    fetch_error text,
    body text,
    body_truncated boolean not null default false,
    content_hash text,
    etag text,
    last_modified text,
    fetched_at timestamptz not null,
    changed_at timestamptz not null,
    constraint site_robots_index_plan_id_fkey
        foreign key (index_plan_id) references index_plan (id) on delete cascade,
    constraint site_robots_outcome_check check ((http_status is null) <> (fetch_error is null)),
    constraint site_robots_body_check check ((body is not null) = coalesce(http_status between 200 and 299, false)),
    constraint site_robots_content_hash_check check ((content_hash is null) = (body is null))
);
