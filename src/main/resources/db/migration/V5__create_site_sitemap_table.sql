create table site_sitemap (
    id bigint generated always as identity primary key,
    index_plan_id bigint not null,
    url text not null,
    source text not null,
    kind text not null,
    created_at timestamptz not null default now(),
    constraint site_sitemap_index_plan_id_fkey
        foreign key (index_plan_id) references index_plan (id) on delete cascade,
    constraint site_sitemap_index_plan_id_url_key unique (index_plan_id, url),
    constraint site_sitemap_source_check check (source in ('robots', 'html', 'guessed')),
    constraint site_sitemap_kind_check check (kind in ('urlset', 'sitemapindex', 'text'))
);
