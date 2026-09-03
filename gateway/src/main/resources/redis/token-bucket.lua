local capacity = tonumber(ARGV[1])
local refill_tokens = tonumber(ARGV[2])
local refill_period_ms = tonumber(ARGV[3])
local cost = tonumber(ARGV[4])
local now_parts = redis.call('TIME')
local now = tonumber(now_parts[1]) * 1000 + math.floor(tonumber(now_parts[2]) / 1000)
local state = redis.call('HMGET', KEYS[1], 'tokens', 'updated')
local tokens = tonumber(state[1]) or capacity
local updated = tonumber(state[2]) or now
local elapsed = math.max(0, now - updated)
tokens = math.min(capacity, tokens + (elapsed * refill_tokens / refill_period_ms))
local allowed = 0
if tokens >= cost then
  tokens = tokens - cost
  allowed = 1
end
local missing = math.max(0, cost - tokens)
local retry_ms = math.ceil(missing * refill_period_ms / refill_tokens)
local reset_ms = math.ceil((capacity - tokens) * refill_period_ms / refill_tokens)
local ttl_ms = math.ceil((capacity / refill_tokens) * refill_period_ms) + refill_period_ms
redis.call('HSET', KEYS[1], 'tokens', tokens, 'updated', now)
redis.call('PEXPIRE', KEYS[1], ttl_ms)
return tostring(allowed) .. ':' .. tostring(math.floor(tokens)) .. ':' .. tostring(retry_ms) .. ':' .. tostring(reset_ms)
