CREATE TEMP TABLE booking(
 id int PRIMARY KEY, user_id text NOT NULL, showtime_id bigint NOT NULL,
 status text NOT NULL, total_amount numeric(15,2) NOT NULL,
 created_at timestamptz NOT NULL, version bigint NOT NULL DEFAULT 0
);
CREATE TEMP TABLE booking_seat(
 booking_id int REFERENCES booking(id), seat_code text NOT NULL,
 price numeric(15,2) NOT NULL, UNIQUE(booking_id,seat_code)
);
INSERT INTO booking(id,user_id,showtime_id,status,total_amount,created_at) VALUES
(1,'an',10,'CONFIRMED',150000,'2026-01-01 09:00+07'),
(2,'an',11,'PENDING',80000,'2026-01-02 09:00+07'),
(3,'binh',10,'CHECKED_IN',90000,'2026-01-02 09:00+07'),
(4,'chi',10,'EXPIRED',80000,'2026-01-03 09:00+07');
INSERT INTO booking_seat VALUES
(1,'A1',80000),(1,'A2',70000),(2,'B1',80000),(3,'B2',90000);
CREATE INDEX lab_history ON booking(user_id,created_at DESC);
