-- 原子安全解鎖腳本：僅在 Redis 中儲存的鎖持有者 token 與預期相符時才刪除
-- 避免因 GC 停頓或執行超時導致鎖過期後，誤刪其他執行緒剛取得的新鎖
if redis.call("get", KEYS[1]) == ARGV[1] then
    return redis.call("del", KEYS[1])
else
    return 0
end
