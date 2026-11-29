#!/usr/bin/env python3
"""AI Hub relay: one question, one official CLI, on the machine that is signed in.

Stdlib only. No pip packages.

Checked against public docs on 2026-11-29:
- Claude Code: `claude -p` reads the prompt on stdin. Flags below disable tools,
  MCP, slash commands, and session files. `claude auth status` checks login.
- Gemini CLI: `gemini -p` is the official non-interactive form. The prompt is
  the flag's argument (Gemini's CLI requires that). Plan mode plus excluded
  tools keep it from running shell or file writes. There is no auth-status
  command; a cached Google sign-in lives under ~/.gemini.
- Grok Build (`grok` from https://x.ai/cli/install.sh): headless one-shot is
  `grok -p` or `--prompt-file`. This relay uses `--prompt-file` so the question
  is not in the process list. A run without --resume/--continue is a new
  session. There is no auth-status command; ~/.grok/auth.json means signed in.
  XAI_API_KEY is an API-key path and is removed from the child environment.

The relay never writes the prompt, the answer, or the bearer token to its log.
"""

from __future__ import annotations

import hmac
import json
import os
import shutil
import signal
import subprocess
import sys
import tempfile
import time
from dataclasses import dataclass, field
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Callable
from urllib.parse import urlparse

PROVIDERS = ("claude", "gemini", "grok")
MIN_TOKEN_LENGTH = 16
MAX_BODY_BYTES = 256 * 1024
MAX_ANSWER_CHARS = 1_000_000
DEFAULT_TIMEOUT = 180
REJECTED_BINDS = {"0.0.0.0", "::", "[::]", ""}

API_KEY_ENV = (
    "XAI_API_KEY",
    "GEMINI_API_KEY",
    "GOOGLE_API_KEY",
    "GOOGLE_GENAI_API_KEY",
    "ANTHROPIC_API_KEY",
    "ANTHROPIC_AUTH_TOKEN",
    "CLAUDE_API_KEY",
)

GEMINI_EXCLUDED_TOOLS = ",".join(
    (
        "run_shell_command",
        "write_file",
        "replace",
        "web_fetch",
        "google_web_search",
        "save_memory",
        "activate_skill",
    )
)


@dataclass(frozen=True)
class Config:
    bind: str
    port: int
    token: str
    timeout: int
    claude_bin: str = "claude"
    gemini_bin: str = "gemini"
    grok_bin: str = "grok"

    def binary(self, provider: str) -> str:
        return {"claude": self.claude_bin, "gemini": self.gemini_bin, "grok": self.grok_bin}[provider]


@dataclass
class Invocation:
    argv: list[str]
    stdin: bytes | None
    files: dict[str, str] = field(default_factory=dict)
    extra_env: dict[str, str] = field(default_factory=dict)


@dataclass
class CliResult:
    ok: bool
    text: str
    error: str = ""


LogFn = Callable[[str], None]


def load_config(env: dict[str, str]) -> Config:
    token = env.get("RELAY_TOKEN", "").strip()
    token_file = env.get("RELAY_TOKEN_FILE", "").strip()
    if token_file:
        token = Path(token_file).read_text(encoding="utf-8").strip()
    if len(token) < MIN_TOKEN_LENGTH:
        raise SystemExit(
            "RELAY_TOKEN is missing or shorter than 16 characters. Refusing to start."
        )
    bind = env.get("RELAY_BIND", "127.0.0.1").strip()
    if bind in REJECTED_BINDS:
        raise SystemExit(
            "RELAY_BIND cannot be 0.0.0.0. Bind to the Tailscale IP or 127.0.0.1."
        )
    port = int(env.get("RELAY_PORT", "8787"))
    timeout = int(env.get("RELAY_TIMEOUT", str(DEFAULT_TIMEOUT)))
    if port < 1 or port > 65535:
        raise SystemExit("RELAY_PORT is not a valid port.")
    if timeout < 5:
        raise SystemExit("RELAY_TIMEOUT must be at least 5 seconds.")
    return Config(
        bind=bind,
        port=port,
        token=token,
        timeout=timeout,
        claude_bin=env.get("CLAUDE_BIN", "claude"),
        gemini_bin=env.get("GEMINI_BIN", "gemini"),
        grok_bin=env.get("GROK_BIN", "grok"),
    )


