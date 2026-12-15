package pl.edu.uj.student.wzorceprojektowe.shared.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record OrderItem(
    String lineId,
    Offer offerSnapshot,
    int quantity,
    Instant timestamp,
    List<Participant> participants,
    ReservationStatus orderItemReservationStatus,
    List<String> seats,
    Money amount) {
  public OrderItem {
    participants = participants == null ? List.of() : List.copyOf(participants);
    orderItemReservationStatus =
        Objects.requireNonNullElse(orderItemReservationStatus, ReservationStatus.RESERVED);
    seats = seats == null ? List.of() : List.copyOf(seats);
    if (amount == null && offerSnapshot != null && offerSnapshot.price() != null) {
      amount = offerSnapshot.price().multiply(BigDecimal.valueOf(quantity));
    }
  }

  public OrderItem(
      String lineId,
      Offer offerSnapshot,
      int quantity,
      Instant timestamp,
      List<Participant> participants,
      ReservationStatus orderItemReservationStatus) {
    this(
        lineId, offerSnapshot, quantity, timestamp, participants, orderItemReservationStatus, null,
        null);
  }

  public OrderItem(
      String lineId,
      Offer offerSnapshot,
      int quantity,
      Instant timestamp,
      List<Participant> participants,
      ReservationStatus orderItemReservationStatus,
      List<String> seats) {
    this(
        lineId, offerSnapshot, quantity, timestamp, participants, orderItemReservationStatus,
        seats, null);
  }

  public OrderItem withParticipants(List<Participant> newParticipants) {
    return new OrderItem(
            lineId, offerSnapshot, quantity, timestamp, newParticipants, orderItemReservationStatus,
            seats, amount);
  }

  public OrderItem withAmount(Money newAmount) {
    return new OrderItem(
        lineId, offerSnapshot, quantity, timestamp, participants, orderItemReservationStatus,
        seats, newAmount);
  }
}
