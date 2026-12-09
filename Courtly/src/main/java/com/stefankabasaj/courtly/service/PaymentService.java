package com.stefankabasaj.courtly.service;

import com.stefankabasaj.courtly.config.AfterCommit;
import com.stefankabasaj.courtly.config.BookingProperties;
import com.stefankabasaj.courtly.dto.request.PaymentRequest;
import com.stefankabasaj.courtly.dto.response.PaymentResponse;
import com.stefankabasaj.courtly.entity.Booking;
import com.stefankabasaj.courtly.entity.Payment;
import com.stefankabasaj.courtly.event.BookingEventRecorder;
import com.stefankabasaj.courtly.event.BookingEventType;
import com.stefankabasaj.courtly.exception.BusinessException;
import com.stefankabasaj.courtly.exception.ConflictException;
import com.stefankabasaj.courtly.exception.ResourceNotFoundException;
import com.stefankabasaj.courtly.repository.BookingRepository;
import com.stefankabasaj.courtly.repository.PaymentRepository;
import com.stefankabasaj.courtly.security.AuthenticatedUser;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    // Development gateway: a real payment integration would replace this simulation.
    private static final double SUCCESS_RATE = 0.9;

    private final PaymentRepository paymentRepository;
    private final BookingRepository bookingRepository;
    private final BookingProperties bookingProperties;
    private final BookingEventRecorder events;
    private final MeterRegistry metrics;
    private final Clock clock;

    @Transactional
    public PaymentResponse processPayment(UUID bookingId, UUID payerId, PaymentRequest request) {
        log.info("Processing payment bookingId={} payerId={}", bookingId, payerId);

        Booking booking = bookingRepository.findByIdForPayment(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));

        // Hide bookings that belong to another user.
        if (!booking.getUser().getId().equals(payerId)) {
            throw new ResourceNotFoundException("Booking", bookingId);
        }

        if (booking.getStatus() != Booking.BookingStatus.PENDING) {
            throw new BusinessException(
                    "Can only process payment for PENDING bookings. " +
                    "Current status: " + booking.getStatus());
        }

        // Enforce the deadline even before the next expiry job runs.
        if (isPaymentWindowExpired(booking)) {
            throw new BusinessException(
                    "The payment window for this booking has expired. Please book again.");
        }

        // Reuse failed payment rows: the unique constraint allows only one per booking.
        Payment payment = paymentRepository.findByBookingId(bookingId).orElse(null);
        if (payment != null && payment.getStatus() == Payment.PaymentStatus.SUCCESS) {
            throw new ConflictException("Payment has already been processed for this booking.");
        }
        if (payment == null) {
            payment = Payment.builder().booking(booking).build();
        }

        payment.setAmount(booking.getTotalPrice());
        payment.setPaymentMethod(request.paymentMethod());
        payment.setProcessedAt(LocalDateTime.now());

        if (ThreadLocalRandom.current().nextDouble() < SUCCESS_RATE) {
            payment.setStatus(Payment.PaymentStatus.SUCCESS);
            payment.setFailureReason(null);
            booking.setStatus(Booking.BookingStatus.CONFIRMED);
            bookingRepository.save(booking);
            events.record(booking, BookingEventType.BOOKING_CONFIRMED);
            AfterCommit.run(() -> metrics.counter("courtly.payments", "result", "success").increment());
            log.info("Payment SUCCESS bookingId={} amount={}", bookingId, payment.getAmount());
        } else {
            payment.setStatus(Payment.PaymentStatus.FAILED);
            payment.setFailureReason("Card declined (simulated)");
            AfterCommit.run(() -> metrics.counter("courtly.payments", "result", "failed").increment());
            log.warn("Payment FAILED bookingId={}", bookingId);
        }

        return toResponse(paymentRepository.save(payment));
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPaymentByBookingId(UUID bookingId, AuthenticatedUser principal) {
        Booking booking = bookingRepository.findByIdWithDetails(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking", bookingId));

        if (!principal.canAccess(booking.getUser().getId())) {
            throw new ResourceNotFoundException("Booking", bookingId);
        }

        Payment payment = paymentRepository.findByBookingId(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No payment found for booking: " + bookingId));
        return toResponse(payment);
    }

    private boolean isPaymentWindowExpired(Booking booking) {
        return booking.getCreatedAt() != null
                && !clock.instant().isBefore(bookingProperties.payBy(booking.getCreatedAt()));
    }

    private PaymentResponse toResponse(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getBooking().getId(),
                payment.getAmount(),
                payment.getStatus().name(),
                payment.getPaymentMethod(),
                payment.getFailureReason(),
                payment.getCreatedAt(),
                payment.getProcessedAt()
        );
    }
}
