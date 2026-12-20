package com.cinema.cinema.infrastructure.grpc;

import com.cinema.cinema.api.SeatPriceDto;
import com.cinema.cinema.api.ShowtimeDetailDto;
import com.cinema.cinema.application.ShowtimeService;
import com.cinema.cinema.domain.SeatType;
import com.cinema.common.web.ApiException;
import com.cinema.grpc.showtime.v1.GetShowtimeRequest;
import com.cinema.grpc.showtime.v1.ShowtimeGrpcServiceGrpc;
import com.cinema.grpc.showtime.v1.ShowtimeReply;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShowtimeGrpcEndpointTest {

    @Mock
    private ShowtimeService showtimeService;

    private Server server;
    private ManagedChannel channel;
    private ShowtimeGrpcServiceGrpc.ShowtimeGrpcServiceBlockingStub stub;

    @BeforeEach
    void setUp() throws Exception {
        String serverName = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(new ShowtimeGrpcEndpoint(showtimeService))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName)
                .directExecutor()
                .build();
        stub = ShowtimeGrpcServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void tearDown() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void getShowtimeReturnsLayoutAndPlainDecimalPrices() {
        ShowtimeDetailDto detail = new ShowtimeDetailDto(
                10L, 1L, "Mai", "https://picsum.photos/seed/movie1/400/600",
                1L, "CGV Vincom Bà Triệu", 1L, "Phòng 1 - IMAX",
                Instant.parse("2026-12-20T13:30:00Z"),
                Instant.parse("2026-12-20T15:41:00Z"),
                BigDecimal.valueOf(75_000),
                true,
                List.of(
                        new SeatPriceDto("A1", "A", 1, SeatType.STANDARD, BigDecimal.valueOf(75_000)),
                        new SeatPriceDto("D5", "D", 5, SeatType.VIP, BigDecimal.valueOf(112_500)),
                        new SeatPriceDto("H1", "H", 1, SeatType.COUPLE, BigDecimal.valueOf(150_000))
                )
        );
        when(showtimeService.getShowtimeDetail(10L)).thenReturn(detail);

        ShowtimeReply reply = stub.getShowtime(GetShowtimeRequest.newBuilder().setShowtimeId(10L).build());

        assertThat(reply.getId()).isEqualTo(10L);
        assertThat(reply.getMovieTitle()).isEqualTo("Mai");
        assertThat(reply.getBasePrice()).isEqualTo("75000");
        assertThat(reply.getHot()).isTrue();
        assertThat(reply.getStartTime()).isEqualTo("2026-12-20T13:30:00Z");
        assertThat(reply.getSeatsList()).hasSize(3);
        assertThat(reply.getSeats(1).getCode()).isEqualTo("D5");
        assertThat(reply.getSeats(1).getPrice()).isEqualTo("112500");
        assertThat(reply.getSeats(2).getType()).isEqualTo("COUPLE");
        assertThat(reply.getSeats(2).getPrice()).isEqualTo("150000");
    }

    @Test
    void getShowtimeReturnsNotFoundStatusWhenMissing() {
        when(showtimeService.getShowtimeDetail(999L)).thenThrow(ApiException.notFound("Showtime", 999L));

        assertThatThrownBy(() -> stub.getShowtime(GetShowtimeRequest.newBuilder().setShowtimeId(999L).build()))
                .isInstanceOf(StatusRuntimeException.class)
                .satisfies(ex -> assertThat(((StatusRuntimeException) ex).getStatus().getCode())
                        .isEqualTo(Status.Code.NOT_FOUND));
    }
}
