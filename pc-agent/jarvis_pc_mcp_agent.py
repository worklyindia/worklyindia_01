#!/usr/bin/env python3
"""Workly JARVIS trusted PC MCP agent (Python standard library only).

Exposes a deliberately small MCP Streamable-HTTP surface. It does not provide
remote shell, arbitrary file access, arbitrary command execution, or desktop
streaming. Bind to loopback behind a trusted HTTPS reverse proxy, or use a
certificate trusted by the Android device.
"""
from __future__ import annotations

import argparse
import json
import os
import platform
import secrets
import ssl
import subprocess
import threading
import time
import urllib.parse
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

PROTOCOL_VERSION = "2025-03-26"
MAX_BODY = 64 * 1024
MAX_TEXT = 8_000


def text_result(value: Any, is_error: bool = False) -> dict[str, Any]:
    raw = json.dumps(value, ensure_ascii=False, separators=(",", ":"))
    return {"content": [{"type": "text", "text": raw[:MAX_TEXT]}], "isError": is_error}


class Agent:
    def __init__(self, config: dict[str, Any]):
        self.config = config
        self.sessions: dict[str, float] = {}
        self.lock = threading.Lock()
        self.apps = config.get("apps", {})
        if not isinstance(self.apps, dict) or len(self.apps) > 50:
            raise ValueError("config.apps must be an object with at most 50 entries")
        for name, argv in self.apps.items():
            if not isinstance(name, str) or not name or len(name) > 64:
                raise ValueError("Invalid configured app name")
            if not isinstance(argv, list) or not argv or len(argv) > 16:
                raise ValueError(f"App {name!r} must map to a non-empty argv array")
            if not all(isinstance(part, str) and part and len(part) <= 512 for part in argv):
                raise ValueError(f"App {name!r} has invalid argv")
            if any(part in {"sh", "bash", "cmd", "powershell", "pwsh"} for part in argv[:1]):
                raise ValueError("Shell launchers are not accepted in app mappings")

    @staticmethod
    def tools() -> list[dict[str, Any]]:
        obj = {"type": "object", "properties": {}, "additionalProperties": False}
        return [
            {"name": "pc.get_status", "description": "Read OS, host, uptime and PC agent health.",
             "inputSchema": obj, "annotations": {"readOnlyHint": True}},
            {"name": "pc.list_processes", "description": "List a bounded set of process names and PIDs. Avoid exposing command-line arguments.",
             "inputSchema": {"type": "object", "properties": {"limit": {"type": "integer", "minimum": 1, "maximum": 40}}, "additionalProperties": False},
             "annotations": {"readOnlyHint": True}},
            {"name": "pc.open_url", "description": "Open one http(s) URL in the default browser.",
             "inputSchema": {"type": "object", "properties": {"url": {"type": "string", "minLength": 8, "maxLength": 2048}}, "required": ["url"], "additionalProperties": False},
             "annotations": {"readOnlyHint": False, "destructiveHint": False, "idempotentHint": False}},
            {"name": "pc.open_app", "description": "Launch an administrator-configured application by its exact configured name; no arbitrary command arguments.",
             "inputSchema": {"type": "object", "properties": {"app": {"type": "string", "minLength": 1, "maxLength": 64}}, "required": ["app"], "additionalProperties": False},
             "annotations": {"readOnlyHint": False, "destructiveHint": False, "idempotentHint": False}},
            {"name": "pc.lock_screen", "description": "Lock the current PC session.",
             "inputSchema": obj, "annotations": {"readOnlyHint": False, "destructiveHint": False, "idempotentHint": True}},
        ]

    def call(self, name: str, args: dict[str, Any]) -> dict[str, Any]:
        if name == "pc.get_status":
            return text_result({"ok": True, "os": platform.platform(), "hostname": platform.node(),
                                "python": platform.python_version(), "agent": "workly-jarvis-pc/1.0",
                                "uptime_seconds": int(time.monotonic())})
        if name == "pc.list_processes":
            limit = args.get("limit", 20)
            if not isinstance(limit, int) or isinstance(limit, bool) or not 1 <= limit <= 40:
                return text_result("limit must be 1..40", True)
            try:
                if os.name == "nt":
                    output = subprocess.run(["tasklist", "/FO", "CSV", "/NH"], capture_output=True,
                                             text=True, timeout=5, check=True).stdout.splitlines()
                    rows = [{"process": line.split('","', 1)[0].lstrip('"'),
                             "pid": line.split('","')[1] if '","' in line else ""} for line in output[:limit]]
                elif Path("/proc").is_dir():
                    rows = []
                    for item in Path("/proc").iterdir():
                        if item.name.isdigit():
                            try:
                                rows.append({"pid": int(item.name), "process": (item / "comm").read_text().strip()[:128]})
                            except (OSError, ValueError):
                                pass
                            if len(rows) >= limit:
                                break
                else:
                    output = subprocess.run(["ps", "-axo", "pid=,comm="], capture_output=True,
                                             text=True, timeout=5, check=True).stdout.splitlines()
                    rows = [{"pid": line.strip().split(None, 1)[0],
                             "process": line.strip().split(None, 1)[1][:128] if len(line.strip().split(None, 1)) > 1 else ""}
                            for line in output[:limit]]
                return text_result({"processes": rows[:limit]})
            except (OSError, subprocess.SubprocessError) as exc:
                return text_result(f"Process listing unavailable: {type(exc).__name__}", True)
        if name == "pc.open_url":
            value = args.get("url")
            parsed = urllib.parse.urlparse(value if isinstance(value, str) else "")
            if parsed.scheme not in {"http", "https"} or not parsed.netloc or parsed.username or parsed.password:
                return text_result("Only credential-free http(s) URLs are allowed.", True)
            try:
                opened = webbrowser.open(value, new=2, autoraise=False)
                return text_result({"accepted": bool(opened), "host": parsed.hostname})
            except Exception as exc:
                return text_result(f"Browser launch failed: {type(exc).__name__}", True)
        if name == "pc.open_app":
            app = args.get("app")
            argv = self.apps.get(app) if isinstance(app, str) else None
            if not argv:
                return text_result("App is not in the PC administrator's configured allow-list.", True)
            try:
                subprocess.Popen(argv, shell=False, stdin=subprocess.DEVNULL,
                                 stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                                 close_fds=(os.name != "nt"))
                return text_result({"accepted": True, "app": app})
            except OSError as exc:
                return text_result(f"Could not launch configured app: {type(exc).__name__}", True)
        if name == "pc.lock_screen":
            try:
                if os.name == "nt":
                    import ctypes
                    if not ctypes.windll.user32.LockWorkStation():
                        raise OSError("LockWorkStation failed")
                elif platform.system() == "Darwin":
                    subprocess.run(["/System/Library/CoreServices/Menu Extras/User.menu/Contents/Resources/CGSession", "-suspend"],
                                   timeout=5, check=True, shell=False)
                else:
                    subprocess.run(["loginctl", "lock-session"], timeout=5, check=True, shell=False)
                return text_result({"accepted": True, "action": "lock_screen"})
            except (OSError, subprocess.SubprocessError) as exc:
                return text_result(f"Lock request failed: {type(exc).__name__}", True)
        return text_result("Unknown tool.", True)


