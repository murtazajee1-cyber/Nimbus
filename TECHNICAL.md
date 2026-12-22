# Nimbus Messenger — Technical Overview

Nimbus is an **offline-first Android messenger** for a firm directory. The UI reads **Room**. The cloud is **Supabase** (Postgres + Auth + Realtime + Storage). Messages are **E2E encrypted** (Signal-style sessions). There is **no Firebase / FCM**. Locked-screen alerts use a **foreground Realtime listener** plus a short inbox poll.

Package: `com.nimbus.messenger` · minSdk 26 · Compose + Koin + WorkManager.

---

## How to run

1. Put `SUPABASE_URL` and `SUPABASE_ANON_KEY` in `local.properties`.
2. Apply SQL in `supabase/` (start with `schema.sql`; see [SQL phases](#supabase-sql) and `supabase/FIRM_SETUP.md`).
3. Insert the user’s email into `firm_members` (`is_active = true`) before they can sign up.
4. Install, register with that email, turn **Message notifications** on for background alerts.

Logcat tags: `NimbusCloud`, `NimbusCrypto`.

---

## Architecture

```
Compose screens + ViewModels
        │  UseCases (thin)
        ▼
Domain: models + repository interfaces
        ▼
Data
 ├── Room (nimbus.db)          ← UI source of truth
 ├── DataStore                 ← session, settings
 ├── EncryptedSharedPreferences ← E2E identity keys
 ├── supabase-kt               ← Auth, PostgREST, Realtime, Storage
 └── WorkManager               ← send retry, inbox reply, periodic sync
```

UI never talks to Room or Supabase. Koin modules: `networkModule`, `dataModule`, `domainModule`, `workerModule`, `viewModelModule` (`di/Modules.kt`). Started in `NimbusApp`.

**Entry:** `MainActivity` → `NimbusAppRoot` → crypto unlock (if needed) → `NimbusNavGraph`.

| Route | Screen |
|-------|--------|
| `onboarding` | Email/password sign-in |
| `chats` | Conversation list |
| `new_chat` | Firm directory |
| `conversation/{chatId}` | Thread (paging, reverse layout) |
| `settings` | Profile, notifications, theme |
| `firm_admin` | Invite members (admins) |

---

## Package map

| Path | Role |
|------|------|
| `presentation/` | Compose UI + ViewModels |
| `domain/` | Models, repository contracts, use cases |
| `data/local/` | Room entities/DAOs (`User`, `Chat`, `Message`, crypto sessions) |
| `data/remote/supabase/` | `SupabaseMessengerDataSource` — REST/RPC |
| `data/remote/realtime/` | Message + presence WebSocket observers |
| `data/crypto/` | Keys, Signal cipher, media cipher, identity-sealed copies |
| `data/repository/` | Implementations |
| `data/service/` | `RealtimeListenerService`, restarter, boot receiver |
| `data/push/` | Inbox poll + inbound notification gate |
| `data/worker/` | `SendMessageWorker`, `SyncWorker`, `NotificationReplyWorker` |
| `core/notification/` | Channels, heads-up UI, reply/mark-read receiver |

---

## Auth and firm membership

- Supabase **email/password**. Deep link: `com.nimbus.messenger://login-callback`.
- Only emails in `firm_members` can join. Profiles are `profiles.id = auth.users.id`.
- `AuthRepositoryImpl` syncs profile, publishes E2E public keys, starts/stops the background listener.
- After sign-in, `ChatRepository.seedIfEmpty()` / `refreshFirmDirectory()` loads colleagues from the firm RPC.

---

## Encryption (E2E)

| Piece | What it does |
|-------|----------------|
| `KeyManager` | Identity + signed prekey + one-time prekeys in EncryptedSharedPreferences |
| `user_keys` / `one_time_prekeys` | Public directory on Supabase |
| `SignalCipher` | Per-peer ratchet sessions (`CryptoSessionEntity` in Room) |
| Cloud `messages` | **Ciphertext only** (`ciphertext`, `message_type`, `ratchet_header`). Plaintext is not stored for the peer path |
| `identity_backups` | Password-wrapped identity so a **new phone** can restore the same keys |
| `sender_copy` | Identity-sealed copy of **your own sent** text |
| `owner_copy` | Identity-sealed copy after decrypt so **history** works on a new device (session ≠ identity) |

New device: same account password → restore backup → `redDecryptAllChats()`. Old phone should run once after `phase3b_owner_copy.sql` so `owner_copy` is backfilled.

`BuildConfig.E2E_ENCRYPTION_ENABLED` is `true`. Media: encrypt locally, upload to Storage, wrap the media key in `media_key_ciphertext`.

---

## Message send (offline-first)

```
ConversationViewModel → SendMessageUseCase → ChatRepositoryImpl.sendText()
  1. Insert Room row status=SENDING (UI updates immediately)
  2. Encrypt for peer (Signal) if E2E + peer has published keys
  3. INSERT ciphertext (+ sender_copy) to Supabase
  4. Enqueue SendMessageWorker → status SENT (and optional demo auto-reply)
```

If the peer has no prekey bundle, send **fails locally** (they must have signed in once). Receipts (`status` SENT / DELIVERED / READ) live on `messages.status` and sync via Realtime updates.

---

## Message receive

Two paths, same Room write:

1. **Realtime** — `RealtimeMessageObserver` subscribes to `public.messages` INSERT/UPDATE/DELETE. Decrypt, upsert Room, notify.
2. **Poll** — `MessageInboxPoller` every ~5s while `RealtimeListenerService` runs (covers stalled WebSockets with screen off).

`InboundMessageNotifier` shows a system notification unless: alerts off, or the app is **foreground and that chat is open**.

Read ticks: opening a chat → `markChatRead` → cloud status update → peer’s ticks update over Realtime.

---

## Background notifications (no FCM)

```
Settings: Message notifications ON
  → PushRepository.syncBackgroundListener()
  → RealtimeListenerService (foreground, type dataSync)
       ├── Realtime subscription
       ├── Presence
       └── Inbox poll
```

Quiet ongoing notification: “Listening for messages”. Incoming messages use channel `nimbus_messages_v3` (high importance).

**Android 12 and below:** swipe from Recents often kills the process.

- Manifest: `stopWithTask="false"`
- `onTaskRemoved` → `ListenerRestarter` (AlarmManager) → `ListenerRestartReceiver`
- `NimbusApp.onCreate` calls `syncBackgroundListener()` if the process restarts
- `BootCompletedReceiver` after reboot / app update
- Small icon must be white (`ic_stat_notify`); colored launcher icons often fail on API 26–32

`POST_NOTIFICATIONS` is required on API 33+. OEM battery restrictions (Xiaomi/Oppo/Vivo) can still stop the service; user may need unrestricted background.

Optional later: ntfy webhook (`supabase/phase6_push.sql`). Not required.

Notification **Reply** / **Mark read** go through `NotificationActionReceiver` → `NotificationReplyWorker` (not a long-running broadcast). Reply stays until the user swipes the notification.

---

## Presence and typing

`RealtimePresenceObserver` + `PresenceRepository`. Lifecycle: `AppLifecyclePresence` / `PresenceRules`. SQL: `supabase/phase4_presence.sql`.

---

## Local data

Room **version 4**, destructive migration on schema change (`fallbackToDestructiveMigration`).

| Table | Use |
|-------|-----|
| `users` | Self + contacts |
| `chats` | List preview, unread, peer |
| `messages` | Thread + paging |
| crypto sessions | Ratchet state |

Preferences: login, theme, `messageNotificationsEnabled`, `keepConnected`.

---

## Supabase SQL

Run in order for a new project (safe to re-run where noted):

| File | Purpose |
|------|---------|
| `schema.sql` | Firm, profiles, chats, members, messages, keys, RLS, Realtime |
| `e2e_keys_setup.sql` / `messages_e2e_setup.sql` | Extra key/message columns if not in schema |
| `storage_setup.sql` | Encrypted media bucket |
| `phase1_receipts.sql` | Status indexes |
| `phase2_media.sql` | Media columns |
| `phase3_identity_backup.sql` | `identity_backups`, `sender_copy` |
| `phase3b_owner_copy.sql` | `owner_copy` |
| `phase4_presence.sql` | Presence |
| `firm_members_admin_policies.sql` | Admin invites from the app |
| `phase6_push.sql` | Optional ntfy table only |

---

## Debugging checklist

| Symptom | Where to look |
|---------|----------------|
| Cannot sign up | `firm_members` email + active; Auth confirm email / Site URL (`FIRM_SETUP.md`) |
| Send fails encrypt | Peer must have published `user_keys` (they signed in) |
| New phone: “before this device was linked” | Restore identity backup; run `owner_copy` SQL; open old phone once |
| No alerts when app swiped (≤12) | Listener running? Battery unrestricted? Logcat `RealtimeListenerService` / `ListenerRestarter` |
| Chat list empty | `syncChatsFromCloud` / `chat_members` membership |

`API_AND_DATA_GUIDE.md` is an older learning note (some Retrofit/demo paths are leftover). This file is the current product flow.
