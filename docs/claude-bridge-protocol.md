# Claude bridge protocol (v1)

The Reloj menu bar app runs a small HTTP server ("the bridge"). Claude Code hooks report to it; the watch app reads state from it and answers permission requests.

```
Claude Code session --http hook--> bridge (in Reloj.app, Mac) <--HTTP + bearer token-- watch app
```

## Server

- Listens on TCP port **47800** on all interfaces. Plain HTTP/1.1, JSON bodies, UTF-8, `Connection: close`.
- **Hook endpoint** `/hook`: accepted only from loopback (127.0.0.1 / ::1). No token.
- **API endpoints** `/api/*`: need `Authorization: Bearer <token>`. Wrong or missing token: `401` with an empty body, after a constant-time comparison. Anything else: `404`.
- The token is 32 random bytes, hex. It lives in `~/Library/Application Support/Reloj/bridge.json` (mode 0600) as `{"token":"…","port":47800}`.
- Request bodies over 1 MiB are rejected with `413`.

## Hook endpoint

`POST /hook` receives the JSON Claude Code sends to an `http` hook. The bridge switches on `hook_event_name`:

| Event | Effect on the session (`session_id`) |
|---|---|
| `SessionStart` | create it, status `idle` |
| `UserPromptSubmit` | status `working`; if it has no title, title = first line of `prompt`, max 60 chars |
| `PreToolUse` | status `working`, `activity` = short text for `tool_name` |
| `PermissionRequest` | see below |
| `Notification` | `notification_type` `permission_prompt` or `idle_prompt`: status `waiting`, `lastMessage` = `message` |
| `Stop` | status `idle`, `lastMessage` = `last_assistant_message` (max 2000 chars), `pending` cleared |
| `SessionEnd` | status `ended` |

Unknown sessions are created on first sight (`cwd` from the payload). Every response is `200` with an empty body, except `PermissionRequest`.

### PermissionRequest

1. If no API client has made a request in the last **90 s** ("no watch listening"), answer at once: `200`, empty body. The local dialog then decides, with no delay.
2. Otherwise create a pending request `{id, tool, summary, createdAt, expiresAt}` (`expiresAt` = now + **60 s**), set status `waiting`, and hold the HTTP response.
3. When `POST /api/permission` answers it, respond `200` with
   `{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"allow"}}}` or
   `{"hookSpecificOutput":{"hookEventName":"PermissionRequest","decision":{"behavior":"deny","message":"Denegado desde el reloj"}}}`.
4. At `expiresAt`, or if the hook connection closes first, clear the pending request and respond `200` with an empty body. **The bridge never allows on its own.**

`summary` is a one-line description for a small screen, max 120 chars: for `Bash` the command, for `Write`/`Edit` the file name, otherwise the tool name.

## API

### `GET /api/state`

```json
{
  "seq": 42,
  "serverTime": 1797000000,
  "sessions": [
    {
      "id": "a9882b48-…",
      "title": "Arregla el test de login",
      "project": "sinsin",
      "status": "working",
      "activity": "Bash",
      "lastMessage": "…",
      "updatedAt": 1797000000,
      "pending": { "id": "p7", "tool": "Bash", "summary": "npm test", "createdAt": 1797000000, "expiresAt": 1797000060 }
    }
  ]
}
```

- `status`: `working` | `waiting` | `idle` | `ended`. `project` is the last path component of the session's cwd. `activity` and `pending` may be `null`; `lastMessage` and `title` may be `""`.
- Times are Unix seconds. Sessions are sorted: `waiting` first, then `working`, then by `updatedAt` descending. `ended` sessions older than 12 h are dropped; at most 20 sessions are returned.
- `seq` increases by one on every state change.

### `GET /api/events?since=<seq>&wait=<seconds>`

Long poll. Returns the same body as `/api/state` as soon as `seq > since`, or after `wait` seconds (max 50, default 25) with the current state.

### `POST /api/permission`

Body `{"id":"p7","behavior":"allow"}` (`allow` | `deny`). `200 {"ok":true}`; `404` if the request is unknown or expired; `400` on a bad body.

### `POST /api/prompt`

Body `{"sessionId":"…","text":"…"}`, text 1–2000 chars. Only for a session whose status is `idle`: the bridge runs `claude -p --resume <sessionId> <text>` in the session's cwd, as a child process, and marks the session `working`. `202 {"ok":true}`; `409` if the session is not idle; `404` unknown session; `400` bad body. The text is passed as one argv element, never through a shell.

## Watch provisioning

Reloj writes `/data/misc/reloj/bridge.json` on the watch through the root shell (mode 0600, root): `{"hosts":["100.x.y.z","192.168.x.y"],"port":47800,"token":"…"}`. `hosts` are the Mac's Tailscale IPv4 first, then its LAN IPv4s. The watch app reads the file through the local root telnet (127.0.0.1:23) and tries the hosts in order.
