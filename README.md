# Nimbus Messenger

Nimbus is an offline-first Android messenger for a private team. Only people on the team's invite list can join, and messages are end-to-end encrypted. It is built with Kotlin and Jetpack Compose, with Supabase as the backend.

> **Learning project.** The encryption follows Signal-style ideas but is a custom implementation that has not been independently audited. Don't rely on it for sensitive communication.

## Features

- **Private and group chats** with quoted replies, starred messages and delete for everyone
- **Media messages:** images, video, audio and documents, encrypted before upload
- **Offline-first:** messages are saved on the device first, then synced
- **Delivery and read receipts,** typing indicators, and online / last seen
- **Background notifications without Firebase,** with reply and mark-as-read actions
- **Key restore on a new phone** using the account password
- **Invite-only sign-up,** with an admin screen for adding members

## Tech stack

| Area | Libraries |
|---|---|
| UI | Jetpack Compose, Material 3, Navigation Compose, Coil |
| Dependency injection | Koin |
| Local data | Room, DataStore, Paging 3 |
| Backend | Supabase (Auth, PostgREST, Realtime, Storage) |
| Background work | WorkManager, foreground service |
| Encryption | Tink, AndroidX Security Crypto |

## Getting started

You need a recent version of Android Studio, the Android SDK, a device or emulator running Android 8.0 (API 26) or later, and a [Supabase](https://supabase.com) project.

### 1. Clone the project

```bash
git clone https://github.com/murtazajee1-cyber/Nimbus.git
cd Nimbus
```

### 2. Add your Supabase keys

Android Studio creates `local.properties` in the project root. Add these lines to it:

```properties
SUPABASE_URL=https://your-project.supabase.co
SUPABASE_ANON_KEY=your-anon-key
```

This file is ignored by git. Never commit it, and never put the Supabase `service_role` key in the app.

### 3. Set up the database

For a new Supabase project, run these files from [`supabase/`](supabase) in the SQL Editor, in this order:

1. `schema.sql`
2. `storage_setup.sql`
3. `get_firm_peer_profiles.sql`
4. `phase0_stabilize.sql`
5. `phase1_receipts.sql`
6. `phase2_media.sql`
7. `phase3_identity_backup.sql`
8. `phase3b_owner_copy.sql`
9. `phase4_presence.sql`
10. `firm_members_admin_policies.sql`
11. `phase7_wave1.sql`
12. `phase8_wave3.sql`

`phase6_push.sql` is optional. The other scripts are for repairing, upgrading or cleaning up an existing database, so read them before running them.

### 4. Invite the first user

Add your own email, in lowercase, as an admin:

```sql
insert into firm_members (email, display_name, role)
values ('you@example.com', 'Your Name', 'admin')
on conflict (email) do update set is_active = true, role = 'admin';
```

Then enable **Email** under Authentication → Providers in Supabase. See [FIRM_SETUP.md](supabase/FIRM_SETUP.md) for email confirmation settings and common sign-in problems.

### 5. Run the app

Run the `app` configuration in Android Studio, or install it from a terminal:

```bash
./gradlew installDebug
```

On Windows, use `.\gradlew.bat installDebug`. If it stops with `-classpath requires class path specification`, set `JAVA_HOME` to a full JDK 21 folder and try again. Register with the email you invited. To try a chat, invite a second email and sign in with it on another device.

## Tests

```bash
./gradlew testDebugUnitTest
```

## Project structure

```text
app/src/main/java/com/nimbus/messenger/
├── presentation/   Compose screens and ViewModels
├── domain/         Models, repository interfaces and use cases
├── data/           Room, Supabase, encryption, workers and services
├── core/           Notifications, networking and shared utilities
└── di/             Koin modules
supabase/           Database scripts and setup guide
```

The UI reads from Room, and the data layer keeps Room in sync with Supabase.

## Documentation

- [Technical overview](TECHNICAL.md): architecture, encryption, message flow and debugging
- [Firm setup](supabase/FIRM_SETUP.md): Supabase and member setup
- [API and data guide](API_AND_DATA_GUIDE.md): earlier learning notes, partly out of date
