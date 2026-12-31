# MusePipe relay

Host on any Node 18+ service that gives a public HTTPS URL.

- Start: `node relay/server.mjs`
- Env: `MUSE_TOKEN` and `PHONE_TOKEN`, two different random strings (`openssl rand -hex 32`)
- One instance only (state is in memory)

## Phone
MusePipe: enable accessibility, enter the URL and PHONE_TOKEN, switch on Connect Muse.

## Muse (send in chat)
> Create a custom connector for my phone. It is an MCP server (streamable HTTP) at https://YOUR-HOST/mcp,
> authenticated with a bearer token. Ask me for the token in the secure credential prompt.

Then: "Use my phone connector and read the screen."
