package pl.edu.uj.student.wzorceprojektowe.shared.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record DerivativeInfo(String parentId, Discount discount, List<Seat> seats) {
  public DerivativeInfo {
    seats = seats == null ? null : Collections.unmodifiableList(new ArrayList<>(seats));
  }

  public OfferKind kind() {
    if (seats != null) {
      return OfferKind.SEAT;
    }
    return discount != null ? OfferKind.DISCOUNT : OfferKind.ADDON;
  }

  public DerivativeInfo withSeats(List<Seat> newSeats) {
    return new DerivativeInfo(parentId, discount, newSeats);
  }
}