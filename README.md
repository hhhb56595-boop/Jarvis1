# JARVIS – personal voice assistant for Android

Kotlin · Jetpack Compose · Room · SpeechRecognizer · TextToSpeech · AlarmManager notifications.

## Build & install (about 10 minutes, first time)

1. Install **Android Studio** (current stable, from developer.android.com/studio).
2. Unzip this project, then **File ▸ Open** and choose the `JARVIS` folder.
   Accept "Trust project" and let Gradle sync finish (needs internet the first time; Studio downloads the SDK pieces it asks for).
3. On your phone: Settings ▸ About phone ▸ tap *Build number* 7 times, then Developer options ▸ enable **USB debugging**. Plug the phone in and approve the prompt.
4. Press the green **Run ▶** button. JARVIS installs and opens.

To get a shareable APK instead: **Build ▸ Build Bundle(s)/APK(s) ▸ Build APK(s)**.
Output: `app/build/outputs/apk/debug/app-debug.apk`. Copy it to the phone and open it
(allow "Install unknown apps" for your file manager when asked).

Command line (after Studio has synced once): `gradle assembleDebug` or `./gradlew assembleDebug`
(if `gradlew` is missing, run `gradle wrapper --gradle-version 8.7` once).

Requirements: Android 8.0+ (API 26), Android Studio with JDK 17+.

## Using JARVIS
| Say / type | What happens |
|---|---|
| "Open YouTube / Chrome / WhatsApp / Instagram / Settings" or any installed app name | asks to confirm, then opens it; says so if it isn't installed |
| "Remind me to study at 7 PM" · "Remind me tomorrow to complete my assignment" · "Remind me in 20 minutes to stretch" | confirms, then schedules a notification |
| "Show my upcoming reminders" · "Cancel reminder study" | lists / cancels (cancel asks first) |
| "Remember that my exam is on Friday" · "What do you remember?" · "Forget exam" | saves (after confirming) / lists / deletes |
| "Call me Alex" | sets the name used in greetings |
| Anything else | answered by the offline brain, or by Claude if enabled |

Tap the mic while JARVIS is speaking to interrupt it and speak again.

## Optional: Claude AI
Settings ▸ AI Brain ▸ *Use Claude*, paste your own API key from console.anthropic.com. Default model `claude-haiku-5-5`
(editable; check Anthropic's docs for current model names). The API is **pay-per-token** and billed separately from
any Claude subscription; see anthropic.com/pricing and set a spending limit in the console. No key is bundled in the app.
The key is stored encrypted on the phone. Messages go to Anthropic only while this is on; saved memories are shared
only if you switch that on separately. If the network or key fails, JARVIS says so and answers offline.

## Safety design
* AI replies are shown/spoken only. They are never executed. Commands come from a local rule-based parser.
* App launches, reminders, memory saves/deletes and name changes all ask for confirmation first (tap Yes or say "yes").
* Mic permission denial, missing TTS voice, missing speech service, no internet, missing apps are all handled with messages.

## Known limitations
* Android gives no voice-gender metadata, so the "female" voice is a best guess; pick another in Settings ▸ Voice.
* Speech recognition uses the phone's speech service and may need internet on some devices.
* Android 12+ requires you to allow "exact alarms" for to-the-minute reminders; otherwise they can be a few minutes late.
* The speaking waveform is decorative; the listening waveform follows your real mic level.
* Not available: no wake word ("Hey JARVIS") — it listens only when you tap the mic.
* The code was written without access to an Android compiler; if Gradle reports an error on first sync, paste it to me and I'll fix it.

## No Android Studio? Build the APK online (free)
1. Create a free GitHub account and a new repository.
2. Upload the *contents* of this folder (including the hidden `.github` folder) to the repository.
3. Open the **Actions** tab ▸ **Build APK** ▸ **Run workflow**. Wait ~5 minutes.
4. Open the finished run, download the **JARVIS-apk** artifact, unzip it, and you get `app-debug.apk`. Copy it to your phone and install it.
