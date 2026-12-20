package com.cinema.booking.infrastructure.persistence;

import com.cinema.booking.domain.Booking;
import com.cinema.booking.domain.BookingStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository extends JpaRepository<Booking, UUID> {

    @EntityGraph(attributePaths = "seats")
    Optional<Booking> findWithSeatsById(UUID id);

    @EntityGraph(attributePaths = "seats")
    Optional<Booking> findWithSeatsByTicketCode(String ticketCode);

    @EntityGraph(attributePaths = "seats")
    List<Booking> findByUserIdOrderByCreatedAtDesc(String userId);

    Page<Booking> findByStatus(BookingStatus status, Pageable pageable);

    @Query("""
            SELECT b.id
              FROM Booking b
             WHERE b.status = com.cinema.booking.domain.BookingStatus.PENDING
               AND b.expiresAt < :now
             ORDER BY b.expiresAt ASC
            """)
    List<UUID> findExpiredPendingIds(@Param("now") Instant now, Pageable pageable);

    @Query("SELECT b.status AS status, COUNT(b) AS count FROM Booking b GROUP BY b.status")
    List<StatusCountProjection> countGroupedByStatus();

    @Query("""
            SELECT COALESCE(SUM(b.totalAmount), 0)
              FROM Booking b
             WHERE b.status IN (
                   com.cinema.booking.domain.BookingStatus.CONFIRMED,
                   com.cinema.booking.domain.BookingStatus.CHECKED_IN
             )
            """)
    BigDecimal sumConfirmedRevenue();

    @Query("""
            SELECT COUNT(s)
              FROM BookingSeat s
              JOIN s.booking b
             WHERE b.status = com.cinema.booking.domain.BookingStatus.PENDING
               AND b.expiresAt > :now
            """)
    long countActiveHeldSeats(@Param("now") Instant now);

    interface StatusCountProjection {
        BookingStatus getStatus();

        long getCount();
    }
}
