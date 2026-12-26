for _, seat in ipairs(KEYS) do
    if redis.call('GET', seat) == ARGV[1] then
        redis.call('DEL', seat)
    end
end
return 1
