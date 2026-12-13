-- SYNORA MVP. Review and apply to a dedicated Supabase project, not an unrelated production database.
begin;

create table public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  username text not null unique check (username ~ '^[a-z][a-z0-9_]{2,23}$'),
  display_name text not null default '',
  avatar_url text,
  created_at timestamptz not null default now()
);
create table public.conversations (
  id uuid primary key default gen_random_uuid(),
  title text not null check (length(trim(title)) between 1 and 100),
  kind text not null check (kind in ('direct','group','channel')),
  is_public boolean not null default false,
  owner_id uuid references public.profiles(id) on delete set null,
  direct_key text unique,
  created_at timestamptz not null default now(),
  check (kind <> 'direct' or not is_public)
);
create table public.conversation_members (
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  role text not null default 'member' check (role in ('owner','admin','member')),
  joined_at timestamptz not null default now(),
  primary key (conversation_id,user_id)
);
create index members_user_idx on public.conversation_members(user_id,conversation_id);
create table public.messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.conversations(id) on delete cascade,
  sender_id uuid not null references public.profiles(id) on delete cascade,
  body text not null check (length(trim(body)) between 1 and 8000),
  chart jsonb check (chart is null or coalesce((
    jsonb_typeof(chart) = 'object' and chart ?& array['symbol','timeframe','data_status'] and
    chart->>'symbol' in ('XAUUSD','EURUSD','GBPUSD','SPX','BTCUSD','ETHUSD') and
    chart->>'timeframe' in ('5m','15m','1h','4h','1d') and chart->>'data_status' = 'not_connected'), false)),
  created_at timestamptz not null default now(),
  edited_at timestamptz
);
create index messages_room_time_idx on public.messages(conversation_id,created_at desc);
create table public.device_tokens (
  token text primary key check (length(token) between 1 and 4096),
  user_id uuid not null references public.profiles(id) on delete cascade,
  updated_at timestamptz not null default now()
);

-- Helpers bypass membership-table RLS to avoid recursive policies. No client-supplied user ID.
create function public.is_member(room uuid) returns boolean language sql stable security definer set search_path = '' as $$
  select exists(select 1 from public.conversation_members where conversation_id=room and user_id=(select auth.uid()));
$$;
create function public.can_post(room uuid) returns boolean language sql stable security definer set search_path = '' as $$
  select exists(select 1 from public.conversation_members m join public.conversations c on c.id=m.conversation_id
    where c.id=room and m.user_id=(select auth.uid()) and (c.kind <> 'channel' or m.role in ('owner','admin')));
$$;
alter table public.profiles enable row level security;
alter table public.conversations enable row level security;
alter table public.conversation_members enable row level security;
alter table public.messages enable row level security;
alter table public.device_tokens enable row level security;

create policy profiles_read on public.profiles for select to authenticated using (true);
create policy profiles_update on public.profiles for update to authenticated using (id=(select auth.uid())) with check (id=(select auth.uid()));
create policy rooms_read on public.conversations for select to authenticated using (public.is_member(id));
create policy members_read on public.conversation_members for select to authenticated using (public.is_member(conversation_id));
create policy messages_read on public.messages for select to authenticated using (public.is_member(conversation_id));
create policy messages_insert on public.messages for insert to authenticated with check (sender_id=(select auth.uid()) and public.can_post(conversation_id));
create policy messages_update on public.messages for update to authenticated using (sender_id=(select auth.uid()) and public.can_post(conversation_id)) with check (sender_id=(select auth.uid()) and public.can_post(conversation_id));
create policy messages_delete on public.messages for delete to authenticated using (sender_id=(select auth.uid()) and public.is_member(conversation_id));
-- device_tokens intentionally has no direct client policies; use the narrow RPC.

create function public.create_google_profile() returns trigger language plpgsql security definer set search_path = '' as $$
begin
  if coalesce(new.raw_app_meta_data->>'provider','') <> 'google' then
    raise exception 'SYNORA accepts Google accounts only';
  end if;
  insert into public.profiles(id,username,display_name,avatar_url)
  values(new.id,'u_' || substr(replace(new.id::text,'-',''),1,22),
    coalesce(new.raw_user_meta_data->>'full_name','Trader'),new.raw_user_meta_data->>'avatar_url');
  return new;
