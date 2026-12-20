-- Atomic owner-checked seat release.
-- KEYS[1..N] = seat:hold:{showtimeId}:{seatCode_i}
-- ARGV[1]    = bookingId
-- Only deletes holds still owned by bookingId so a late release cannot clear another booking's hold.
local bookingId = ARGV[1]
local released = 0

for i = 1, #KEYS do
    if redis.call('GET', KEYS[i]) == bookingId then
        redis.call('DEL', KEYS[i])
        released = released + 1
    end
end

return released
