package com.cinema.common.event;

/** Kafka topic names and event type constants shared by all services. */
public final class Topics {

    public static final String BOOKING_EVENTS = "booking.events";
    public static final String PAYMENT_EVENTS = "payment.events";
    public static final String DLT_SUFFIX = ".DLT";

    private Topics() {
    }

    public static final class EventTypes {
        public static final String BOOKING_CREATED = "BookingCreated";
        public static final String BOOKING_CONFIRMED = "BookingConfirmed";
        public static final String BOOKING_CANCELLED = "BookingCancelled";
        public static final String BOOKING_EXPIRED = "BookingExpired";
        public static final String REFUND_REQUESTED = "RefundRequested";

        public static final String PAYMENT_SUCCEEDED = "PaymentSucceeded";
        public static final String PAYMENT_FAILED = "PaymentFailed";
        public static final String PAYMENT_REFUNDED = "PaymentRefunded";

        private EventTypes() {
        }
    }
}