end;
$$;
create trigger on_synora_user_created after insert on auth.users for each row execute function public.create_google_profile();
create function public.mark_message_edited() returns trigger language plpgsql set search_path = '' as $$
begin new.edited_at=now(); return new; end;
$$;
create trigger message_edited before update on public.messages for each row execute function public.mark_message_edited();

create function public.start_direct(p_username text) returns uuid language plpgsql security definer set search_path = '' as $$
declare me uuid := auth.uid(); peer uuid; pair text; room uuid;
begin
  if me is null then raise exception 'Authentication required'; end if;
  select id into peer from public.profiles where username=p_username;
  if peer is null or peer=me then raise exception 'Choose another existing username'; end if;
  pair := least(me::text,peer::text) || ':' || greatest(me::text,peer::text);
  perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(pair,0));
  select id into room from public.conversations where direct_key=pair;
  if room is null then
    insert into public.conversations(title,kind,owner_id,direct_key)
      values('Direct conversation','direct',me,pair) returning id into room;
    insert into public.conversation_members(conversation_id,user_id) values(room,me),(room,peer);
  end if;
  return room;
end;
$$;
create function public.create_community(p_title text,p_public boolean default true) returns uuid language plpgsql security definer set search_path = '' as $$
declare room uuid; me uuid := auth.uid();
begin
  if me is null then raise exception 'Authentication required'; end if;
  insert into public.conversations(title,kind,is_public,owner_id) values(trim(p_title),'group',p_public,me) returning id into room;
  insert into public.conversation_members(conversation_id,user_id,role) values(room,me,'owner');
  return room;
end;
$$;
create function public.discover_communities() returns table(id uuid,title text) language sql stable security definer set search_path = '' as $$
  select c.id,c.title from public.conversations c where auth.uid() is not null and c.is_public and c.kind in ('group','channel') order by c.created_at desc limit 100;
$$;
create function public.join_community(p_id uuid) returns void language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  if not exists(select 1 from public.conversations where id=p_id and is_public and kind in ('group','channel')) then raise exception 'Public community not found'; end if;
  insert into public.conversation_members(conversation_id,user_id) values(p_id,auth.uid()) on conflict do nothing;
end;
$$;
create function public.register_device(p_token text) returns void language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  insert into public.device_tokens(token,user_id) values(p_token,auth.uid()) on conflict(token) do update set user_id=auth.uid(),updated_at=now();
end;
$$;
create function public.delete_my_account() returns void language plpgsql security definer set search_path = '' as $$
begin
  if auth.uid() is null then raise exception 'Authentication required'; end if;
  delete from auth.users where id=auth.uid();
end;
$$;

-- Supabase defaults may grant broad privileges; restrict columns and entry points explicitly.
revoke all on public.profiles,public.conversations,public.conversation_members,public.messages,public.device_tokens from anon,authenticated;
grant select on public.profiles,public.conversations,public.conversation_members,public.messages to authenticated;
grant update(username) on public.profiles to authenticated;
grant insert(conversation_id,sender_id,body,chart) on public.messages to authenticated;
grant update(body) on public.messages to authenticated;
grant delete on public.messages to authenticated;
revoke all on function public.is_member(uuid),public.can_post(uuid),public.create_google_profile(),public.mark_message_edited(),public.start_direct(text),public.create_community(text,boolean),public.discover_communities(),public.join_community(uuid),public.register_device(text),public.delete_my_account() from public,anon,authenticated;
grant execute on function public.is_member(uuid),public.can_post(uuid),public.start_direct(text),public.create_community(text,boolean),public.discover_communities(),public.join_community(uuid),public.register_device(text),public.delete_my_account() to authenticated;

-- DELETE events expose only primary keys; RLS remains enforced for SELECT/INSERT/UPDATE.
alter publication supabase_realtime add table public.messages;
commit;
