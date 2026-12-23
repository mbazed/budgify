begin;
create table public.budgify_entries (
    owner_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
    id uuid not null,
    name text not null check (length(trim(name)) between 1 and 80),
    paise bigint not null check (paise between 1 and 999999999999),
    kind text not null check (kind in ('Expense', 'Income', 'Transfer')),
    category text not null,
    day date not null,
    created_at timestamptz not null default now(),
    revision bigint not null default 1,
    deleted_at timestamptz,
    primary key (owner_id, id)
);
create index budgify_entries_by_day on public.budgify_entries(owner_id, day desc);
alter table public.budgify_entries enable row level security;
revoke all on public.budgify_entries from public, anon, authenticated;
grant select, insert, update on public.budgify_entries to authenticated;
create policy own_entries on public.budgify_entries for all to authenticated
    using ((select auth.uid()) = owner_id)
    with check ((select auth.uid()) = owner_id);
commit;
