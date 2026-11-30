-- Allow metadata edits without sending/revealing the previously saved API key.
create or replace function public.jarvis_api_save(p_provider text,p_model text,p_endpoint text,p_api_key text,p_priority integer default 999)
returns uuid language plpgsql security definer set search_path=''
as $$
declare v_user uuid := auth.uid(); v_id uuid; v_secret text; v_cipher text;
begin
 if v_user is null then raise exception 'Authentication required'; end if;
 if coalesce(trim(p_provider),'')='' or coalesce(trim(p_model),'')='' or coalesce(trim(p_endpoint),'')='' then raise exception 'Provider, model and HTTPS endpoint are required'; end if;
 if p_endpoint !~ '^https://' then raise exception 'HTTPS endpoint required'; end if;
 select decrypted_secret into v_secret from vault.decrypted_secrets where name='jarvis_ai_api_encryption_key';
 if v_secret is null then raise exception 'Encryption key is unavailable'; end if;
 if coalesce(trim(p_api_key),'')='' then
  select encrypted_key into v_cipher from public.jarvis_ai_apis where user_id=v_user and provider=trim(p_provider);
  if v_cipher is null then raise exception 'Enter an API key for a new provider'; end if;
 else
  v_cipher := encode(extensions.pgp_sym_encrypt(p_api_key,v_secret),'base64');
 end if;
 insert into public.jarvis_ai_apis(user_id,provider,model,endpoint,encrypted_key,priority)
 values(v_user,trim(p_provider),trim(p_model),trim(p_endpoint),v_cipher,greatest(1,p_priority))
 on conflict(user_id,provider) do update set model=excluded.model,endpoint=excluded.endpoint,encrypted_key=excluded.encrypted_key,priority=excluded.priority,updated_at=now()
 returning id into v_id;
 return v_id;
end $$;
revoke all on function public.jarvis_api_save(text,text,text,text,integer) from public,anon;
grant execute on function public.jarvis_api_save(text,text,text,text,integer) to authenticated;
