package com.cinema.movie.infrastructure.search;

import com.cinema.movie.api.MovieDto;
import com.cinema.movie.domain.MovieStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.DateFormat;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

import java.time.LocalDate;
import java.util.List;

@Document(indexName = "movies")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MovieDocument {

    @Id
    private String id;

    @Field(type = FieldType.Text)
    private String title;

    @Field(type = FieldType.Text)
    private String description;

    @Field(type = FieldType.Integer)
    private int durationMinutes;

    @Field(type = FieldType.Text)
    private List<String> genres;

    @Field(type = FieldType.Text)
    private String director;

    @Field(type = FieldType.Text)
    private List<String> cast;

    @Field(type = FieldType.Date, format = DateFormat.date)
    private LocalDate releaseDate;

    @Field(type = FieldType.Keyword, index = false)
    private String posterUrl;

    @Field(type = FieldType.Keyword, index = false)
    private String trailerUrl;

    @Field(type = FieldType.Double)
    private Double rating;

    @Field(type = FieldType.Keyword)
    private String ageRating;

    @Field(type = FieldType.Keyword)
    private String status;

    public static MovieDocument from(MovieDto dto) {
        return MovieDocument.builder()
                .id(String.valueOf(dto.id()))
                .title(dto.title())
                .description(dto.description())
                .durationMinutes(dto.durationMinutes())
                .genres(dto.genres())
                .director(dto.director())
                .cast(dto.cast())
                .releaseDate(dto.releaseDate())
                .posterUrl(dto.posterUrl())
                .trailerUrl(dto.trailerUrl())
                .rating(dto.rating())
                .ageRating(dto.ageRating())
                .status(dto.status().name())
                .build();
    }

    public MovieDto toDto() {
        return new MovieDto(
                Long.valueOf(id),
                title,
                description,
                durationMinutes,
                genres != null ? List.copyOf(genres) : List.of(),
                director,
                cast != null ? List.copyOf(cast) : List.of(),
                releaseDate,
                posterUrl,
                trailerUrl,
                rating,
                ageRating,
                MovieStatus.valueOf(status)
        );
    }
}
