-- Atomic seat confirmation: record in sold set and remove owned holds.
-- KEYS[1]      = seat:sold:{showtimeId}
-- KEYS[2..N+1] = seat:hold:{showtimeId}:{seatCode_i}
-- ARGV[1]      = bookingId
-- ARGV[2..N+1] = seatCode_i
local soldKey = KEYS[1]
local bookingId = ARGV[1]
local confirmed = 0

for i = 2, #KEYS do
    local seatCode = ARGV[i]
    redis.call('SADD', soldKey, seatCode)
    if redis.call('GET', KEYS[i]) == bookingId then
        redis.call('DEL', KEYS[i])
    end
    confirmed = confirmed + 1
end

return confirmed
