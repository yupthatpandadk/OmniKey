# ⌨️ OmniKey — all-in-one phone keyboard

One keyboard for Android and iPhone with typing, emoji, GIFs, stickers, clipboard, pins, AI writing and translation.

| | Android | iPhone |
|---|---|---|
| Typing: autocorrect, suggestions, learns your words | ✅ | ✅ (uses Apple's spell checker too) |
| Swipe typing | ✅ | ✅ |
| English + Danish layouts (æ ø å), long-press accents, number row | ✅ | ✅ |
| Space-bar cursor slide, double-space full stop, auto-caps, caps lock | ✅ | ✅ |
| Emoji with search and recents | ✅ | ✅ |
| GIFs & stickers (GIPHY), your own stickers | ✅ sent straight into the chat | ✅ copied, then you paste |
| 📌 Pin GIFs/stickers | ✅ | ✅ |
| Clipboard history + 📌 pinned texts (snippets) | ✅ | ✅ (needs Full Access) |
| Tools: cursor pad, select, copy/cut/paste, undo/redo, one-handed mode | ✅ | ✅ (iOS can't select text from a keyboard) |
| ✨ AI: fix grammar, rewrite, formal, casual, shorter, longer, add emoji, reply, ask anything | ✅ | ✅ |
| 🌐 Translate into 17 languages | ✅ | ✅ |
| 10 themes + custom colours + your own background photo | ✅ | ✅ |
| Keyboard height, haptics, key sound | ✅ | ✅ |

AI runs on **your own Ollama server** (or any OpenAI-compatible API). Nothing is sent anywhere until you enter a server address.

## Layout

```
android/   Kotlin keyboard (InputMethodService) + settings app
ios/       Swift keyboard extension + SwiftUI settings app (XcodeGen project)
tools/     scripts that rebuild the word lists and emoji data
.github/   CI that builds the Android APK and checks the iOS build
```

## Android

1. Open `android/` in Android Studio (or run `./gradlew assembleDebug`).
2. Install the app and open **OmniKey**.
3. Tap **1. Turn on**, enable OmniKey, then **2. Choose OmniKey**.

Every push builds a debug APK in GitHub Actions → *Build* → artifact **OmniKey-android-debug**.

### GitHub secrets (Settings → Secrets and variables → Actions)

| Secret | What it is |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Signing key (base64 of `omnikey-release.jks`). Same key every build, so updates install over the old app |
| `ANDROID_KEYSTORE_PASSWORD` | Password for the signing key |
| `ANDROID_KEY_ALIAS` | `omnikey` (optional) |
| `GIPHY_API_KEY` | Built-in GIPHY key, so GIFs work without typing it in settings |
| `OLLAMA_URL` | Built-in AI server, e.g. your Ollama address |
| `OLLAMA_API_KEY` | Built-in AI key, if your server needs one (optional) |

Keys typed in the app's settings always win over the built-in ones. Values built into the APK can be read by anyone who has the APK file, so only share the APK with people you trust.

## iPhone

1. On a Mac: `brew install xcodegen`, then `cd ios && xcodegen generate`.
2. Open `OmniKey.xcodeproj`, set your Team on both targets.
3. If you change the bundle ids, also change the App Group `group.com.omnikey.app` in `Shared/SharedSettings.swift` and both `.entitlements` files.
4. Run on your phone, then Settings → General → Keyboard → Keyboards → Add New Keyboard → OmniKey → **Allow Full Access**.

iOS rules to know: keyboards can't insert pictures (GIFs/stickers are copied for you to paste), and AI, GIFs, clipboard history and haptics need Full Access.

## Setting up AI (Ollama)

In OmniKey settings → AI:
- **Server address:** `http://<your-server-ip>:11434`
- **Model:** for example `llama3.1`, `qwen2.5` or `gemma2`
- Tap **Test AI connection**.

Make Ollama listen on the network (`OLLAMA_HOST=0.0.0.0`) and open port 11434 only to networks you trust. For use outside home, put it behind HTTPS (a reverse proxy) or a VPN such as Tailscale.

## GIFs

Get a free API key at developers.giphy.com and paste it in settings → GIFs.

## Word lists

- English: ~123,000 words, Danish: ~90,000 words, ranked by how often they are used.
- Frequencies come from [FrequencyWords](https://github.com/hermitdave/FrequencyWords) by Hermit Dave (OpenSubtitles 2018), licensed [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). English spelling coverage is topped up from the Hunspell en_US dictionary.
- Rebuild with `python3 tools/gen_words.py [path/to/FrequencyWords/content/2018]`.
