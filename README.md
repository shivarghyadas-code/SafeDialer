# Safe Dialer — spam-blocking phone app for Samsung (Android 10+)

## ⬇ Download
**[Download SafeDialer.apk](https://github.com/shivarghyadas-code/SafeDialer/releases/latest/download/SafeDialer.apk)** — open this link on the phone, then tap the downloaded file to install.

## What it does
| Feature | How |
|---|---|
| Blocks loan / credit-card / sales calls | Rejects India's TRAI **140-series** telemarketing numbers before they ring |
| Blocks fraud calls | International numbers not in contacts, hidden/private numbers, your own numbers and prefixes |
| Blocked numbers are never shown | No ring, no notification, not saved in call log — only a counter |
| Decline & block | One button on the incoming-call screen |
| Hold / resume, mute, speaker, Bluetooth | In-call buttons |
| Keypad during call | For bank IVR menus ("press 1…") |
| Add call, merge (conference), swap | In-call buttons |
| Call recording | ⏺ Record button → saved to `Recordings/Safe Dialer` |
| Noise cancellation | 🎧 button (+ tip for Samsung's "Voice focus") |
| Special codes | `*#06#` IMEI, `*#*#…#*#*` service codes, USSD like `*123#` |
| Call forwarding codes | **Refused on purpose** (`*21*`, `**21*`, `*401*`, `##002#` …) — this blocks the OTP-forwarding scam |
| Saved contacts | Always ring |
| Caller name for unknown numbers | Shows the **registered name** sent by the network instead of the number (tap the name to see the number). Also shown in Recents later |
| Name-based spam blocking | Unknown callers registered as "…Loan…", "…Finance…", "…Credit…", "…Insurance…" are blocked |
| Phone **locked** | iPhone-style **slide to answer** bar |
| Phone **unlocked** | Two round buttons — **swipe up** green to answer, **swipe up** red to decline (a tap alone does nothing, so no pocket answers) |
| Contacts tab (A–Z) | ★ Favourites first, then A, B, C … Z sections and #; A–Z side bar to jump; search by name or number |
| Contact details | All numbers of a person (Mobile / Home / Work…), which numbers have WhatsApp, emails; buttons for Call, Message, WhatsApp chat, WhatsApp voice & video call; edit in Contacts app |
| Add / edit / delete contacts | Done inside Safe Dialer — no Contacts app needed. New contacts are saved to the **Google (Gmail) account** and synced to contacts.google.com. Several numbers per contact, emails, ★ favourite. Save straight from Recents or the keypad |
| Volume button while ringing | 1st press = silence ringtone, 2nd press = decline |

Real bank service calls (1600-series) are **not** blocked.

## Build the APK
1. Install **Android Studio** (free): https://developer.android.com/studio
2. *File → Open* → choose this `SafeDialer` folder. Let it sync (first time downloads ~1 GB).
3. *Build → Build App Bundle(s) / APK(s) → Build APK(s)*.
4. The APK is in `app/build/outputs/apk/debug/app-debug.apk`.

## Install on the Samsung phone
1. Copy `app-debug.apk` to the phone (USB, WhatsApp to self, Google Drive…).
2. Open it in **My Files** → allow "Install unknown apps" when asked → Install.
3. Open **Safe Dialer**, allow the permissions.
4. Go to the **🛡 Blocking** tab and choose one:
   - **Make Safe Dialer the Phone app** — all features (recording, hold, noise button, codes).
   - **Use only as spam blocker** — keeps Samsung's own Phone app, Safe Dialer only blocks spam.

## Honest limits (Android rules, not app bugs)
- **Recording:** Android lets only built-in phone apps record both sides directly. Safe Dialer tries that first;
  if the phone refuses it records through the microphone, so turn on **Speaker** while recording.
  Samsung's own Phone app (India) has built-in recording if you need perfect quality.
- **Noise cancellation:** the button asks the phone's audio chip for extra noise suppression. Samsung's stronger
  **Voice focus** is in Quick Panel → *Mic mode* during a call, and only Samsung can switch that.
- **IMEI (`*#06#`) and service codes** work only when Safe Dialer is the default Phone app.
- **Caller name** comes from the mobile network (CNAP — the name the SIM is registered to). Indian operators
  are rolling this out; where the operator doesn't send a name yet, the number is shown. Apps like Truecaller
  use their own paid database, which a private app cannot access.
- Telemarketing rule is for India (+91). Change the country code in the Blocking tab if needed.
