#!/usr/bin/env python3
"""Unit tests for the AI Hub relay. Stdlib only. No real provider CLIs."""

from __future__ import annotations

import json
import os
import stat
import sys
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from pathlib import Path

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import relay


TOKEN = "test-token-0123456789"
PROMPT = "What is the capital of France? SECRET-PROMPT"


def config(**kwargs) -> relay.Config:
    base = dict(bind="127.0.0.1", port=9, token=TOKEN, timeout=5)
    base.update(kwargs)
    return relay.Config(**base)


class CommandBuildingTests(unittest.TestCase):
    def test_claude_prompt_is_stdin_not_argv(self):
        invocation = relay.build_invocation("claude", "claude", PROMPT, "/tmp/aihub-work")
        self.assertIsInstance(invocation.argv, list)
        self.assertNotIn(PROMPT, invocation.argv)
        self.assertEqual(invocation.stdin, PROMPT.encode("utf-8"))
        self.assertIn("-p", invocation.argv)
        self.assertIn("--no-session-persistence", invocation.argv)
        self.assertIn("--permission-mode", invocation.argv)
        self.assertEqual(invocation.argv[invocation.argv.index("--permission-mode") + 1], "dontAsk")
        tools_at = invocation.argv.index("--tools")
        self.assertEqual(invocation.argv[tools_at + 1], "")
        self.assertIn("--strict-mcp-config", invocation.argv)
        self.assertIn("--disable-slash-commands", invocation.argv)
        self.assertNotIn("--resume", invocation.argv)
        self.assertNotIn("--continue", invocation.argv)
        self.assertNotIn("--dangerously-skip-permissions", invocation.argv)

    def test_gemini_is_plan_mode_without_yolo(self):
        invocation = relay.build_invocation("gemini", "gemini", PROMPT, "/tmp/aihub-work")
        self.assertEqual(invocation.argv[0], "gemini")
        self.assertIn("--approval-mode", invocation.argv)
        self.assertEqual(invocation.argv[invocation.argv.index("--approval-mode") + 1], "plan")
        self.assertIn("--exclude-tools", invocation.argv)
        excluded = invocation.argv[invocation.argv.index("--exclude-tools") + 1]
        self.assertIn("run_shell_command", excluded)
        self.assertIn("write_file", excluded)
        self.assertNotIn("--yolo", invocation.argv)
        self.assertNotIn("yolo", invocation.argv)
        self.assertEqual(invocation.argv[invocation.argv.index("-p") + 1], PROMPT)
        self.assertEqual(invocation.extra_env.get("GEMINI_CLI_TRUST_WORKSPACE"), "true")

    def test_grok_prompt_is_file_and_tools_are_off(self):
        invocation = relay.build_invocation("grok", "grok", PROMPT, "/tmp/aihub-work")
        self.assertNotIn(PROMPT, invocation.argv)
        self.assertEqual(invocation.files.get("prompt.txt"), PROMPT)
        self.assertIn("--prompt-file", invocation.argv)
        self.assertIn("--sandbox", invocation.argv)
        self.assertEqual(invocation.argv[invocation.argv.index("--sandbox") + 1], "read-only")
        self.assertEqual(invocation.argv[invocation.argv.index("--tools") + 1], "")
        self.assertNotIn("--resume", invocation.argv)
        self.assertNotIn("--continue", invocation.argv)
        self.assertNotIn("--always-approve", invocation.argv)
        self.assertEqual(invocation.extra_env.get("GROK_WRITE_FILE"), "0")
        self.assertEqual(invocation.extra_env.get("GROK_SUBAGENTS"), "0")

    def test_child_env_strips_api_keys(self):
        base = {"PATH": "/usr/bin", "HOME": "/home/user", "XAI_API_KEY": "xai-secret", "GEMINI_API_KEY": "gem-secret"}
        child = relay.child_env(base, {"GROK_MEMORY": "0"})
        self.assertNotIn("XAI_API_KEY", child)
        self.assertNotIn("GEMINI_API_KEY", child)
        self.assertEqual(child["HOME"], "/home/user")
        self.assertEqual(child["GROK_MEMORY"], "0")
        self.assertNotIn("xai-secret", repr(child))


