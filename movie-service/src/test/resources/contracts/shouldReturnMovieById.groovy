package contracts

import org.springframework.cloud.contract.spec.Contract

Contract.make {
    description "Should return movie details for an existing movie ID"

    request {
        method GET()
        url "/api/movies/1"
    }

    response {
        status OK()
        headers {
            contentType(applicationJson())
        }
        body([
                id             : 1,
                title          : "Mai",
                description    : "Câu chuyện tình cảm sâu lắng về Mai tại Sài Gòn.",
                durationMinutes: 131,
                genres         : ["Drama", "Romance"],
                director       : "Trấn Thành",
                cast           : ["Phương Anh Đào", "Tuấn Trần"],
                releaseDate    : "2024-02-10",
                posterUrl      : "https://picsum.photos/seed/movie1/400/600",
                trailerUrl     : "https://www.youtube.com/watch?v=mai-trailer",
                rating         : 8.6,
                ageRating      : "T18",
                status         : "NOW_SHOWING"
        ])
    }
}
