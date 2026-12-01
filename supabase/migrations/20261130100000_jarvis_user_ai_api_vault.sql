-- Durable, per-user JARVIS AI API credentials.
-- API keys are encrypted with a key stored in Supabase Vault; raw table access is denied.
create table if not exists public.jarvis_ai_apis (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  provider text not null,
  model text not null,
  endpoint text not null,
  encrypted_key text not null,
  priority integer not null default 1,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique(user_id, provider)
);
create index if not exists jarvis_ai_apis_user_priority_idx on public.jarvis_ai_apis(user_id, priority);
alter table public.jarvis_ai_apis enable row level security;
revoke all on public.jarvis_ai_apis from anon, authenticated;
grant select, insert, update, delete on public.jarvis_ai_apis to service_role;

do $$
begin
 if not exists (select 1 from vault.decrypted_secrets where name='jarvis_ai_api_encryption_key') then
  perform vault.create_secret(encode(gen_random_bytes(32),'hex'),'jarvis_ai_api_encryption_key','Server-side encryption key for per-user JARVIS AI API credentials');
 end if;
end $$;

create or replace function public.jarvis_api_save(p_provider text,p_model text,p_endpoint text,p_api_key text,p_priority integer default 999)
returns uuid language plpgsql security definer set search_path=''
as $$
declare v_user uuid := auth.uid(); v_id uuid; v_secret text;
begin
 if v_user is null then raise exception 'Authentication required'; end if;
 if coalesce(trim(p_provider),'')='' or coalesce(trim(p_model),'')='' or coalesce(trim(p_endpoint),'')='' or coalesce(trim(p_api_key),'')='' then raise exception 'Provider, model, HTTPS endpoint and API key are required'; end if;
 if p_endpoint !~ '^https://' then raise exception 'HTTPS endpoint required'; end if;
 select decrypted_secret into v_secret from vault.decrypted_secrets where name='jarvis_ai_api_encryption_key';
 if v_secret is null then raise exception 'Encryption key is unavailable'; end if;
 insert into public.jarvis_ai_apis(user_id,provider,model,endpoint,encrypted_key,priority)
 values(v_user,trim(p_provider),trim(p_model),trim(p_endpoint),encode(extensions.pgp_sym_encrypt(p_api_key,v_secret),'base64'),greatest(1,p_priority))
 on conflict(user_id,provider) do update set model=excluded.model,endpoint=excluded.endpoint,encrypted_key=excluded.encrypted_key,priority=excluded.priority,updated_at=now()
 returning id into v_id;
 return v_id;
end $$;

create or replace function public.jarvis_api_list()
returns table(id uuid,provider text,model text,endpoint text,api_key text,priority integer,updated_at timestamptz)
language plpgsql security definer set search_path=''
as $$
declare v_user uuid := auth.uid(); v_secret text;
begin
 if v_user is null then raise exception 'Authentication required'; end if;
 select decrypted_secret into v_secret from vault.decrypted_secrets where name='jarvis_ai_api_encryption_key';
 return query select a.id,a.provider,a.model,a.endpoint,extensions.pgp_sym_decrypt(decode(a.encrypted_key,'base64'),v_secret),a.priority,a.updated_at
 from public.jarvis_ai_apis a where a.user_id=v_user order by a.priority,a.created_at;
end $$;

create or replace function public.jarvis_api_delete(p_id uuid)
returns boolean language plpgsql security definer set search_path=''
as $$
declare v_user uuid := auth.uid(); v_count integer;
begin
 if v_user is null then raise exception 'Authentication required'; end if;
 delete from public.jarvis_ai_apis where id=p_id and user_id=v_user;
 get diagnostics v_count = row_count;
 return v_count=1;
end $$;

create or replace function public.jarvis_api_reorder(p_ids uuid[])
returns boolean language plpgsql security definer set search_path=''
as $$
declare v_user uuid := auth.uid(); v_count integer;
begin
 if v_user is null then raise exception 'Authentication required'; end if;
 if p_ids is null then raise exception 'API order is required'; end if;
 select count(*) into v_count from public.jarvis_ai_apis where user_id=v_user;
 if cardinality(p_ids)<>v_count or (select count(distinct x) from unnest(p_ids) x)<>v_count
 or exists(select 1 from unnest(p_ids) x where not exists(select 1 from public.jarvis_ai_apis a where a.id=x and a.user_id=v_user)) then
  raise exception 'API order must contain exactly your saved APIs';
 end if;
 update public.jarvis_ai_apis a set priority=u.ord,updated_at=now()
 from unnest(p_ids) with ordinality as u(id,ord) where a.id=u.id and a.user_id=v_user;
 return true;
end $$;

revoke all on function public.jarvis_api_save(text,text,text,text,integer) from public,anon;
revoke all on function public.jarvis_api_list() from public,anon;
revoke all on function public.jarvis_api_delete(uuid) from public,anon;
revoke all on function public.jarvis_api_reorder(uuid[]) from public,anon;
grant execute on function public.jarvis_api_save(text,text,text,text,integer) to authenticated;
grant execute on function public.jarvis_api_list() to authenticated;
grant execute on function public.jarvis_api_delete(uuid) to authenticated;
grant execute on function public.jarvis_api_reorder(uuid[]) to authenticated;
