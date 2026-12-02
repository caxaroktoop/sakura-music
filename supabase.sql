-- Run once in Supabase: SQL Editor -> New query -> Run
create table if not exists public.profiles (
  user_id uuid primary key references auth.users(id) on delete cascade,
  data jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);
alter table public.profiles enable row level security;
create policy "own row read"   on public.profiles for select using (auth.uid() = user_id);
create policy "own row insert" on public.profiles for insert with check (auth.uid() = user_id);
create policy "own row update" on public.profiles for update using (auth.uid() = user_id);
