-- What a shop keeps in its Redis.
local function f(n, d) return math.floor((n * 7919 + 13) % d) end
for i = 1, 900 do
    redis.call('SET', 'session:' .. redis.sha1hex(i),
        cjson.encode({user = i, role = 'buyer', agent = redis.sha1hex(i .. 'a') .. redis.sha1hex(i .. 'b')}), 'EX', 600 + f(i, 170000))
end
for i = 1, 300 do
    redis.call('HSET', 'cart:' .. i, 'items', 1 + f(i, 9), 'total', f(i, 30000) / 100, 'updated', '2026-12-24')
    redis.call('EXPIRE', 'cart:' .. i, 3600 + f(i, 600000))
end
for i = 1, 180 do
    redis.call('HSET', 'product:' .. i, 'name', 'Oak chair', 'price', 10 + f(i, 900), 'stock', f(i, 80), 'text',
        string.rep('Made by hand. ', 1 + f(i, 12)))
end
redis.call('HSET', 'settings:shop', 'currency', 'EUR', 'vat', '20', 'theme', '{"accent":"#ff3fd8","dark":true}', 'carriers', '3')
for i = 1, 260 do redis.call('RPUSH', 'queue:mail', cjson.encode({to = 'user' .. i .. '@example.net', template = 'receipt'})) end
for at, name in ipairs({'nell', 'alex', 'lea', 'sam', 'noa', 'kim'}) do redis.call('ZADD', 'board:sales', 20 + f(at * 31, 900), name) end
redis.call('SADD', 'tags:home', 'wood', 'lamp', 'sofa', 'outdoor', 'sale')
redis.call('SET', 'stats:visits', 184220)
redis.call('SET', 'config:flags', '{"checkout":{"apple":true,"klarna":false},"beta":["search","maps"],"limit":12}')
return redis.call('DBSIZE')
