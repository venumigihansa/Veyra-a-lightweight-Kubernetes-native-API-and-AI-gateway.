# Focused OpenAI gateway

The OpenAI path is deliberately small. Define an ordinary HTTP service named `openai`, target
`https://api.openai.com`, and routes for `/v1/chat/completions` and `/v1/models`. Attach the normal gateway
authentication and request-rate policies. Enable `gateway.llm.enabled` and inject `OPENAI_API_KEY` through a
secret reference.

Clients submit a public model alias rather than an OpenAI model name. The gateway replaces it using the
allowlist, reserves an estimated prompt and completion token budget in Redis, asks streaming calls to include
usage, and forwards SSE data without collecting the response. Provider credentials and response headers are
never exposed. Pricing belongs in versioned control-plane configuration because it changes independently of
the gateway binary.
