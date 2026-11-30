-- Short-lived JARVIS voice-turn diagnostics. Conversation content is deleted
-- automatically shortly after one hour; users can only read/write their own rows.
create table if not exists public.jarvis_conversation_diagnostics (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  session_id text not null,
  event_type text not null check (event_type in ('user_input','ai_reply','action','error','stage')),
  user_text text,
  ai_reply text,
  provider text,
  model text,
  action_name text,
  action_status text,
  error_type text,
  error_message text,
  stage text,
  duration_ms bigint,
  metadata jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '1 hour'),
  constraint jarvis_diag_payload_size check (
    coalesce(length(user_text),0) +
    coalesce(length(ai_reply),0) +
    coalesce(length(error_message),0) <= 24000
  )
);

create index if not exists jarvis_diag_user_created_idx
  on public.jarvis_conversation_diagnostics(user_id, created_at desc);
create index if not exists jarvis_diag_expiry_idx
  on public.jarvis_conversation_diagnostics(expires_at);

alter table public.jarvis_conversation_diagnostics enable row level security;

drop policy if exists "Users can read own JARVIS diagnostics" on public.jarvis_conversation_diagnostics;
create policy "Users can read own JARVIS diagnostics"
  on public.jarvis_conversation_diagnostics for select
  to authenticated using ((select auth.uid()) = user_id);

drop policy if exists "Users can insert own JARVIS diagnostics" on public.jarvis_conversation_diagnostics;
create policy "Users can insert own JARVIS diagnostics"
  on public.jarvis_conversation_diagnostics for insert
  to authenticated with check ((select auth.uid()) = user_id);

grant select, insert on public.jarvis_conversation_diagnostics to authenticated;

-- Keep the actual retention window at one hour, with cleanup running every five minutes.
do $$
declare old_job record;
begin
  for old_job in select jobid from cron.job where jobname = 'jarvis-diagnostics-expiry-cleanup' loop
    perform cron.unschedule(old_job.jobid);
  end loop;
  perform cron.schedule(
    'jarvis-diagnostics-expiry-cleanup',
    '*/5 * * * *',
    $job$delete from public.jarvis_conversation_diagnostics where expires_at <= now();$job$
  );
end $$;