def build_invocation(provider: str, binary: str, prompt: str, workdir: str) -> Invocation:
    """Build a no-shell argv. The prompt is never logged by the caller.

    Claude: prompt on stdin. Grok: prompt in a 0600 file passed to --prompt-file.
    Gemini: official `-p` takes the prompt as an argument, so it is in argv for
    the duration of the process and nowhere else.
    """
    if provider == "claude":
        mcp = str(Path(workdir) / "mcp.json")
        return Invocation(
            argv=[
                binary,
                "-p",
                "--output-format",
                "text",
                "--tools",
                "",
                "--permission-mode",
                "dontAsk",
                "--no-session-persistence",
                "--strict-mcp-config",
                "--mcp-config",
                mcp,
                "--disable-slash-commands",
                "--setting-sources",
                "",
            ],
            stdin=prompt.encode("utf-8"),
            files={"mcp.json": '{"mcpServers":{}}\n'},
        )
    if provider == "gemini":
        return Invocation(
            argv=[
                binary,
                "--skip-trust",
                "--approval-mode",
                "plan",
                "--exclude-tools",
                GEMINI_EXCLUDED_TOOLS,
                "-p",
                prompt,
            ],
            stdin=None,
            extra_env={"GEMINI_CLI_TRUST_WORKSPACE": "true"},
        )
    if provider == "grok":
        return Invocation(
            argv=[
                binary,
                "--prompt-file",
                str(Path(workdir) / "prompt.txt"),
                "--output-format",
                "plain",
                "--tools",
                "",
                "--sandbox",
                "read-only",
                "--deny",
                "Bash",
                "--deny",
                "Edit",
                "--deny",
                "Write",
                "--deny",
                "WebFetch",
                "--deny",
                "WebSearch",
                "--deny",
                "MCPTool",
            ],
            stdin=None,
            files={"prompt.txt": prompt},
            extra_env={
                "GROK_SANDBOX": "read-only",
                "GROK_WRITE_FILE": "0",
                "GROK_WEB_FETCH": "0",
                "GROK_SUBAGENTS": "0",
                "GROK_MEMORY": "0",
            },
        )
    raise ValueError(f"unknown provider {provider}")


def child_env(base: dict[str, str], extra: dict[str, str]) -> dict[str, str]:
    env = dict(base)
    for key in API_KEY_ENV:
        env.pop(key, None)
    env.update(extra)
    return env


def redact(text: str, secrets: list[str]) -> str:
    out = text or ""
    for secret in secrets:
        if secret:
            out = out.replace(secret, "[redacted]")
    return out[:500]


def binary_installed(binary: str, env: dict[str, str]) -> bool:
    if os.path.isabs(binary):
        return os.path.isfile(binary) and os.access(binary, os.X_OK)
    return shutil.which(binary, path=env.get("PATH")) is not None


def _read_json(path: Path) -> dict:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return {}
    return data if isinstance(data, dict) else {}


def claude_signed_in(binary: str, env: dict[str, str]) -> tuple[bool, str]:
    try:
        proc = subprocess.run(
            [binary, "auth", "status"],
            capture_output=True,
            timeout=20,
            env=env,
            shell=False,
            check=False,
        )
    except (OSError, subprocess.TimeoutExpired):
        return False, "Installed. Could not run claude auth status."
    if proc.returncode == 0:
        return True, "Installed and signed in."
    return False, "Installed. Not signed in. Run: claude auth login"


