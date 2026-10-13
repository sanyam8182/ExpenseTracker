# Google Cloud setup for SPIKE-01 and SPIKE-02

You do this once. It takes about 20 minutes. The spikes test how the app signs in to Google and uses Google Drive and Sheets, so they need a Google Cloud project that you own.

Google changes its console often. If a button has moved, look for the same words nearby, and tell me what you see.

## Rules that keep this safe

- Never send me a password, a token or a code. I never need them.
- Use **synthetic data only**. The spike Sheets hold fake rows, never real expenses.
- Use two Google accounts you control. Call them **Account A** (the owner) and **Account B** (the invitee). They can be your two pilot users' accounts or two throwaway test accounts.

## 1. Create the project (as Account A)

1. Go to https://console.cloud.google.com and sign in as **Account A**.
2. Click the project picker at the top, then **New project**.
3. Name it `Expense Tracker Spikes`. Leave organisation as it is. Click **Create** and select the new project.

## 2. Turn on the two APIs

1. Open **APIs & Services > Library**.
2. Search for **Google Drive API**, open it, click **Enable**.
3. Search for **Google Sheets API**, open it, click **Enable**.

## 3. Set up the consent screen

Open **APIs & Services > OAuth consent screen** (in newer consoles this is called **Google Auth Platform**).

1. **Branding:** app name `Expense Tracker Spikes`; user support email and developer contact email: Account A.
2. **Audience:** choose **External**, and keep the publishing status as **Testing**. Under **Test users**, add **both** Account A and Account B.
3. **Data access** (scopes): add these three, which the spike compares to find the smallest set that works:
   - `https://www.googleapis.com/auth/drive.file`
   - `https://www.googleapis.com/auth/drive.metadata.readonly`
   - `https://www.googleapis.com/auth/spreadsheets`

Expect a screen saying the app is **unverified** when a test user signs in. That is normal in Testing mode: tap **Advanced**, then **Go to Expense Tracker Spikes**. In Testing mode, sign-in grants also **expire after 7 days**. The spike measures what the app does when that happens (AC 48, "seven-day Testing-mode implications").

## 4. Create the Android OAuth client

1. Open **APIs & Services > Credentials** (or **Google Auth Platform > Clients**).
2. Click **Create credentials > OAuth client ID** (or **Create client**).
3. Application type: **Android**.
4. Name: `Spikes debug`.
5. Package name: `com.expensetracker.spikes`
6. SHA-1 certificate fingerprint (this is the public fingerprint of this computer's debug key; it is not a secret):

   ```
   89:3E:C4:B0:B5:B8:C6:68:97:05:CE:55:96:EA:6E:A5:2B:65:68:3E
   ```

7. Click **Create**. You do not need to copy anything from the result. There is no secret to keep.

The real app, `com.expensetracker.app`, will need its own client later with its release key. That is not part of this spike.

## 5. Put the accounts on a device

The sign-in screen offers only Google accounts that are on the device that runs the test. Choose one:

| Option | What it takes | Notes |
|---|---|---|
| **Emulator with Google Play** | I add both test accounts to the emulator | Keeps your personal phones untouched. Needs a Play Store system image. I will check the one on this machine |
| **One pilot phone** | Add Account A and B in Settings > Accounts | Fastest, but changes your phone's accounts. Remove them afterwards |
| **Two phones** | Account A on one phone, Account B on the other | Closest to the real two-person case |

Tell me which you prefer. The emulator is my recommendation.

## 6. Tell me when it is done

Reply with: "project created, consent screen set to Testing, both test users added, Android client created", and which option in section 5 you chose. Do not send the accounts' passwords.

## What the spikes will do with it

- **SPIKE-01:** sign in; list only Sheets that someone else owns and shared with you and whose name starts with `ExpenseTracker Shared –`; read and write one; remove access; check how the smallest scope set behaves; reinstall as the same owner and see if the Sheet is found again.
- **SPIKE-02:** share a marked Sheet, let the second account's app find it and join automatically, remove a member, and try the wrong cases (a stranger, a second member, a partial failure).
