-- Seed 2 cinemas (Hà Nội, TP.HCM) x 2 halls each
INSERT INTO cinema (id, name, address, city) VALUES
(1, 'CGV Vincom Bà Triệu', '191 Bà Triệu, Hai Bà Trưng, Hà Nội', 'Hà Nội'),
(2, 'CGV Landmark 81', '720A Điện Biên Phủ, Bình Thạnh, TP. Hồ Chí Minh', 'TP.HCM');

INSERT INTO hall (id, cinema_id, name, rows, cols) VALUES
(1, 1, 'Phòng 1 - IMAX', 8, 10),
(2, 1, 'Phòng 2 - 2D', 8, 10),
(3, 2, 'Phòng 1 - IMAX', 8, 10),
(4, 2, 'Phòng 2 - 2D', 8, 10);

-- Populate seats for every hall:
-- Rows A-C: 10 STANDARD seats each (30)
-- Rows D-G: 10 VIP seats each (40)
-- Row H:    5 COUPLE seats (5) -> 75 seats per hall
DO $$
DECLARE
    h_id BIGINT;
    r TEXT;
    c INT;
BEGIN
    FOR h_id IN 1..4 LOOP
        FOREACH r IN ARRAY ARRAY['A', 'B', 'C'] LOOP
            FOR c IN 1..10 LOOP
                INSERT INTO seat (hall_id, code, row_label, seat_number, seat_type)
                VALUES (h_id, r || c, r, c, 'STANDARD');
            END LOOP;
        END LOOP;

        FOREACH r IN ARRAY ARRAY['D', 'E', 'F', 'G'] LOOP
            FOR c IN 1..10 LOOP
                INSERT INTO seat (hall_id, code, row_label, seat_number, seat_type)
                VALUES (h_id, r || c, r, c, 'VIP');
            END LOOP;
        END LOOP;

        FOR c IN 1..5 LOOP
            INSERT INTO seat (hall_id, code, row_label, seat_number, seat_type)
            VALUES (h_id, 'H' || c, 'H', c, 'COUPLE');
        END LOOP;
    END LOOP;
END $$;

SELECT setval(pg_get_serial_sequence('cinema', 'id'), (SELECT COALESCE(MAX(id), 1) FROM cinema), true);
SELECT setval(pg_get_serial_sequence('hall', 'id'), (SELECT COALESCE(MAX(id), 1) FROM hall), true);
SELECT setval(pg_get_serial_sequence('seat', 'id'), (SELECT COALESCE(MAX(id), 1) FROM seat), true);
