local current = redis.call('HMGET', KEYS[1], 'tokens', 'updated')
if current[1] == false then return 0 end
local tokens = math.min(tonumber(ARGV[1]), tonumber(current[1]) + tonumber(ARGV[2]))
redis.call('HSET', KEYS[1], 'tokens', tokens)
return tokens
