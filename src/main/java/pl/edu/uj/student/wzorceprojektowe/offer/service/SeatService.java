package pl.edu.uj.student.wzorceprojektowe.offer.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import pl.edu.uj.student.wzorceprojektowe.offer.repository.SeatRepository;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestConflictException;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestValidationException;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Offer;
import pl.edu.uj.student.wzorceprojektowe.shared.model.OfferKind;

import java.util.*;

@Service
@RequiredArgsConstructor
public class SeatService {
  private final SeatRepository seats;

  public List<String> select(Offer offer, int quantity, List<String> labels, String lineId) {
    if (offer.kind() != OfferKind.SEAT) {
      if (!labels.isEmpty()) {
        throw new RequestValidationException(
            "Offer %s has no seats to choose from".formatted(offer.id()));
      }
      return List.of();
    }
    if (labels.size() != quantity) {
      throw new RequestValidationException(
          "Offer %s requires %d seat(s), one per ticket, but %d given"
              .formatted(offer.id(), quantity, labels.size()));
    }
    List<String> normalized = new ArrayList<>(labels.size());
    Set<String> seen = new HashSet<>();
    for (String label : labels) {
      if (!StringUtils.hasText(label)) {
        throw new RequestValidationException("Seat label must not be blank");
      }
      String stripped = label.strip();
      if (!seen.add(stripped)) {
        throw new RequestValidationException("Seat %s is selected twice".formatted(stripped));
      }
      normalized.add(stripped);
    }
    for (String label : normalized) {
      if (!seats.claim(offer.id(), label, lineId)) {
        throw new RequestConflictException(
            "Seat %s of offer %s is taken or does not exist".formatted(label, offer.id()));
      }
    }
    return List.copyOf(normalized);
  }

  public void release(Collection<String> lineIds) {
    seats.releaseByLineIds(lineIds);
  }
}