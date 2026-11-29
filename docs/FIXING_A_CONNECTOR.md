# Fixing a connector

AI Hub has two ways to reach each provider. Fix the one that broke.

## CLI relay

File: `relay/relay.py`, function `build_invocation`.

The relay runs the official CLIs with `subprocess` and `shell=False`. One question is one process, in an empty temp directory, with tools turned off as far as each CLI allows:

- Claude Code: `claude -p` with the prompt on stdin, `--tools ""`, `--permission-mode dontAsk`, `--no-session-persistence`, no MCP, no slash commands.
- Gemini CLI: `gemini -p "<question>"` with `--approval-mode plan` and `--exclude-tools`. Gemini's official flag puts the question in the argument list. The relay does not write it to its log.
- Grok Build: `grok --prompt-file <temp file>` (the headless equivalent of `grok -p`), `--tools ""`, `--sandbox read-only`, and deny rules. A run without `--resume` or `--continue` is a new session.

If a CLI adds or renames a flag, change that provider's list in `build_invocation` and update `relay/test_relay.py`. Run:

```bash
python3 relay/test_relay.py
```

Sign-in checks are in the same file: `claude auth status`, a Google sign-in cache under `~/.gemini`, and `~/.grok/auth.json`. Those checks do not print tokens.

## Website backup

One Kotlin file per site. All of that site's URLs and CSS selectors are in that file:

| Provider | File | Home |
| --- | --- | --- |
| Claude | `app/src/main/java/com/guacrs/aihub/provider/ClaudeConnector.kt` | `https://claude.ai/new` |
| Gemini | `app/src/main/java/com/guacrs/aihub/provider/GeminiConnector.kt` | `https://gemini.google.com/app` |
| Grok | `app/src/main/java/com/guacrs/aihub/provider/GrokConnector.kt` | `https://grok.com/` |

The shared script that types, clicks, and reads is `provider/js/ConnectorScripts.kt`. It tries each selector in order and also looks inside open shadow roots (Gemini's composer needs that). You usually only edit the selector lists.

When a site changes, the app says something like: `Claude's page changed, connector needs a fix (input box not found).`

1. Turn on **Show** by switching off "Hide WebView debug view" in Settings, ask again, and look at the page.
2. In the provider file, update `inputSelectors`, `sendSelectors`, `stopSelectors`, or `answerSelectors`. Put the new selector first and leave the old ones as fallbacks.
3. A new chat URL goes in `newChatUrl`. Every question loads that URL so the site does not keep the previous question.
4. Run `./gradlew testDebugUnitTest`. The tests check that each provider still has several selectors and that a changed page produces the human error instead of hanging.

The reply is finished when the extracted text stops changing and the stop-generating button is gone, or after a timeout. If answers cut off too early, the stop selector is probably matching something that stays on the page. If they never finish, the stop selector is matching a hidden button; `visible()` in the shared script ignores `display: none` and zero-size boxes.
