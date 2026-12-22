# Nimbus Messenger — API & Data Handling Guide

A learning document for the **Nimbus** Android app (`com.nimbus.messenger`).  
Use this to understand how networking and storage are set up, and what actually runs today vs what is prepared for a real backend.

---

## 1. Does this project use a third-party database?

**Local Room is still the day-to-day store.** Supabase (Postgres in the cloud) is now **wired** via `supabase-kt` — create tables with `supabase/schema.sql`, then the app can read/write the cloud DB.

| Storage | What it is | Connected? |
|---------|------------|------------|
| **Room (SQLite)** | Local on-device DB file `nimbus.db` | **Yes — primary UI data today** |
| **DataStore Preferences** | Local key-value settings | **Yes** |
| **Supabase (Postgres)** | Cloud DB via PostgREST + Realtime | **Client wired** — run `supabase/schema.sql` next |
| Firebase / Firestore | Cloud DB | **No** |

Keys live in `local.properties` (`SUPABASE_URL`, `SUPABASE_ANON_KEY`) → `BuildConfig` → `NetworkConfig`.

### Ignore the Connect-panel TodoList sample

Dashboard **Connect → Framework → Android Kotlin** shows a **todo app sample**.  
**Do not** replace `MainActivity` with `TodoList` / `todos` table. This project is Nimbus Messenger — dependencies and `SupabaseClient` are already installed the correct way.

| Connect option | Meaning for you |
|----------------|-----------------|
| **Framework → Android Kotlin** | Correct choice — we installed packages in Gradle |
| **Server** | Backend languages — skip for this mobile app |
| **Direct connection string** | Raw Postgres URL — for desktop tools, **not** the Android app |
| **ORM** | Server ORMs — skip |
| **MCP** | AI tooling — optional (`npx skills add …`) — skip for now |

---

## How to test the Android ↔ Supabase connection (with logs)

### 1. Sync & clean install
1. Android Studio → **Sync Project with Gradle Files**
2. Uninstall the old app (or clear app data) so Room rebuilds with UUID demo ids
3. Run the app

### 2. Watch Logcat
Filter by tag:

```text
NimbusCloud
```

You should see lines like:

| Log | Meaning |
|-----|---------|
| `▶ Creating SupabaseClient…` | Client built from your URL/key |
| `▶ Sign-in started…` / `✓ Cloud profile synced` | Profile written to `profiles` |
| `▶ Pushing demo seed…` | Demo contacts/chats/messages pushed |
| `▶ sendText local insert…` | Message saved in Room first (offline-first) |
| `▶ INSERT messages…` / `✓ messages inserted` | Message uploaded to Supabase |
| `▶ syncFromCloud…` / `✓ SELECT messages returned` | Pull from cloud into Room |

### 3. What to do in the app
1. Sign in with name + phone  
2. Open chat list (seed + cloud push runs)  
3. Open a chat → send a message  
4. In Supabase → **Table Editor → messages** → refresh — your text should appear  

### 4. Flow (learning)
```
UI send
  → Room (status=SENDING)     [local first]
  → WorkManager SendMessageWorker
  → Supabase INSERT messages  [cloud]
  → Room status=SENT
  → AutoResponder reply (local + cloud) for demo
```

---


```
UI (Compose Screens + ViewModels)
        │
        ▼
Domain (UseCases + Repository interfaces + models)
        │
        ▼
Data layer
 ├── Room DAOs          ← primary read/write for chats/messages/users
 ├── DataStore           ← login state, theme, settings
 ├── Retrofit (NimbusApi)← REST ready, barely used (SyncWorker probe only)
 ├── OkHttp WebSocket    ← connection status demo (echo server)
 └── WorkManager        ← send simulation + sync placeholder
```

**Pattern:** Clean Architecture + offline-first  
UI never talks to Room or Retrofit directly. It goes through ViewModels → UseCases → Repositories.

---

## 3. Libraries used for API & data