class ConfigTests(unittest.TestCase):
    def test_missing_token_refuses_start(self):
        with self.assertRaises(SystemExit):
            relay.load_config({})

    def test_short_token_refuses_start(self):
        with self.assertRaises(SystemExit):
            relay.load_config({"RELAY_TOKEN": "short"})

    def test_all_interfaces_refused(self):
        with self.assertRaises(SystemExit):
            relay.load_config({"RELAY_TOKEN": TOKEN, "RELAY_BIND": "0.0.0.0"})

    def test_token_file_and_default_bind(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "token"
            path.write_text(TOKEN + "\n", encoding="utf-8")
            loaded = relay.load_config({"RELAY_TOKEN_FILE": str(path)})
        self.assertEqual(loaded.token, TOKEN)
        self.assertEqual(loaded.bind, "127.0.0.1")
        self.assertEqual(loaded.port, 8787)


class DispatchTests(unittest.TestCase):
    def setUp(self):
        self.logs = []
        self.env = {"PATH": "/usr/bin", "HOME": "/home/user"}
        self.cfg = config()

    def dispatch(self, method, path, headers=None, body=b"", runner=None):
        return relay.dispatch(
            self.cfg,
            method,
            path,
            headers or {},
            body,
            self.env,
            self.logs.append,
            runner or (lambda *args: relay.CliResult(True, "ok")),
        )

    def test_missing_and_wrong_token(self):
        status, payload = self.dispatch("GET", "/health")
        self.assertEqual(status, 401)
        self.assertIn("token", payload["error"].lower())
        status, _ = self.dispatch(
            "GET",
            "/health",
            {"Authorization": "Bearer wrong-token-0123456789"},
        )
        self.assertEqual(status, 401)
        self.assertNotIn(TOKEN, "\n".join(self.logs))

    def test_health_shape_without_running_models(self):
        status, payload = self.dispatch(
            "GET",
            "/health",
            {"Authorization": f"Bearer {TOKEN}"},
        )
        self.assertEqual(status, 200)
        self.assertTrue(payload["ok"])
        for name in ("claude", "gemini", "grok"):
            self.assertIn(name, payload["providers"])
            self.assertIn("installed", payload["providers"][name])
            self.assertIn("signedIn", payload["providers"][name])
            self.assertIn("detail", payload["providers"][name])

    def test_ask_validation(self):
        headers = {"Authorization": f"Bearer {TOKEN}"}
        status, payload = self.dispatch("POST", "/ask", headers, b"not-json")
        self.assertEqual(status, 400)
        status, payload = self.dispatch(
            "POST",
            "/ask",
            headers,
            json.dumps({"provider": "gpt", "prompt": "hi"}).encode(),
        )
        self.assertEqual(status, 400)
        status, payload = self.dispatch(
            "POST",
            "/ask",
            headers,
            json.dumps({"provider": "claude", "prompt": "  "}).encode(),
        )
        self.assertEqual(status, 400)
        self.assertNotIn(PROMPT, "\n".join(self.logs))

    def test_ask_uses_runner_and_does_not_log_prompt_or_token(self):
        seen = {}

        def runner(provider, prompt, cfg, env):
            seen["provider"] = provider
            seen["prompt"] = prompt
            return relay.CliResult(True, "Paris")

        status, payload = self.dispatch(
            "POST",
            "/ask",
            {"Authorization": f"Bearer {TOKEN}"},
            json.dumps({"provider": "claude", "prompt": PROMPT}).encode(),
            runner,
        )
        self.assertEqual(status, 200)
        self.assertEqual(payload["answer"], "Paris")
        self.assertEqual(payload["via"], "cli")
        self.assertEqual(seen["prompt"], PROMPT)
        logged = "\n".join(self.logs)
        self.assertNotIn(PROMPT, logged)
        self.assertNotIn(TOKEN, logged)
        self.assertNotIn("Paris", logged)

    def test_runner_error_is_returned_without_the_prompt(self):
        def runner(provider, prompt, cfg, env):
            return relay.CliResult(False, "", f"{provider} CLI failed")

        status, payload = self.dispatch(
            "POST",
            "/ask",
            {"Authorization": f"Bearer {TOKEN}"},
            json.dumps({"provider": "grok", "prompt": PROMPT}).encode(),
            runner,
        )
        self.assertEqual(status, 502)
        self.assertNotIn(PROMPT, payload["error"])
        self.assertNotIn(PROMPT, "\n".join(self.logs))


class SignInProbeTests(unittest.TestCase):
    def test_grok_and_gemini_files_do_not_leak_into_detail(self):
        secret = "super-secret-access-token-value"
        with tempfile.TemporaryDirectory() as tmp:
            grok = Path(tmp) / ".grok"
            grok.mkdir()
            (grok / "auth.json").write_text(json.dumps({"access_token": secret}), encoding="utf-8")
            gemini = Path(tmp) / ".gemini"
            gemini.mkdir()
            (gemini / "oauth_creds.json").write_text(
                json.dumps({"access_token": secret}),
                encoding="utf-8",
            )
            signed, detail = relay.grok_signed_in(tmp)
            self.assertTrue(signed)
            self.assertNotIn(secret, detail)
            signed, detail = relay.gemini_signed_in(tmp)
            self.assertTrue(signed)
            self.assertNotIn(secret, detail)

    def test_missing_sign_in_is_false(self):
        with tempfile.TemporaryDirectory() as tmp:
            signed, detail = relay.grok_signed_in(tmp)
            self.assertFalse(signed)
            self.assertIn("grok login", detail)
            signed, _ = relay.gemini_signed_in(tmp)
            self.assertFalse(signed)


class LoopbackTests(unittest.TestCase):
    def test_server_runs_stub_clis_without_a_shell(self):
        with tempfile.TemporaryDirectory() as tmp:
            bin_dir = Path(tmp) / "bin"
            bin_dir.mkdir()
            argv_log = Path(tmp) / "argv.txt"
            self._write_stub(bin_dir / "claude", "claude", argv_log)
            self._write_stub(bin_dir / "gemini", "gemini", argv_log)
            self._write_stub(bin_dir / "grok", "grok", argv_log)
            home = Path(tmp) / "home"
            (home / ".grok").mkdir(parents=True)
            (home / ".grok" / "auth.json").write_text('{"access_token":"hidden"}', encoding="utf-8")
            (home / ".gemini").mkdir()
            (home / ".gemini" / "oauth_creds.json").write_text(
                '{"access_token":"hidden"}',
                encoding="utf-8",
            )
            env = {
                "PATH": f"{bin_dir}:/usr/bin:/bin",
                "HOME": str(home),
                "AIHUB_ARGV_LOG": str(argv_log),
                "XAI_API_KEY": "should-not-be-seen",
            }
            cfg = config(
                port=0,
                claude_bin=str(bin_dir / "claude"),
                gemini_bin=str(bin_dir / "gemini"),
                grok_bin=str(bin_dir / "grok"),
            )
            logs = []
            server = relay.make_server(cfg, env=env, log=logs.append)
            port = server.server_address[1]
            thread = threading.Thread(target=server.serve_forever, daemon=True)
            thread.start()
            try:
                health = self._request(port, "GET", "/health")
                self.assertEqual(health.status, 200)
                body = json.loads(health.read().decode())
                self.assertTrue(body["providers"]["claude"]["signedIn"])
                self.assertTrue(body["providers"]["grok"]["signedIn"])
                self.assertTrue(body["providers"]["gemini"]["signedIn"])
                self.assertNotIn("hidden", json.dumps(body))

                for provider in ("claude", "gemini", "grok"):
                    argv_log.write_text("", encoding="utf-8")
                    response = self._request(
                        port,
                        "POST",
                        "/ask",
                        json.dumps({"provider": provider, "prompt": PROMPT}).encode(),
                    )
                    self.assertEqual(response.status, 200, response.read() if False else "")
                    payload = json.loads(response.read().decode())
                    self.assertEqual(payload["answer"], f"stub-answer:{provider}")
                    recorded = argv_log.read_text(encoding="utf-8")
                    if provider != "gemini":
                        self.assertNotIn(PROMPT, recorded)
                    else:
                        self.assertIn(PROMPT, recorded)
                    self.assertNotIn("should-not-be-seen", recorded)
                logged = "\n".join(logs)
                self.assertNotIn(PROMPT, logged)
                self.assertNotIn(TOKEN, logged)
                self.assertNotIn("stub-answer", logged)
            finally:
                server.shutdown()
                server.server_close()

    def _request(self, port, method, path, body=None):
        req = urllib.request.Request(
            f"http://127.0.0.1:{port}{path}",
            data=body,
            method=method,
            headers={
                "Authorization": f"Bearer {TOKEN}",
                "Content-Type": "application/json",
            },
        )
        try:
            return urllib.request.urlopen(req, timeout=10)
        except urllib.error.HTTPError as exc:
            return exc

    def _write_stub(self, path: Path, kind: str, argv_log: Path) -> None:
        path.write_text(
            f"""#!/usr/bin/env python3
import os, pathlib, sys
log = pathlib.Path(os.environ["AIHUB_ARGV_LOG"])
log.write_text("\\n".join(sys.argv), encoding="utf-8")
if {kind!r} == "claude" and sys.argv[1:3] == ["auth", "status"]:
    sys.exit(0)
if {kind!r} == "grok" and "--prompt-file" in sys.argv:
    prompt_path = sys.argv[sys.argv.index("--prompt-file") + 1]
    text = pathlib.Path(prompt_path).read_text(encoding="utf-8")
    if "SECRET-PROMPT" not in text:
        sys.stderr.write("missing prompt file")
        sys.exit(2)
if os.environ.get("XAI_API_KEY") or os.environ.get("GEMINI_API_KEY"):
    sys.stderr.write("api key leaked")
    sys.exit(3)
sys.stdout.write("stub-answer:{kind}")
""",
            encoding="utf-8",
        )
        path.chmod(path.stat().st_mode | stat.S_IEXEC)


if __name__ == "__main__":
    unittest.main()