class Handler(BaseHTTPRequestHandler):
    server_version = "WorklyJarvisPC/1.0"

    def log_message(self, fmt: str, *args: Any) -> None:
        # Do not log bearer tokens, request bodies, URLs or tool arguments.
        print(f"[{self.log_date_time_string()}] {self.client_address[0]} {fmt % args}")

    def _send(self, status: int, payload: dict[str, Any] | None, session: str | None = None) -> None:
        body = b"" if payload is None else json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Mcp-Protocol-Version", PROTOCOL_VERSION)
        if session:
            self.send_header("Mcp-Session-Id", session)
        if payload is not None:
            self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if body:
            self.wfile.write(body)

    def do_GET(self) -> None:
        self._send(405, {"error": "POST MCP requests only"})

    def do_POST(self) -> None:
        expected = self.server.bearer_token  # type: ignore[attr-defined]
        auth = self.headers.get("Authorization", "")
        supplied = auth[7:] if auth.startswith("Bearer ") else ""
        if not secrets.compare_digest(supplied, expected):
            self._send(401, {"error": "Unauthorized"})
            return
        if self.path != "/mcp":
            self._send(404, {"error": "Not found"})
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length <= 0 or length > MAX_BODY:
                self._send(413, {"error": "Request body size invalid"})
                return
            request = json.loads(self.rfile.read(length))
            if not isinstance(request, dict) or request.get("jsonrpc") != "2.0":
                raise ValueError("Invalid JSON-RPC request")
            method, params = request.get("method"), request.get("params") or {}
            request_id = request.get("id")
            agent: Agent = self.server.agent  # type: ignore[attr-defined]
            if method == "notifications/initialized" or method == "notifications/cancelled":
                self._send(202, None)
                return
            if method == "initialize":
                session = secrets.token_urlsafe(24)
                with agent.lock:
                    now = time.monotonic()
                    agent.sessions = {key: created for key, created in agent.sessions.items()
                                      if now - created < 1800}
                    if len(agent.sessions) >= 64:
                        oldest = min(agent.sessions, key=agent.sessions.get)
                        agent.sessions.pop(oldest, None)
                    agent.sessions[session] = now
                self._send(200, {"jsonrpc": "2.0", "id": request_id, "result": {
                    "protocolVersion": PROTOCOL_VERSION,
                    "capabilities": {"tools": {"listChanged": False}},
                    "serverInfo": {"name": "Workly JARVIS PC Agent", "version": "1.0.0"}}}, session)
                return
            session = self.headers.get("Mcp-Session-Id", "")
            with agent.lock:
                created = agent.sessions.get(session)
                valid_session = created is not None and time.monotonic() - created < 1800
                if not valid_session:
                    agent.sessions.pop(session, None)
            if not valid_session:
                self._send(404, {"jsonrpc": "2.0", "id": request_id,
                                 "error": {"code": -32000, "message": "MCP session expired; initialize again"}})
                return
            if method == "tools/list":
                result = {"tools": agent.tools()}
            elif method == "tools/call":
                name = params.get("name")
                args = params.get("arguments", {})
                if not isinstance(name, str) or not isinstance(args, dict):
                    raise ValueError("tools/call requires name and object arguments")
                result = agent.call(name, args)
            else:
                self._send(200, {"jsonrpc": "2.0", "id": request_id,
                                 "error": {"code": -32601, "message": "Method not found"}})
                return
            self._send(200, {"jsonrpc": "2.0", "id": request_id, "result": result}, session)
        except (ValueError, TypeError, json.JSONDecodeError) as exc:
            self._send(400, {"error": str(exc)[:300]})
        except (BrokenPipeError, ConnectionResetError):
            return


