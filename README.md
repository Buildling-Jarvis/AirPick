<div align="center">

<img src="docs/logo.svg" width="112" alt="AirPick logo" />

# AirPick

**Answer phone calls with your voice. Hands-free, 100% offline.**

When your phone rings, say **“phone pick the call”** and AirPick answers it and turns on the speaker.<br/>
Say **“phone reject the call”** to decline. Works in **English** and **తెలుగు (Telugu)**.

### [⬇️ Download AirPick.apk (latest)](https://github.com/Buildling-Jarvis/AirPick/releases/latest/download/AirPick.apk)

<sub>Android 8.0+ · ~140 MB (includes both offline speech models) · <a href="https://github.com/Buildling-Jarvis/AirPick/releases">all releases</a></sub>

</div>

---

<p align="center">
  <img src="docs/screen-setup.png" width="300" alt="Setup screen" />
  &nbsp;&nbsp;
  <img src="docs/screen-test.png" width="300" alt="Voice commands and test screen" />
</p>

## Why

Your hands are full, wet, or driving, and the phone rings. AirPick lets you answer without touching it:

- 🎙️ **Voice answer and reject** with phrases you choose
- 🔊 **Speaker turns on automatically**, unless Bluetooth earbuds or a wired headset are connected (then audio stays there)
- ✈️ **Fully offline.** Speech recognition runs on the phone. No internet, no account, no audio ever leaves the device.
- 🔋 **No battery drain when idle.** The microphone is used only while the phone is ringing, then released.
- 📱 **Any Android phone** (8.0 → 16), any brand, any calling app (Google Phone, Samsung, Xiaomi, OnePlus/Oppo, …)
- 🌐 **English and Telugu**, switchable in the app

## Install (no computer needed)

1. **Download** [`AirPick.apk`](https://github.com/Buildling-Jarvis/AirPick/releases/latest/download/AirPick.apk) on the phone and open it. Allow *Install from this source* if asked.
2. **Open AirPick** and tap each step in the **Setup** card until all are green:

   | Step | Why it's needed |
   |---|---|
   | **Permissions** | Microphone (hear the phrase), phone state (know when it rings), call control (answer/reject) |
   | **Accessibility** | Fallback answering on phones that block the normal method |
   | **Notification access** | Presses *Speaker* on the call notification, so the speaker turns on |
   | **Run in background** | Stops Android from putting AirPick to sleep |
   | **Auto-start** | Needed on Xiaomi, Oppo, Vivo, Realme, Huawei |

3. **“Restricted setting” / toggle greyed out?** Android 13+ blocks Accessibility and Notification access for apps not installed from the Play Store. Go to **App info → ⋮ (top-right) → Allow restricted settings**, then try the step again.
   *If the ⋮ menu is missing, first try to switch AirPick on in Accessibility once (you'll see the “Restricted” popup), then go back to App info. The menu appears.*
4. Use **Try it** to practise your phrase, then call your phone from another one.

> The top card shows **● Ready** when everything is set.

## Using it

| You say (while it rings) | AirPick does |
|---|---|
| `phone pick the call` | Answers, then switches to speaker (if no headset) |
| `phone reject the call` | Declines the call |
| ఫోన్ కాల్ ఎత్తు | Answers (Telugu) |
| ఫోన్ కాల్ కట్ చెయ్ | Declines (Telugu) |

- Change the phrases under **Voice commands**. AirPick checks each word against the offline dictionary and tells you if a word can't be recognised. **3–4 words work best**: very short phrases can trigger by accident.
- Keep the ringtone around **60–75 %** volume so your voice isn't drowned out.
- Rejecting by voice can be switched off.

## How it works

```
 Phone rings ─► AirPick wakes (call-state listener; nothing runs before this)
                │
                ▼
   Foreground service opens the mic
   Vosk (offline) listens ONLY for your phrases ──── no match in 2 min / call ends ─► mic released
                │ match
                ▼
   Answer:  TelecomManager.acceptRingingCall()      Reject: TelecomManager.endCall()
            └ fallback: tap/swipe the dialer's Answer button (accessibility)
                │ call connected, no headset
                ▼
   Speaker: press "Speaker" on the dialer's call notification
            └ fallback: open the in-call screen and press its Speaker button
            (checks the real audio route first, so it never toggles the speaker back off)
```

- **Speech:** [Vosk](https://alphacephei.com/vosk/) small models (`vosk-model-small-en-us-0.15`, `vosk-model-small-te-0.42`) restricted to a tiny grammar of just your phrases. That makes it fast (~100 ms per check) and very hard to trigger by accident.
- **Why the speaker uses the notification:** since Android 12, only the default calling app may change a phone call's audio route. AirPick asks the calling app to do it through its own Speaker control, which works whether the screen is locked, unlocked or showing another app.
- **Activity log:** the **Activity** card in the app shows what happened on recent calls. It's the first place to look if something doesn't work.

## Troubleshooting

| Problem | Fix |
|---|---|
| Nothing happens when the phone rings | Check the top card says **Ready**. On Xiaomi/Oppo/Vivo/Realme, enable **Auto-start** and set Battery to **No restrictions / Allow background activity**. |
| Activity log says *“mic returns pure silence”* | Android blocked the mic in the background. Make sure **Run in background** is green and the app isn't restricted in battery settings. |
| Call answers but no speaker | Turn on **Notification access** (step 3). |
| Accessibility turned itself off | Android disables it when an app is *force-stopped*. Switch it on again in the Setup card. |
| Phrase not recognised | Use **Try it** to see what AirPick hears. Speak a bit louder or lower the ringtone volume. Try a longer phrase. |

## Build from source

Requirements: JDK 17, Android SDK (platform 35), Python 3.

```bash
git clone https://github.com/Buildling-Jarvis/AirPick.git
cd AirPick
./tools/fetch-models.sh          # downloads the offline speech models (~100 MB, not stored in git)
./gradlew assembleDebug          # → app/build/outputs/apk/debug/app-debug.apk
```

For a signed release build, create `keystore.properties` in the project root (it is git-ignored):

```properties
storeFile=your-release.jks
storePassword=…
keyAlias=…
keyPassword=…
```

then run `./gradlew assembleRelease`.

### Project layout

| File | Role |
|---|---|
| `CallStateHub.kt` | Reacts to ringing / answered / ended; starts and stops listening |
| `PhraseListener.kt` | Microphone + Vosk phrase spotting |
| `CallController.kt` | Answer / reject with fallbacks, and speaker routing |
| `CallNotificationListener.kt` | Presses the *Speaker* action on the calling app's notification |
| `CallAutoAnswerService.kt` | Accessibility fallbacks (tap/swipe Answer, press Speaker on screen) |
| `VoiceListenerService.kt` | Foreground service that allows mic access while ringing |
| `ModelManager.kt` | Unpacks the bundled speech model; checks phrase words |
| `MainActivity.kt` | Setup, phrases, test, activity log |
| `tools/fetch-models.sh` | Downloads the Vosk models into `app/src/main/assets/models/` |

## Privacy

AirPick has **no internet permission**. Audio is processed on the device, only while the phone is ringing, and is never stored or sent anywhere.

## Credits

- Offline speech recognition by [Vosk](https://github.com/alphacep/vosk-api) (Apache 2.0) and its English and Telugu models by Alpha Cephei.