def gemini_signed_in(home: str) -> tuple[bool, str]:
    base = Path(home) / ".gemini"
    oauth = _read_json(base / "oauth_creds.json")
    if oauth.get("access_token"):
        return True, "Installed. Google sign-in cache found."
    accounts = _read_json(base / "google_accounts.json")
    if accounts.get("active"):
        return True, "Installed. Google account cache found."
    return False, "Installed. No Google sign-in cache. Run gemini and choose Sign in with Google."


def grok_signed_in(home: str) -> tuple[bool, str]:
    path = Path(home) / ".grok" / "auth.json"
    if not path.is_file() or path.stat().st_size == 0:
        return False, "Installed. Not signed in. On this machine run: grok login --device-auth"
    data = _read_json(path)
    if not data:
        return False, "Installed. Sign-in file could not be read."
    return True, "Installed. Sign-in file is present."


def provider_status(provider: str, config: Config, env: dict[str, str]) -> dict:
    binary = config.binary(provider)
    if not binary_installed(binary, env):
        return {
            "installed": False,
            "signedIn": False,
            "detail": f"{binary} is not on PATH.",
        }
    home = env.get("HOME", "")
    if provider == "claude":
        signed, detail = claude_signed_in(binary, env)
    elif provider == "gemini":
        signed, detail = gemini_signed_in(home)
    else:
        signed, detail = grok_signed_in(home)
    return {"installed": True, "signedIn": signed, "detail": detail}


def health_body(config: Config, env: dict[str, str]) -> dict:
    return {
        "ok": True,
        "providers": {name: provider_status(name, config, env) for name in PROVIDERS},
    }


def _write_files(workdir: str, files: dict[str, str]) -> None:
    for name, contents in files.items():
        path = Path(workdir) / name
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "w", encoding="utf-8") as handle:
            handle.write(contents)


def run_cli(provider: str, prompt: str, config: Config, env: dict[str, str]) -> CliResult:
    binary = config.binary(provider)
    if not binary_installed(binary, env):
        return CliResult(False, "", f"{provider} CLI is not installed on the relay machine.")
    work = tempfile.TemporaryDirectory(prefix="aihub-")
    try:
        invocation = build_invocation(provider, binary, prompt, work.name)
        _write_files(work.name, invocation.files)
        child = child_env(env, invocation.extra_env)
        proc = subprocess.Popen(
            invocation.argv,
            stdin=subprocess.PIPE if invocation.stdin is not None else subprocess.DEVNULL,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            cwd=work.name,
            env=child,
            shell=False,
            start_new_session=True,
        )
        try:
            out, err = proc.communicate(invocation.stdin, timeout=config.timeout)
        except subprocess.TimeoutExpired:
            os.killpg(proc.pid, signal.SIGKILL)
            proc.communicate()
            return CliResult(
                False,
                "",
                f"{provider} CLI timed out after {config.timeout} seconds.",
            )
        stdout = out.decode("utf-8", errors="replace").strip()
        stderr = err.decode("utf-8", errors="replace").strip()
        safe_err = redact(stderr, [config.token, prompt])
        if proc.returncode != 0:
            message = f"{provider} CLI failed (exit {proc.returncode})."
            if safe_err:
                message = f"{message} {safe_err}"
            return CliResult(False, "", message)
        if not stdout:
            message = f"{provider} CLI returned an empty answer."
            if safe_err:
                message = f"{message} {safe_err}"
            return CliResult(False, "", message)
        if len(stdout) > MAX_ANSWER_CHARS:
            stdout = stdout[:MAX_ANSWER_CHARS] + "\n\n(Answer truncated by the relay.)"
        return CliResult(True, stdout, "")
    finally:
        work.cleanup()


def authorized(header_value: str | None, token: str) -> bool:
    if not header_value or not header_value.startswith("Bearer "):
        return False
    presented = header_value[7:].strip().encode("utf-8")
    expected = token.encode("utf-8")
    if len(presented) != len(expected):
        return False
    return hmac.compare_digest(presented, expected)