| Library | Role in this project |
|---------|----------------------|
| **Retrofit** | Defines REST endpoints (`NimbusApi`) and calls them |
| **OkHttp** | HTTP client under Retrofit + WebSocket client |
| **OkHttp LoggingInterceptor** | Logs basic HTTP traffic for learning/debug |
| **kotlinx.serialization** | JSON encode/decode for DTOs (not Gson/Moshi) |
| **Room** | Local SQLite ORM (entities, DAOs, `NimbusDatabase`) |
| **Paging 3** | Loads message history in pages from Room |
| **DataStore Preferences** | Persists user session + app settings |
| **WorkManager** | Background send + periodic sync jobs |
| **Koin** | Dependency injection (`networkModule`, `dataModule`, …) |
| **Coil** | Image loading (avatars, etc.) — not DB related |
| **Coroutines + Flow** | Async work and reactive UI data streams |

Wiring lives in:

- `di/NetworkModule.kt` — Json, OkHttp, Retrofit, Socket
- `di/DataModule.kt` — Room, DAOs, DataStore, Repositories

---

## 4. Local database (Room) — the real data layer

**File:** `data/local/NimbusDatabase.kt`  
**DB name:** `nimbus.db`

### Tables (entities)

| Entity | Table | Purpose |
|--------|-------|---------|
| `UserEntity` | `users` | Current user + contacts |
| `ChatEntity` | `chats` | Chat list metadata (title, last message, unread) |
| `MessageEntity` | `messages` | Individual messages; FK to chat with CASCADE delete |

### DAOs (how you query)

| DAO | Common operations |
|-----|-------------------|
| `UserDao` | upsert, observe self, observe contacts |
| `ChatDao` | observe chats, update last message, unread bump/clear |
| `MessageDao` | insert, update status, **PagingSource** for a chat |

### Example flow — send a message (local)

1. `ChatRepositoryImpl.sendText()` creates a `MessageEntity` with status `SENDING`
2. Inserts into Room via `MessageDao`
3. Updates chat preview via `ChatDao.updateLastMessage`
4. Enqueues `SendMessageWorker` (background)

**Important:** `SendMessageWorker` does **not** call the REST API yet. It **simulates** delivery with delays and uses `AutoResponder` to fake a peer reply into Room.

---

## 5. Preferences (DataStore) — not a database, but important storage

**File:** `data/preferences/UserPreferencesDataSource.kt`  
**Store name:** `nimbus_prefs`

Stores:

- `user_id`, `display_name`, `phone`, `avatar`
- `theme_mode`, `enter_to_send`, `keep_connected`

Auth is **local only**: `AuthRepositoryImpl.signIn()` writes a user into Room + DataStore. There is no login API call.

---

## 6. REST API (Retrofit) — prepared, not production-connected

### Config

```text
Base URL: https://api.nimbus.invalid/v1/
```

Configured in `NetworkModule` with:

- JSON converter (`kotlinx.serialization`)
- 15s connect / 30s read timeouts
- Retry on connection failure
- Basic HTTP logging

### API interface — `NimbusApi`

| Method | HTTP | Path | What it does |
|--------|------|------|--------------|
| `getMessages(chatId, after)` | `GET` | `chats/{chatId}/messages?after=` | Fetch messages after a timestamp |
| `sendMessage(body)` | `POST` | `messages` | Send a message, returns `MessageDto` |

### Request / response models — `Dtos.kt`

**`MessageDto`** (server → app)

```json
{
  "id": "…",
  "chat_id": "…",
  "sender_id": "…",
  "text": "…",
  "type": "TEXT",
  "media_url": null,
  "created_at": 1710000000000
}
```

**`SendMessageRequest`** (app → server)

```json
{
  "chat_id": "…",
  "sender_id": "…",
  "text": "…"
}
```

### Who actually calls the API today?

