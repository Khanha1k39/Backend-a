package contracts

import org.springframework.cloud.contract.spec.Contract

Contract.make {
    description "Should return RFC 7807 404 ProblemDetail when movie does not exist"

    request {
        method GET()
        url "/api/movies/999"
    }

    response {
        status NOT_FOUND()
        headers {
            contentType('application/problem+json')
        }
        body([
                status: 404,
                title : "Not Found",
                code  : "NOT_FOUND",
                detail: "Movie 999 not found"
        ])
    }
}
