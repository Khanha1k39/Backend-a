-- Atomic all-or-nothing seat hold.
-- KEYS[1]       = seat:sold:{showtimeId}
-- KEYS[2..N+1]  = seat:hold:{showtimeId}:{seatCode_i}
-- ARGV[1]       = bookingId
-- ARGV[2]       = holdTtlSeconds
-- ARGV[3..N+2]  = seatCode_i
-- Returns empty table {} on success, or list of conflicting seat codes on failure.
local soldKey = KEYS[1]
local bookingId = ARGV[1]
local ttl = tonumber(ARGV[2])
local conflicts = {}

for i = 2, #KEYS do
    local seatCode = ARGV[i + 1]
    if redis.call('SISMEMBER', soldKey, seatCode) == 1 then
        table.insert(conflicts, seatCode)
    elseif redis.call('EXISTS', KEYS[i]) == 1 then
        table.insert(conflicts, seatCode)
    end
end

if #conflicts > 0 then
    return conflicts
end

for i = 2, #KEYS do
    redis.call('SET', KEYS[i], bookingId, 'EX', ttl)
end

return {}