| Caller | Uses API? | Notes |
|--------|-----------|-------|
| `SyncWorker` | Yes (probe only) | Calls `getMessages("sync-probe")` in a `runCatching`; fails quietly offline |
| `SendMessageWorker` | **No** | Simulates send locally; comment says it *would* POST to `NimbusApi` in a real build |
| UI / Repositories | **No** | Read/write Room + demo seed |

So: the Retrofit stack is a **learning scaffold**. Swap `REST_BASE_URL` and implement repository/worker calls to go online.

---

## 7. WebSocket (realtime) — what you need to connect

WebSocket is the **always-open** channel used for live chat (new messages, typing, online status).  
REST (`NimbusApi`) is for request/response; WebSocket is for push updates.

### What this project connects to today

| Item | Value | Meaning |
|------|-------|---------|
| **URL** | `wss://echo.websocket.events` | Public **demo** echo server (not your chat backend) |
| **Config file** | `NetworkConfig.SOCKET_URL` | Change this one constant to point at a real server |
| **Client class** | `NimbusSocketClient` | Opens/closes the socket with OkHttp |
| **How you turn it on** | Settings → **Keep connected** | Starts `ConnectionService` → calls `socketClient.connect()` |

**Important:** Today this only proves “Connected / Offline”. It does **not** deliver real chat messages. Replies still come from `AutoResponder` in Room.

### Pieces involved in the connection (already in the app)

```
Settings "Keep connected" ON
        │
        ▼
ConnectionService (foreground service)
        │
        ▼
NimbusSocketClient.connect()
        │
        ▼
OkHttp WebSocket ──► SOCKET_URL (wss://…)
        │
        ├── connectionState  → CONNECTING / CONNECTED / DISCONNECTED
        └── incoming         → raw text frames (SharedFlow)
```

| Piece | File | Role |
|-------|------|------|
| URL | `data/remote/NetworkConfig.kt` | Where to connect |
| Client | `data/remote/socket/NimbusSocketClient.kt` | `connect()`, `disconnect()`, `send()`, flows |
| DI | `di/NetworkModule.kt` | Builds client with OkHttp + `SOCKET_URL` |
| Domain API | `ConnectionRepository` | App code calls connect/disconnect here |
| Keep-alive | `data/service/ConnectionService.kt` | Keeps socket alive in background + notification |
| Trigger | `SettingsScreen` | Starts/stops service when toggle changes |

### What YOU need for a real WebSocket connection

To use realtime messaging (not the echo demo), you need these:

1. **A WebSocket server URL**  
   Example forms:
   - `wss://your-api.com/realtime`
   - Supabase: `wss://YOUR_PROJECT.supabase.co/realtime/v1/websocket?apikey=…`
   - Your own Node/Spring/etc. socket endpoint  

2. **Put that URL in config**

```kotlin
// NetworkConfig.kt
const val SOCKET_URL = "wss://YOUR_REAL_SERVER/path"
```

3. **Internet + cleartext rules**  
   - Device/emulator must have network access  
   - Prefer `wss://` (secure). Plain `ws://` needs cleartext permission on Android  

4. **Auth (usually required on real backends)**  
   Today `NimbusSocketClient` connects with **no headers / no token**.  
   For a real API you typically add something like:

```kotlin
Request.Builder()
    .url(url)
    .addHeader("Authorization", "Bearer YOUR_TOKEN")
    .build()
```

5. **Message format both sides agree on**  
   This app already prepared `SocketEnvelope` in `Dtos.kt`:

```json
{
  "event": "message",
  "chat_id": "…",
  "sender_id": "…",
  "text": "…",
  "ts": 1710000000000
}
```

6. **Handle incoming frames** (not wired for chat yet)  
   Listen to `NimbusSocketClient.incoming`, parse JSON → insert into Room via `MessageDao`.  
   Right now nothing maps socket messages into the chat UI.

7. **Optional: keep connection alive**  
   Use Settings → Keep connected (`ConnectionService`) so the socket stays open when the app is in background.

### Connection states you will see

