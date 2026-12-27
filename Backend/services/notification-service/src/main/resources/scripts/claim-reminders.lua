-- KEYS[1] ZSET des échéances, KEYS[2] HASH des rappels
-- ARGV[1] maintenant (ms), ARGV[2] nouvelle échéance si l'envoi échoue (ms), ARGV[3] nombre maximum
local ids = redis.call('ZRANGEBYSCORE', KEYS[1], '-inf', ARGV[1], 'LIMIT', 0, ARGV[3])
local reminders = {}
for _, id in ipairs(ids) do
    local data = redis.call('HGET', KEYS[2], id)
    if data then
        redis.call('ZADD', KEYS[1], ARGV[2], id)
        reminders[#reminders + 1] = data
    else
        redis.call('ZREM', KEYS[1], id)
    end
end
return reminders