def _header(headers: dict[str, str], name: str) -> str | None:
    for key, value in headers.items():
        if key.lower() == name.lower():
            return value
    return None


def dispatch(
    config: Config,
    method: str,
    path: str,
    headers: dict[str, str],
    body: bytes,
    env: dict[str, str],
    log: LogFn,
    runner: Callable[[str, str, Config, dict[str, str]], CliResult] = run_cli,
) -> tuple[int, dict]:
    started = time.monotonic()
    parsed = urlparse(path)
    route = parsed.path
    provider_for_log = "-"

    def finish(status: int, payload: dict) -> tuple[int, dict]:
        elapsed = int((time.monotonic() - started) * 1000)
        log(
            f"ai-hub-relay {method} {route} status={status} "
            f"provider={provider_for_log} ms={elapsed}"
        )
        return status, payload

    if not authorized(_header(headers, "Authorization"), config.token):
        return finish(401, {"error": "The relay token was missing or wrong."})

    if method == "GET" and route == "/health":
        return finish(200, health_body(config, env))

    if method == "POST" and route == "/ask":
        if len(body) > MAX_BODY_BYTES:
            return finish(413, {"error": "That question is too large for the relay."})
        try:
            payload = json.loads(body.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError):
            return finish(400, {"error": "The relay expected a JSON body."})
        if not isinstance(payload, dict):
            return finish(400, {"error": "The relay expected a JSON object."})
        provider = payload.get("provider")
        prompt = payload.get("prompt")
        provider_for_log = provider if isinstance(provider, str) else "-"
        if provider not in PROVIDERS:
            return finish(400, {"error": "Provider must be grok, gemini, or claude."})
        if not isinstance(prompt, str) or not prompt.strip():
            return finish(400, {"error": "The question was empty."})
        result = runner(provider, prompt, config, env)
        if not result.ok:
            return finish(502, {"error": result.error or f"{provider} CLI failed."})
        return finish(
            200,
            {"answer": result.text, "provider": provider, "via": "cli"},
        )

    if method not in ("GET", "POST"):
        return finish(405, {"error": "That method is not supported."})
    return finish(404, {"error": "That path is not on the relay."})


class RelayHandler(BaseHTTPRequestHandler):
    config: Config
    env: dict[str, str]
    log_fn: LogFn
    runner: Callable[[str, str, Config, dict[str, str]], CliResult]

    def log_message(self, fmt: str, *args) -> None:
        return

    def _read_body(self) -> bytes:
        length = int(self.headers.get("Content-Length", "0") or "0")
        if length < 0 or length > MAX_BODY_BYTES:
            return b""
        return self.rfile.read(length) if length else b""

    def _serve(self) -> None:
        headers = {key: value for key, value in self.headers.items()}
        body = self._read_body() if self.command == "POST" else b""
        status, payload = dispatch(
            self.config,
            self.command,
            self.path,
            headers,
            body,
            self.env,
            self.log_fn,
            self.runner,
        )
        raw = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(raw)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(raw)

    def do_GET(self) -> None:
        self._serve()

    def do_POST(self) -> None:
        self._serve()

    def do_PUT(self) -> None:
        self._serve()


def make_server(config: Config, env: dict[str, str] | None = None, log: LogFn | None = None, runner=run_cli):
    handler = type(
        "BoundRelayHandler",
        (RelayHandler,),
        {
            "config": config,
            "env": env if env is not None else os.environ.copy(),
            "log_fn": staticmethod(log or (lambda line: sys.stderr.write(line + "\n"))),
            "runner": staticmethod(runner),
        },
    )
    server = ThreadingHTTPServer((config.bind, config.port), handler)
    server.daemon_threads = True
    return server


def main() -> None:
    config = load_config(os.environ)
    server = make_server(config)
    sys.stderr.write(f"ai-hub-relay listening on {config.bind}:{config.port}\n")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        server.server_close()


if __name__ == "__main__":
    main()
