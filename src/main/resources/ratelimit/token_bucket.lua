-- Token bucket, evaluated atomically inside Redis.
--
-- KEYS[1]  bucket key
-- ARGV[1]  capacity (maximum burst)
-- ARGV[2]  refill rate in tokens per millisecond
--
-- Returns {allowed (0|1), remaining tokens (floored), retry-after in milliseconds}.
--
-- Reading the state, refilling and consuming must happen as one step; doing it in the
-- application (GET, compute, SET) lets two instances both spend the last token.
-- The script uses Redis server time, so clock drift between application instances cannot
-- distort the refill.

local capacity = tonumber(ARGV[1])
local refill_per_ms = tonumber(ARGV[2])

local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)

local state = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
local tokens = tonumber(state[1]) or capacity
local last = tonumber(state[2]) or now

tokens = math.min(capacity, tokens + math.max(0, now - last) * refill_per_ms)

local allowed = 0
local retry_after = 0
if tokens >= 1 then
  tokens = tokens - 1
  allowed = 1
else
  retry_after = math.ceil((1 - tokens) / refill_per_ms)
end

redis.call('HSET', KEYS[1], 'tokens', tokens, 'ts', now)
-- An idle bucket refills completely after capacity / rate; after that it carries no information.
redis.call('PEXPIRE', KEYS[1], math.ceil(capacity / refill_per_ms) + 1000)

return {allowed, math.floor(tokens), retry_after}
