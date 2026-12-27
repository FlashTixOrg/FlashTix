-- Inscription idempotente d'un client dans la file d'un événement.
-- KEYS[1] file (ZSET, score = numéro d'arrivée)
-- KEYS[2] compteur d'arrivées de l'événement
-- KEYS[3] clé "déjà admis" du client (contient son jeton)
-- KEYS[4] ensemble des événements ayant une file active
-- ARGV[1] identifiant du client, ARGV[2] identifiant de l'événement
-- Retour : { statut, jeton, rang (0 = premier) }

local token = redis.call('GET', KEYS[3])
if token then
  return { 'ADMITTED', token, -1 }
end

local rank = redis.call('ZRANK', KEYS[1], ARGV[1])
if rank then
  return { 'ALREADY_IN_QUEUE', '', rank }
end

local arrival = redis.call('INCR', KEYS[2])
redis.call('ZADD', KEYS[1], arrival, ARGV[1])
redis.call('SADD', KEYS[4], ARGV[2])
return { 'JOINED', '', redis.call('ZRANK', KEYS[1], ARGV[1]) }
