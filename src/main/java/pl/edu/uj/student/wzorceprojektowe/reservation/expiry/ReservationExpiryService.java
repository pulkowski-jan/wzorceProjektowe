package pl.edu.uj.student.wzorceprojektowe.reservation.expiry;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import pl.edu.uj.student.wzorceprojektowe.reservation.repository.ReservationRepository;
import pl.edu.uj.student.wzorceprojektowe.reservation.service.ReservationService;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.NotFoundException;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestConflictException;
import pl.edu.uj.student.wzorceprojektowe.shared.model.ReservationStatus;

import java.time.Duration;
import java.time.Instant;

@Slf4j
@Service
public class ReservationExpiryService {
  private final ReservationRepository repository;
  private final ReservationService reservationService;
  private final Duration paymentTimeout;

  public ReservationExpiryService(
      ReservationRepository repository,
      ReservationService reservationService,
      @Value("${reservation.payment-timeout:PT30M}") Duration paymentTimeout) {
    if (paymentTimeout.isNegative() || paymentTimeout.isZero()) {
      throw new IllegalArgumentException("reservation.payment-timeout must be positive");
    }
    this.repository = repository;
    this.reservationService = reservationService;
    this.paymentTimeout = paymentTimeout;
  }

  public int expireUnpaid(Instant now) {
    Instant cutoff = now.minus(paymentTimeout);
    int expired = 0;
    for (String id : repository.findUnpaidIdsCreatedBefore(cutoff)) {
      try {
        reservationService.changeItemsStatus(id, ReservationStatus.CANCELED);
        expired++;
      } catch (RequestConflictException | NotFoundException e) {
        log.debug("Reservation {} no longer needs expiring: {}", id, e.getMessage());
      } catch (RuntimeException e) {
        log.error("Could not expire reservation {}", id, e);
      }
    }
    return expired;
  }
}