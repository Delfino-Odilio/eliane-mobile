---
name: past-chats
description: "Read the user's earlier chats in this app: find an old conversation by its title or words and read its full messages. Use when the user refers to an earlier chat (\"remember the chat about X\", \"continue what we did before\", \"check the old chat\"), when memory has only a summary and the details are needed, or when the user asks what was decided or done in a past conversation."
---

# Past chats

Every chat lives on the OpenCode server this agent runs on. Its HTTP API can be read from the shell:
`$OPENCODE_URL` is the address and `$OPENCODE_SERVER_PASSWORD` the password (user `opencode`).

## 1. Find the chat

```bash
curl -s -u "opencode:$OPENCODE_SERVER_PASSWORD" "$OPENCODE_URL/session" \
  | python3 -c 'import json,sys,time
for s in sorted(json.load(sys.stdin), key=lambda s: -s["time"]["updated"])[:200]:
    print(s["id"], time.strftime("%Y-%m-%d", time.localtime(s["time"]["updated"]/1000)), s.get("title",""))'
```

Pick the session whose title matches. If no title fits, search the text of the last chats (step 2) for the
words the user used. Sessions of other projects may need `?directory=<project path>` on the URL.

## 2. Read it

```bash
SID=ses_...
curl -s -u "opencode:$OPENCODE_SERVER_PASSWORD" "$OPENCODE_URL/session/$SID/message" \
  | python3 -c 'import json,sys
for m in json.load(sys.stdin):
    role = m["info"]["role"]
    for p in m["parts"]:
        if p["type"] == "text" and not p.get("synthetic"): print(f"--- {role}\n{p[\"text\"][:4000]}")
        elif p["type"] == "tool": print(f"[{p[\"tool\"]}] {json.dumps(p.get(\"state\",{}).get(\"input\",{}))[:300]}")' > /tmp/past-chat.txt
wc -c /tmp/past-chat.txt
```

Read `/tmp/past-chat.txt` in pieces with the read tool; a long chat can be megabytes. Pictures are skipped.

## 3. Use it

- Say which chat you read (its title and date), then what matters from it: decisions, file paths, commands that
  worked, errors met, where the work stopped.
- Don't paste the old chat back to the user. Bring only what the current task needs.
- If something lasting was decided there and memory is on, offer to save it.
- Never change or delete old chats through the API; only read.
