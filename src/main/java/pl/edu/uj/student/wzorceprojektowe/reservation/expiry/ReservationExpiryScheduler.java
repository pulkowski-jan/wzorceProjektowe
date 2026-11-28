package pl.edu.uj.student.wzorceprojektowe.reservation.expiry;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Instant;

@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(
    name = "reservation.expiry.enabled",
    havingValue = "true",
    matchIfMissing = true)
@RequiredArgsConstructor
public class ReservationExpiryScheduler {
  private final ReservationExpiryService expiryService;

  @Scheduled(
      fixedDelayString = "${reservation.expiry.interval:PT2M}",
      initialDelayString = "${reservation.expiry.interval:PT2M}")
  public void expireUnpaidReservations() {
    int expired = expiryService.expireUnpaid(Instant.now());
    if (expired > 0) {
      log.info("Cancelled {} unpaid reservation(s) past the payment time limit", expired);
    }
  }
}
