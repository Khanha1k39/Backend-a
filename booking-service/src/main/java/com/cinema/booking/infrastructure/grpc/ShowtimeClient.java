package com.cinema.booking.infrastructure.grpc;

import com.cinema.booking.domain.ShowtimeLayout;

/** Port for retrieving showtime metadata and full seat layout from cinema-service. */
public interface ShowtimeClient {

    ShowtimeLayout getShowtime(long showtimeId);
}