| State | Meaning |
|-------|---------|
| `DISCONNECTED` | Not connected |
| `CONNECTING` | Handshake in progress |
| `CONNECTED` | Live WebSocket open |

### Demo vs real — quick compare

| | **Current (demo)** | **What you need (real)** |
|--|--------------------|---------------------------|
| Server | `echo.websocket.events` | Your backend / Supabase / similar |
| Purpose | Show Connected/Offline | Push live messages |
| Auth | None | Token / API key headers |
| Incoming used for chat? | No | Yes — parse → Room → UI |
| Send chat over socket? | No | Optional; or keep REST send + socket receive |

### Minimal steps to switch from demo → real

1. Replace `SOCKET_URL` in `NetworkConfig.kt`
2. Add auth headers in `NimbusSocketClient.connect()` if your server needs them
3. Collect `incoming` and save messages to Room
4. Turn on **Keep connected** in Settings to open the socket

---

## 8. Mappers — keeping layers separate

**File:** `data/mapper/Mappers.kt`

| From | To | Why |
|------|----|-----|
| `UserEntity` | `User` (domain) | UI never depends on Room types |
| `MessageEntity` | `Message` | Also sets `INCOMING` / `OUTGOING` from current user id |
| `ChatEntity` | `Chat` | Builds preview + status for chat list |

Remote DTOs (`MessageDto`) are intentionally separate from Room entities so the network schema can change without rewriting the DB.

---

## 9. End-to-end mental model (today)

### Sign in
`Onboarding` → `AuthRepositoryImpl` → Room user + DataStore → seeded demo chats via `DemoSeed`

### Open chat list
Room `ChatDao.observeChats()` → map to domain → Compose UI

### Send message
Room insert (`SENDING`) → WorkManager → fake status `SENT` → `DELIVERED` → `READ` → fake peer reply inserted into Room

### “Sync”
`SyncWorker` may try REST; with placeholder URL it fails safely and the app keeps working offline

### Stay connected
Settings toggle → `ConnectionService` → WebSocket to echo server → notification shows Connected/Offline

---

## 10. How to attach a real backend later (learning path)

1. Change `NetworkConfig.REST_BASE_URL` to your API (or Supabase REST URL).
2. Change `SOCKET_URL` to your realtime endpoint.
3. In `SendMessageWorker`, replace the delay simulation with:
   - `api.sendMessage(SendMessageRequest(...))`
   - update Room with returned `MessageDto` / status
4. In sync / repository, call `api.getMessages(...)`, map DTOs → entities, upsert into Room.
5. Parse `SocketEnvelope` from `NimbusSocketClient.incoming` and insert new messages into Room.

Until those steps are done, treat the project as: **local Room messenger with API/WebSocket wiring ready for a real server**.

---

## 11. Key files cheat sheet

```
data/remote/NetworkConfig.kt          → URLs
data/remote/api/NimbusApi.kt          → REST endpoints
data/remote/dto/Dtos.kt               → JSON models
data/remote/socket/NimbusSocketClient.kt
di/NetworkModule.kt                   → Retrofit / OkHttp / Socket DI
di/DataModule.kt                      → Room / repos DI
data/local/NimbusDatabase.kt
data/local/entity/*.kt
data/local/dao/*.kt
data/preferences/UserPreferencesDataSource.kt
data/repository/ChatRepositoryImpl.kt → main chat/message logic
data/worker/SendMessageWorker.kt      → send pipeline (simulated)
data/worker/SyncWorker.kt             → REST probe
data/mapper/Mappers.kt
```

---

## Quick answers

1. **Third-party DB attached?** No — only **local Room SQLite** (+ DataStore).
2. **What is used for API?** Retrofit + OkHttp + kotlinx.serialization (placeholder base URL).
3. **What is used for data handling day-to-day?** Room DAOs, repositories, WorkManager simulation, demo seed data.
4. **Realtime?** OkHttp WebSocket to a public echo server for connection-state practice, not real messaging.
