package pl.edu.uj.student.wzorceprojektowe.shared.model;

public record Offer(
    String id, String name, Vendor vendor, Money price, String description, int quantity, Integer version,
    ParticipantMode participantMode, DerivativeInfo derivativeInfo, SeatMode seatMode) {

  public Offer {
    participantMode = participantMode == null ? ParticipantMode.NONE : participantMode;
    seatMode = seatMode == null ? SeatMode.NONE : seatMode;
  }

  public Offer(
      String id, String name, Vendor vendor, Money price, String description,
      int quantity, Integer version, ParticipantMode participantMode) {
    this(id, name, vendor, price, description, quantity, version, participantMode, null, null);
  }

  public Offer(
      String id, String name, Vendor vendor, Money price, String description,
      int quantity, Integer version) {
    this(id, name, vendor, price, description, quantity, version, ParticipantMode.NONE, null, null);
  }

  public Offer withDerivativeInfo(DerivativeInfo newInfo) {
    return new Offer(
        id, name, vendor, price, description, quantity, version, participantMode, newInfo, seatMode);
  }

  public OfferKind kind() {
    return derivativeInfo == null ? OfferKind.STANDALONE : derivativeInfo.kind();
  }

  public Offer asSnapshot() {
    if (derivativeInfo == null || derivativeInfo.seats() == null) {
      return this;
    }
    return new Offer(
        id, name, vendor, price, description, quantity, version, participantMode,
        derivativeInfo.withSeats(java.util.List.of()), seatMode);
  }
}
