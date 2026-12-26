-- Vérifier tout le lot avant la première écriture.
for _, seat in ipairs(KEYS) do
    local owner = redis.call('GET', seat)
    if owner and owner ~= ARGV[1] then return 0 end
end
for _, seat in ipairs(KEYS) do
    redis.call('SET', seat, ARGV[1], 'PXAT', ARGV[2])
end
return 1
