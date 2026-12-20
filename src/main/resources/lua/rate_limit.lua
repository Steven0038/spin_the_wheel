-- 原子視窗計數限流腳本：單次往返完成 INCR + 首次 EXPIRE，杜絕非原子操作造成 key 永不過期
-- KEYS[1]: rate limit key
-- ARGV[1]: window in seconds
-- ARGV[2]: max allowed requests within window
local current = redis.call("incr", KEYS[1])
if current == 1 then
    redis.call("expire", KEYS[1], tonumber(ARGV[1]))
end
if current > tonumber(ARGV[2]) then
    return 0
end
return current
