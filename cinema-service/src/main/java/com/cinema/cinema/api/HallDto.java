package com.cinema.cinema.api;

import com.cinema.cinema.domain.Hall;

public record HallDto(Long id, String name, int rows, int cols, int seatCount) {

    public static HallDto from(Hall hall, int seatCount) {
        return new HallDto(hall.getId(), hall.getName(), hall.getRows(), hall.getCols(), seatCount);
    }
}