def main() -> None:
    parser = argparse.ArgumentParser(description="Trusted Workly JARVIS PC MCP agent")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--cert", required=True, help="TLS certificate PEM")
    parser.add_argument("--key", required=True, help="TLS private key PEM")
    parser.add_argument("--config", default="pc-agent-config.json")
    args = parser.parse_args()
    token = os.environ.get("JARVIS_PC_MCP_TOKEN", "")
    if len(token) < 32:
        raise SystemExit("Set JARVIS_PC_MCP_TOKEN to a random secret of at least 32 characters.")
    config_path = Path(args.config)
    config = json.loads(config_path.read_text(encoding="utf-8")) if config_path.exists() else {"apps": {}}
    server = ThreadingHTTPServer((args.host, args.port), Handler)
    server.daemon_threads = True
    server.agent = Agent(config)  # type: ignore[attr-defined]
    server.bearer_token = token  # type: ignore[attr-defined]
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    context.load_cert_chain(args.cert, args.key)
    server.socket = context.wrap_socket(server.socket, server_side=True)
    print(f"Workly JARVIS PC MCP listening at https://{args.host}:{args.port}/mcp")
    print("No remote shell or arbitrary file access is exposed. Keep the token secret.")
    try:
        server.serve_forever(poll_interval=0.5)
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
