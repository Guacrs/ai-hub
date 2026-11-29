# AI Hub

AI Hub is an Android app that asks **one question** to **one** of Grok, Gemini, or Claude and shows only that answer.

It tries the official command-line tools first, through a small relay on your always-on Ubuntu machine (the one at Tailscale `100.80.50.31` in Winkler). Those tools use the consumer subscriptions you already signed in with. If the relay is not set up, or that provider's CLI fails, the app falls back to that **same** provider's website inside a WebView. It does not switch to a different AI.

There are no API keys, ads, or analytics. The app does not ask for or store a provider password. The only secret it stores is the relay bearer token, in encrypted preferences on the phone.

## Set up the relay

The relay is one Python file, `relay/relay.py`. It uses the Python standard library. Ubuntu already has Python 3. You do not need pip or npm for the relay itself. The CLIs have their own installers.

Do this on the Ubuntu machine, as your user, not as root.

### 1. Install the CLIs and sign in once

Checked against public docs on 29 Nov 2026:

- **Claude Code** (`claude`). Install Anthropic's Claude Code so `claude` is on your `PATH`, then run `claude auth login` and finish the browser or device login with your Claude subscription. Headless questions use `claude -p`.
- **Gemini CLI** (`gemini`). Install Google's Gemini CLI (`@google/gemini-cli`) so `gemini` is on your `PATH`. Run `gemini` once and choose **Sign in with Google**, using the Google account that has your Gemini subscription. Headless questions use `gemini -p`. That official flag puts the question in the process argument list for the duration of the call. Claude receives the question on stdin, and Grok reads it from a private temp file. The relay itself does not log the question, the answer, or the token. There is no `gemini auth status` command. The relay treats a cached Google sign-in under `~/.gemini` as signed in, and it does not print the token.
- **Grok Build** (`grok`). This is xAI's official CLI, not a guess. Install it with:

  ```bash
  curl -fsSL https://x.ai/cli/install.sh | bash
  ```

  The binary lands in `~/.grok/bin`. On a machine without a browser, sign in with:

  ```bash
  grok login --device-auth
  ```

  Headless one-shot mode is `grok -p`. The relay uses `--prompt-file` instead, which is the same headless mode, so the question is not in the process list. There is no `grok auth status`. The relay treats `~/.grok/auth.json` as signed in and does not print it. `XAI_API_KEY` is a paid API path. The relay removes it from the CLI's environment so the subscription login is what gets used.

Open a new shell and check:

```bash
claude auth status
gemini --version
grok version
```

### 2. Create a token

```bash
mkdir -p ~/.config/ai-hub
umask 077
openssl rand -hex 24 > ~/.config/ai-hub/relay.token
```

The relay refuses to start if this is missing or shorter than 16 characters. Do not commit the file.

### 3. Start it

From a checkout of this repo:

```bash
export RELAY_BIND=100.80.50.31
export RELAY_PORT=8787
export RELAY_TOKEN_FILE="$HOME/.config/ai-hub/relay.token"
export PATH="$HOME/.grok/bin:$HOME/.local/bin:$PATH"
python3 relay/relay.py
```

`RELAY_BIND` defaults to `127.0.0.1`, which only this machine can reach. Set it to the Tailscale address so the phone can connect. The relay will not bind to `0.0.0.0`.

It listens on `http://100.80.50.31:8787`. Tailscale already encrypts that traffic. The phone allows cleartext HTTP only for Tailscale's `100.64.0.0/10` range (and a hostname that resolves into that range). Any other host must use `https`.

Check from the Ubuntu box:

```bash
curl -sS -H "Authorization: Bearer $(cat ~/.config/ai-hub/relay.token)" \
  http://100.80.50.31:8787/health
```

You should see which CLIs are installed and signed in. The relay does not log the question, the answer, or the token.

To keep it running, use the systemd user service or the pm2 example:

- `relay/ai-hub-relay.service` — copy to `~/.config/systemd/user/`, fix the path to the repo, then `systemctl --user enable --now ai-hub-relay.service`. `loginctl enable-linger "$USER"` keeps it up after logout.
- `relay/ecosystem.config.cjs` — `pm2 start relay/ecosystem.config.cjs` from a login shell, then `pm2 save`. pm2 is optional. The relay does not need it.

A systemd user service has a short `PATH`. The example adds `~/.grok/bin` and `~/.local/bin`. If `which claude` prints somewhere else, add that directory too.

### 4. Point the app at it

In the app, open Settings. Set the relay URL to `http://100.80.50.31:8787` and paste the token. Save, then tap **Test relay**. Each CLI should say ready or not ready, in plain words.

## Use the app

Auto picks from the question:

- research, long writing, summarizing, explaining → Gemini
- coding, debugging, math, structured reasoning → Claude
- news, current events, today, X/Twitter, trending, social → Grok
- a tie, or no match → the default in Settings (Claude unless you change it)

The chip on the answer shows which AI it was, whether Auto picked it, and whether the path was **CLI relay** or **Website**. If that AI is not signed in on either path, the app says so and offers Sign in. It does not quietly ask a different AI.

Each question is a new chat. The previous question is not sent again.

### Website sign-in

Open **Sign in**. Each provider has a status chip. The page below is that provider's real site. Sign in there once. The WebView keeps the cookies. They survive an app restart. There is no password box.

Google often blocks Gemini sign-in inside an app WebView, even with a normal mobile Chrome user agent (the app strips the WebView `wv` marker). If the page says the browser may not be secure, that is Google's block. Use the Gemini CLI on the relay instead.

## Risk, in plain words

The CLI route uses each provider's official tool and your own login. That is the lower-risk path. It can still be against a provider's terms for automated use of a consumer subscription, and they can rate-limit you or restrict the account.

The website backup drives the public sites. That is the fragile, grey-area path. It breaks when a site changes its page. The connectors are small on purpose. See [docs/FIXING_A_CONNECTOR.md](docs/FIXING_A_CONNECTOR.md).

## Build

Java 21, Android SDK 37 (the CI image installs `platforms;android-37.2` and `build-tools;37.0.0`). `minSdk` is 26. `targetSdk` is 35.

```bash
./gradlew testDebugUnitTest
python3 relay/test_relay.py
./gradlew assembleRelease
```

The release APK is minified and signed with the debug key, so it installs without a release keystore:

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

`assembleDebug` writes `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions on `main` runs the relay tests, the unit tests, and uploads both APKs as the artifact **`ai-hub-apk`**. `LaunchSmokeTest` is in the repo for a device or emulator, but it is not part of CI: a GitHub-hosted emulator (API 30) exited before adb could see it. Live CLI logins and the live websites are not exercised in CI. There are no accounts there.
