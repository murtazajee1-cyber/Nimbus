# Firm E2E setup checklist

1. Run [`schema.sql`](schema.sql) in Supabase SQL Editor.
2. Run [`storage_setup.sql`](storage_setup.sql) for encrypted media bucket.
3. **Add every employee email to `firm_members` (lowercase)** — required before sign-up/sign-in:

```sql
-- Replace with the exact Gmail/work email used in the app
insert into firm_members (email, display_name, role)
values ('you@gmail.com', 'Your Name', 'member')
on conflict (email) do update set is_active = true;
```

Check: Table Editor → `firm_members` → your row exists and `is_active` is `true`.

## Admin: add employees from the app (no SQL)

1. Run **`supabase/firm_members_admin_policies.sql`** once in SQL Editor (allows admins to insert into `firm_members`).
2. Sign in as a user with `role = admin` in `firm_members` (e.g. `admin@example.com`).
3. **Settings → Manage firm invites** → enter email + name → **Add to firm list**.
4. New employee **Signs in** on their phone → everyone else sees them in **+ New chat** automatically.
4. Enable Email auth in Supabase → Authentication → Providers.
5. In Android `local.properties`:
   - `SUPABASE_URL=...`
   - `SUPABASE_ANON_KEY=...`
6. Install app on two devices/emulators → Register with invited emails → Start chat → Verify shield safety number.
7. Confirm Table Editor → `messages` shows `ciphertext` populated and `text` null.

## Fix: email confirm opens localhost and says “refused to connect”

That is **not** an Android bug. Supabase’s confirmation link redirects to the dashboard **Site URL**, which defaults to `http://localhost:3000`. Your PC is not running a web app there → `ERR_CONNECTION_REFUSED`.

### Fastest fix for firm / learning (recommended)

1. Supabase Dashboard → **Authentication** → **Providers** → **Email**
2. Turn **Confirm email** **OFF**
3. Register again in the app (or Sign in with the same password)

### If you want to keep Confirm email ON

1. Dashboard → **Authentication** → **URL Configuration**
2. Set **Site URL** to:

```text
com.nimbus.messenger://login-callback
```

3. Under **Redirect URLs**, add the same URL and Save
4. Re-send the confirmation email (or sign up again)
5. **Open the link on the Android phone/emulator** where Nimbus is installed (not on a Windows PC browser)
6. Gmail may show a long `google.com/url?q=...supabase.co/auth/v1/verify...` link — that is normal; tap it and choose **Open with Nimbus** when prompted
7. The app calls `handleDeeplinks` and logs in automatically (Logcat: `NimbusCloud`)

**If you clicked the link on a PC:** Supabase may still mark the email confirmed, but the `com.nimbus.messenger://` redirect cannot open on Windows. In that case open the app and tap **Sign in** with the same email/password.

**If the link expired:** Dashboard → Users → user → **Send confirmation email** again, or use manual confirm below.

### Manual confirm (no email link)

Dashboard → **Authentication** → **Users** → open the user → **Confirm email** / mark confirmed → then **Sign in** in the app.

Logcat filters: `NimbusCloud`, `NimbusCrypto`
