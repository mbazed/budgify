begin;
create table public.budgify_deletion_requests (
    owner_id uuid primary key default auth.uid() references auth.users(id) on delete cascade,
    requested_at timestamptz not null default now(),
    confirmed boolean not null check (confirmed)
);
alter table public.budgify_deletion_requests enable row level security;
revoke all on public.budgify_deletion_requests from public, anon, authenticated;
grant insert(confirmed) on public.budgify_deletion_requests to authenticated;
create policy own_request on public.budgify_deletion_requests for insert to authenticated
    with check (owner_id = (select auth.uid()));
commit;
