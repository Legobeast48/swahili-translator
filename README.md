# Sikiliza — live Swahili → English in your headphones

Android app. It listens to people speaking Swahili through the phone's own microphone. After each pause it translates what was said and speaks the English into your Bluetooth headphones. A running transcript in both languages is shown on screen and saved to the phone.

## How it works

1. **Phrase detection (on the phone)**: the microphone listens continuously, and the speech is cut into phrases at natural pauses (the default is 0.7 s, which you can change in Settings).
2. **Speech → Swahili text**: each phrase is sent to Google Cloud Speech-to-Text (sw-TZ or sw-KE). The other option is OpenAI's transcription model.
3. **Swahili → English**: Google Cloud Translation, or an OpenAI chat model that is given the previous few sentences as context.
4. **English voice**: the phone's own text-to-speech plays it through the media channel, so it reaches Bluetooth headphones at full quality.

Phrases are translated in parallel and spoken in the order they were heard. Expect a delay of about 1–3 seconds after the speaker pauses.

If no headphones are connected, the English plays from the phone's speaker. While it plays, the app stops listening so it doesn't pick up its own voice.

## Easiest: free Gemini API key (no card needed, on a laptop)

1. Go to <https://aistudio.google.com> and sign in with a Google account.
2. Click **Get API key → Create API key**, and copy it.
3. In the app: **Settings → Google Gemini → Gemini API key**, then paste it in.

The free tier has per-minute and daily request limits, and Google may use free-tier data to improve its products. If you reach the limit, the app shows a "Quota or rate limit" message.

## Getting a Google Cloud API key (on a laptop)

1. Go to <https://console.cloud.google.com> and sign in with a Google account.
2. Create a project (e.g. "Sikiliza") and link a billing account. A payment card is required.
3. Go to **APIs & Services → Library** and enable **Cloud Speech-to-Text API** and **Cloud Translation API**.
4. Go to **APIs & Services → Credentials → Create credentials → API key**.
5. Edit the new key. Under **API restrictions**, choose *Restrict key* and tick only the two APIs above. Save.
6. Copy the key into the app: **Settings → Google Cloud API key**.

Cost: you pay for the seconds of speech that are sent, not for silence. For current rates and free monthly allowances, check Google's Speech-to-Text and Translation pricing pages.

## Building

Every push to `main` builds the APK on GitHub Actions and publishes it under **Releases** as `Sikiliza-<n>.apk`. All builds are signed with the same key (`app/debug.keystore`), so a new build installs over the old one and keeps your settings.

## Installing on the Huawei P30 (phone steps)

1. Download the APK from the repo's Releases page. Either sign in to GitHub in the phone's browser, or download it on the laptop and copy it across by USB.
2. Open the APK. When asked, allow installs from this source.
3. Open Sikiliza and go to **Settings**. Paste in your API key and press **Test voice** with your headphones connected.
4. In Settings, press **1. Allow background running** and **2. Open Huawei App launch**. In App launch, set Sikiliza to *Manage manually* and turn on all three switches. Without this, EMUI stops the app when the screen goes off.
5. Back on the main screen, press **START** and allow microphone access.

## Transcripts

Each session is saved as a text file in `Android/data/com.jlegg.sikiliza/files/transcripts/` on the phone. You can also send the current transcript from the share button.
