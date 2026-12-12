package pl.edu.uj.student.wzorceprojektowe.offer.model;

import pl.edu.uj.student.wzorceprojektowe.shared.model.Money;
import pl.edu.uj.student.wzorceprojektowe.shared.model.ParticipantMode;
import pl.edu.uj.student.wzorceprojektowe.shared.model.SeatMode;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Vendor;

/**
 * Partial update request for an offer. All fields except {@code id} are optional; absent fields are
 * left unchanged. {@code quantity} is {@link Integer} (boxed) so that an absent value can be
 * distinguished from an explicit {@code 0}.
 */
public record UpdateOfferRequest(
    String id, String name, Vendor vendor, Money price, String description, Integer quantity,
    ParticipantMode participantMode, SeatMode seatMode) {

  public UpdateOfferRequest(
      String id,
      String name,
      Vendor vendor,
      Money price,
      String description,
      Integer quantity,
      ParticipantMode participantMode) {
    this(id, name, vendor, price, description, quantity, participantMode, null);
  }

  public UpdateOfferRequest(
      String id,
      String name,
      Vendor vendor,
      Money price,
      String description,
      Integer quantity) {
    this(id, name, vendor, price, description, quantity, null, null);
  }
}
