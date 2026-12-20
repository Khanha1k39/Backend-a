package com.cinema.cinema.api;

import com.cinema.cinema.domain.Cinema;

public record CinemaDto(Long id, String name, String address, String city) {

    public static CinemaDto from(Cinema cinema) {
        return new CinemaDto(cinema.getId(), cinema.getName(), cinema.getAddress(), cinema.getCity());
    }
}
