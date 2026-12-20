package com.cinema.cinema.infrastructure.grpc;

import com.cinema.cinema.api.SeatPriceDto;
import com.cinema.cinema.api.ShowtimeDetailDto;
import com.cinema.cinema.application.ShowtimeService;
import com.cinema.common.web.ApiException;
import com.cinema.grpc.showtime.v1.GetShowtimeRequest;
import com.cinema.grpc.showtime.v1.SeatInfo;
import com.cinema.grpc.showtime.v1.ShowtimeGrpcServiceGrpc;
import com.cinema.grpc.showtime.v1.ShowtimeReply;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import net.devh.boot.grpc.server.service.GrpcService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

@GrpcService
public class ShowtimeGrpcEndpoint extends ShowtimeGrpcServiceGrpc.ShowtimeGrpcServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(ShowtimeGrpcEndpoint.class);

    private final ShowtimeService showtimeService;

    public ShowtimeGrpcEndpoint(ShowtimeService showtimeService) {
        this.showtimeService = showtimeService;
    }

    @Override
    public void getShowtime(GetShowtimeRequest request, StreamObserver<ShowtimeReply> responseObserver) {
        try {
            ShowtimeDetailDto detail = showtimeService.getShowtimeDetail(request.getShowtimeId());

            ShowtimeReply.Builder reply = ShowtimeReply.newBuilder()
                    .setId(detail.id())
                    .setMovieId(detail.movieId())
                    .setMovieTitle(detail.movieTitle())
                    .setPosterUrl(detail.posterUrl())
                    .setCinemaId(detail.cinemaId())
                    .setCinemaName(detail.cinemaName())
                    .setHallId(detail.hallId())
                    .setHallName(detail.hallName())
                    .setStartTime(detail.startTime().toString())
                    .setEndTime(detail.endTime().toString())
                    .setBasePrice(detail.basePrice().toPlainString())
                    .setHot(detail.hot());

            for (SeatPriceDto seat : detail.seats()) {
                reply.addSeats(SeatInfo.newBuilder()
                        .setCode(seat.code())
                        .setRow(seat.row())
                        .setNumber(seat.number())
                        .setType(seat.type().name())
                        .setPrice(seat.price().toPlainString())
                        .build());
            }

            responseObserver.onNext(reply.build());
            responseObserver.onCompleted();
        } catch (ApiException ex) {
            if (ex.getStatus() == HttpStatus.NOT_FOUND) {
                responseObserver.onError(Status.NOT_FOUND.withDescription(ex.getMessage()).asRuntimeException());
            } else {
                responseObserver.onError(Status.FAILED_PRECONDITION.withDescription(ex.getMessage()).asRuntimeException());
            }
        } catch (Exception ex) {
            log.error("Unexpected gRPC error for showtimeId={}", request.getShowtimeId(), ex);
            responseObserver.onError(Status.INTERNAL.withDescription("Internal server error").asRuntimeException());
        }
    }
}
