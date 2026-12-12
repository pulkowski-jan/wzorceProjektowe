package pl.edu.uj.student.wzorceprojektowe.reservation.util;

import org.springframework.stereotype.Component;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestValidationException;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Offer;
import pl.edu.uj.student.wzorceprojektowe.shared.model.OfferKind;
import pl.edu.uj.student.wzorceprojektowe.shared.model.SeatMode;

import java.util.HashMap;
import java.util.Map;

@Component
public class DerivativeDependencyValidator {

  private record ParentKind(String parentId, OfferKind kind) {}

  private static void requireSeatForEveryTicket(
      Map<String, Integer> quantities,
      Map<String, Offer> offers,
      Map<ParentKind, Integer> derivedTotals) {
    for (Offer offer : offers.values()) {
      if (offer.derivativeInfo() != null || offer.seatMode() != SeatMode.REQUIRED) {
        continue;
      }
      int tickets = quantities.get(offer.id());
      int seats = derivedTotals.getOrDefault(new ParentKind(offer.id(), OfferKind.SEAT), 0);
      if (seats != tickets) {
        throw new RequestValidationException(
            "Offer %s requires a seat for every ticket: %d ticket(s) but %d seat(s)"
                .formatted(offer.id(), tickets, seats));
      }
    }
  }

  public void validate(Map<String, Integer> quantities, Map<String, Offer> offers) {
    Map<ParentKind, Integer> derivedTotals = new HashMap<>();
    for (Offer offer : offers.values()) {
      if (offer.derivativeInfo() == null) {
        continue;
      }
      String parentId = offer.derivativeInfo().parentId();
      if (!quantities.containsKey(parentId)) {
        throw new RequestValidationException(
            "Offer %s requires its parent offer %s in the same reservation"
                .formatted(offer.id(), parentId));
      }
      derivedTotals.merge(
          new ParentKind(parentId, offer.kind()), quantities.get(offer.id()), Integer::sum);
    }
    requireSeatForEveryTicket(quantities, offers, derivedTotals);
    derivedTotals.forEach(
        (key, total) -> {
          int parentQuantity = quantities.get(key.parentId());
          if (total > parentQuantity) {
            throw new RequestValidationException(
                "Ordered %d %s offer(s) for parent offer %s but only %d of it"
                    .formatted(total, key.kind(), key.parentId(), parentQuantity));
          }
        });
  }
}