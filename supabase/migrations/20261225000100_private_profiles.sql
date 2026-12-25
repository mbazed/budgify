begin;

create table public.budgify_profiles (
    id uuid primary key default auth.uid() references auth.users(id) on delete cascade,
    display_name text check (display_name is null or length(trim(display_name)) between 1 and 80),
    preferred_currency text not null default 'INR' check (preferred_currency = 'INR'),
    created_at timestamptz not null default now()
);

alter table public.budgify_profiles enable row level security;

revoke all on public.budgify_profiles from public, anon, authenticated;
grant select on public.budgify_profiles to authenticated;
grant insert (id, display_name, preferred_currency) on public.budgify_profiles to authenticated;
grant update (display_name, preferred_currency) on public.budgify_profiles to authenticated;

create policy own_profile_select on public.budgify_profiles
    for select to authenticated
    using ((select auth.uid()) = id);

create policy own_profile_insert on public.budgify_profiles
    for insert to authenticated
    with check ((select auth.uid()) = id);

create policy own_profile_update on public.budgify_profiles
    for update to authenticated
    using ((select auth.uid()) = id)
    with check ((select auth.uid()) = id);

commit;
