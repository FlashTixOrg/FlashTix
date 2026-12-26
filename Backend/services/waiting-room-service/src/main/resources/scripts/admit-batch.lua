-- Admission d'un lot de clients, au plus une fois par intervalle et par événement,
-- quel que soit le nombre d'instances du service.
-- KEYS[1] file (ZSET)
-- KEYS[2] verrou d'intervalle de l'événement
-- KEYS[3] ensemble des événements ayant une file active
-- ARGV[1] taille du lot
-- ARGV[2] durée du verrou d'intervalle (ms)
-- ARGV[3] durée de validité du jeton (ms)
-- ARGV[4] identifiant de l'événement
-- ARGV[5] préfixe des clés de jeton        (ex. "wr:token:")
-- ARGV[6] préfixe des clés "déjà admis"    (ex. "wr:event:42:admitted:")
-- ARGV[7] date d'expiration du jeton (epoch ms)
-- ARGV[8..] jetons pré-générés (un par place du lot)
-- Retour : liste plate { client1, jeton1, client2, jeton2, ... }

if not redis.call('SET', KEYS[2], '1', 'PX', ARGV[2], 'NX') then
  return {}
end

local popped = redis.call('ZPOPMIN', KEYS[1], tonumber(ARGV[1]))
local admitted = {}
local n = 0
for i = 1, #popped, 2 do
  local client = popped[i]
  n = n + 1
  local token = ARGV[7 + n]
  local tokenKey = ARGV[5] .. token
  redis.call('HSET', tokenKey, 'clientId', client, 'eventId', ARGV[4], 'expiresAt', ARGV[7])
  redis.call('PEXPIRE', tokenKey, ARGV[3])
  redis.call('SET', ARGV[6] .. client, token, 'PX', ARGV[3])
  admitted[#admitted + 1] = client
  admitted[#admitted + 1] = token
end

if redis.call('ZCARD', KEYS[1]) == 0 then
  redis.call('SREM', KEYS[3], ARGV[4])
end
return admitted
