# Workly JARVIS PC MCP Agent

This is the **PC-side companion** for the Android JARVIS MCP client. It uses only Python's standard library and implements the MCP Streamable HTTP subset used by ChatWork: `initialize`, `notifications/initialized`, `tools/list`, and `tools/call`.

## Safety boundary

- No remote shell, arbitrary command execution, arbitrary file read/write, keyboard injection, screen capture, or desktop streaming.
- Tools are fixed in code. `pc.open_app` can launch only an exact app name mapped by the PC administrator in the local JSON config; its argv is executed with `shell=False`.
- The Android JARVIS client should display confirmation for `pc.open_url`, `pc.open_app`, and `pc.lock_screen` because they are not read-only.
- The bearer token is read only from `JARVIS_PC_MCP_TOKEN`; never put it in the config file or source control.
- The service requires TLS 1.2+ and a certificate trusted by the Android device. Do not expose it directly to the public internet.

## 1. Prepare the PC

Install Python 3.10 or newer. Copy `pc-agent-config.example.json` to `pc-agent-config.json` and edit the app names and absolute executable paths for your PC. Remove every app you do not want JARVIS to launch.

Generate a high-entropy token (32+ characters) and set it as `JARVIS_PC_MCP_TOKEN`. Example PowerShell:

```powershell
$bytes = New-Object byte[] 48
[System.Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
$env:JARVIS_PC_MCP_TOKEN = [Convert]::ToBase64String($bytes)
```

Create or obtain a TLS certificate whose DNS/IP SAN matches the address you will enter in ChatWork. The certificate chain must be trusted by Android. A self-signed certificate that is not installed as trusted on the phone will fail closed.

## 2. Recommended private-network TLS setup (Tailscale)

For phone-to-PC pairing across networks, install Tailscale on both the PC and Android phone and sign them into the same private tailnet. On the PC, use its Tailscale DNS name to obtain a publicly trusted certificate:

```powershell
tailscale cert <pc-name>.<tailnet-name>.ts.net
```

Tailscale writes a certificate and private key for that DNS name (the exact output filenames are printed by the command). Use those files in the agent command below and pair with:

```text
https://<pc-name>.<tailnet-name>.ts.net:8765/mcp
```

Restrict inbound TCP 8765 to the Tailscale interface / your tailnet ACL. Do not open this port on your router or expose it to the public internet. The certificate hostname must exactly match the HTTPS hostname entered in ChatWork.

A trusted CA-issued DNS certificate on a private DNS name is also supported. A self-signed certificate is not a plug-and-play option: Android must trust its CA and the app's TLS trust policy must accept that CA.

## 3. Start the agent

Windows PowerShell:

```powershell
python .\jarvis_pc_mcp_agent.py --host 0.0.0.0 --port 8765 --cert .\pc-cert.pem --key .\pc-key.pem --config .\pc-agent-config.json
```

Linux/macOS:

```bash
export JARVIS_PC_MCP_TOKEN="$(python -c 'import secrets; print(secrets.token_urlsafe(48))')"
python3 ./jarvis_pc_mcp_agent.py --host 0.0.0.0 --port 8765 --cert ./pc-cert.pem --key ./pc-key.pem --config ./pc-agent-config.json
```

Firewall: allow inbound TCP 8765 only from your trusted private network/VPN. Prefer a private VPN and firewall allow-list; do not port-forward this service from your router.

## 4. Pair in ChatWork Android

Open **Assistant Tools → JARVIS MCP Connections → Pair trusted PC MCP server**.

- Endpoint: `https://<PC-DNS-or-IP>:8765/mcp`
- Bearer token: the value of `JARVIS_PC_MCP_TOKEN`
- Initial allowed tools (comma separated):
  - `pc.get_status`
  - `pc.list_processes`
  - `pc.open_url`
  - `pc.open_app`
  - `pc.lock_screen`

Use the exact endpoint and only select tools you want. The app performs MCP initialize and tools/list before pairing is considered successful. Reconnect performs fresh initialize/discovery. Writes require the Android-side exact tool/arguments approval screen; writes are never automatically retried after an uncertain transport result.

## 5. Supported tools

| Tool | Behavior | MCP annotation |
|---|---|---|
| `pc.get_status` | OS/host/agent status | Read-only |
| `pc.list_processes` | Bounded process names and PIDs; no command-line arguments | Read-only |
| `pc.open_url` | Open an http(s) URL in the default browser | Approval required |
| `pc.open_app` | Launch an exact administrator-configured app | Approval required |
| `pc.lock_screen` | Lock the active PC session | Approval required |

This companion intentionally does not claim full remote desktop/keyboard/mouse support. Such control requires a separately reviewed, authenticated, user-visible remote-control subsystem.

## 6. Verify locally

Run the standard-library protocol and policy tests:

```bash
python -m unittest discover -s pc-agent -p 'test_*.py' -v
```

Then pair from Android and verify `pc.get_status` and `pc.list_processes`. Test the three write tools only after reviewing the exact action in ChatWork.

## Operations

Run under a dedicated non-administrator OS account. Keep the config, private key and token readable only by that account. Rotate the bearer token if the PC or phone is lost. Stop the agent with Ctrl+C. Review access logs; they intentionally omit request bodies and credentials.
