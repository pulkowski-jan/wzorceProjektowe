package pl.edu.uj.student.wzorceprojektowe.offer.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pl.edu.uj.student.wzorceprojektowe.shared.model.*;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

@Repository
@RequiredArgsConstructor
public class OfferRepository {

  private static final String SELECT_BY_ID_TEMPLATE =
      """
          SELECT o.id, o.name, o.currency, o.amount, o.description, o.quantity, o.version,
                 o.participant_mode, o.seat_mode, o.parent_offer_id, o.discount_percent,
                 v.name AS vendor_name
          FROM offer o JOIN vendor v ON o.vendor_id = v.id
          WHERE o.id = ?
          """;
  private static final String SEARCH_TEMPLATE =
      """
          SELECT o.id, o.name, o.currency, o.amount, o.description, o.quantity, o.version,
                 o.participant_mode, o.seat_mode, o.parent_offer_id, o.discount_percent,
                 v.name AS vendor_name
          FROM offer o JOIN vendor v ON o.vendor_id = v.id
          WHERE o.name LIKE ? AND v.name LIKE ? AND o.quantity > 0
                              AND (? = '' OR o.parent_offer_id = ?)
          """;
  public static final String INSERT_TEMPLATE =
      "INSERT INTO offer(id, name, vendor_id, currency, amount, description, quantity, version, participant_mode, seat_mode, parent_offer_id, discount_percent) VALUES (?, ?, (SELECT id FROM vendor WHERE name = ?), ?, ?, ?, ?, 1, ?, ?, ?, ?)";
  public static final String ADD_QUANTITY_TEMPLATE =
      "UPDATE offer SET quantity = quantity + ?, version = version + 1 WHERE id = ?";
  public static final String UPDATE_TEMPLATE =
      "UPDATE offer SET name = ?, description = ?, amount = ?, currency = ?, quantity = ?, participant_mode = ?, version = ? WHERE id = ? AND version = ?";
  public static final String DELETE_TEMPLATE =
      """
          DELETE FROM offer
          WHERE id = ?
          RETURNING id, name, currency, amount, description, quantity, version, participant_mode,
                    seat_mode, parent_offer_id, discount_percent, 
                 (SELECT v.name FROM vendor v WHERE v.id = offer.vendor_id) AS vendor_name
          """;

  private static final String COUNT_DERIVED_TEMPLATE =
      "SELECT COUNT(*) FROM offer WHERE parent_offer_id = ?";

  private final JdbcTemplate jdbc;
  private final SeatRepository seats;

  public Optional<Offer> findById(String id) {
    try {
      Offer offer = jdbc.queryForObject(SELECT_BY_ID_TEMPLATE, this::mapOffer, id);
      return Optional.of(attachSeats(List.of(offer)).getFirst());
    } catch (EmptyResultDataAccessException e) {
      return Optional.empty();
    }
  }

  public List<Offer> search(String name, String vendorName) {
    return search(name, vendorName, "");
  }

  public List<Offer> search(String name, String vendorName, String parentId) {
    return attachSeats(
        jdbc.query(
            SEARCH_TEMPLATE,
            this::mapOffer,
            "%" + name + "%",
            "%" + vendorName + "%",
            parentId,
            parentId));
  }

  public boolean hasDerivedOffers(String offerId) {
    Integer count = jdbc.queryForObject(COUNT_DERIVED_TEMPLATE, Integer.class, offerId);
    return count != null && count > 0;
  }

  public Offer insert(Offer offer) {
    String offerId = UUID.randomUUID().toString();
    DerivativeInfo info = offer.derivativeInfo();
    jdbc.update(
        INSERT_TEMPLATE,
        offerId,
        offer.name(),
        offer.vendor().name(),
        offer.price().currency(),
        offer.price().getAmountAsString(),
        offer.description(),
        offer.quantity(),
        offer.participantMode().name(),
        offer.seatMode().name(),
        info == null ? null : info.parentId(),
        info == null || info.discount() == null
            ? null
            : info.discount().percentOff().toPlainString());
    DerivativeInfo stored = info;
    if (info != null && info.seats() != null) {
      List<String> labels = info.seats().stream().map(Seat::label).toList();
      seats.insertAll(offerId, info.parentId(), labels);
      stored = info.withSeats(labels.stream().map(label -> new Seat(label, true)).toList());
    }
    return new Offer(
        offerId,
        offer.name(),
        offer.vendor(),
        offer.price(),
        offer.description(),
        offer.quantity(),
        1,
        offer.participantMode(),
        stored,
        offer.seatMode());
  }

  public boolean addQuantity(String id, int amount) {
    return jdbc.update(ADD_QUANTITY_TEMPLATE, amount, id) == 1;
  }

  public Offer update(Offer offer) {
    int affectedRows = jdbc.update(
        UPDATE_TEMPLATE,
        offer.name(),
        offer.description(),
        offer.price().getAmountAsString(),
        offer.price().currency(),
        offer.quantity(),
        offer.participantMode().name(),
        offer.version() + 1,
        offer.id(),
        offer.version());
    if (affectedRows != 1) {
      throw new OptimisticLockingFailureException(
          "Concurrent offer change or was deletion detected for offer: " + offer.id());
    }
    return new Offer(
        offer.id(),
        offer.name(),
        offer.vendor(),
        offer.price(),
        offer.description(),
        offer.quantity(),
        offer.version() + 1,
        offer.participantMode(),
        offer.derivativeInfo(),
        offer.seatMode());
  }

  public Optional<Offer> deleteById(String offerId) {
    Optional<Offer> existing = findById(offerId);
    if (existing.isEmpty()) {
      return Optional.empty();
    }
    seats.deleteByOfferId(offerId);
    try {
      Offer deleted = jdbc.queryForObject(DELETE_TEMPLATE, this::mapOffer, offerId);
      return Optional.of(deleted.withDerivativeInfo(existing.get().derivativeInfo()));
    } catch (EmptyResultDataAccessException e) {
      return Optional.empty();
    }
  }

  private Offer mapOffer(ResultSet rs, int rowNum) throws SQLException {
    String parentId = rs.getString("parent_offer_id");
    DerivativeInfo info = null;
    if (parentId != null) {
      String percent = rs.getString("discount_percent");
      Discount discount = percent == null ? null : new Discount(new BigDecimal(percent));
      info = new DerivativeInfo(parentId, discount, null);
    }
    return new Offer(
        rs.getString("id"),
        rs.getString("name"),
        new Vendor(rs.getString("vendor_name")),
        new Money(rs.getString("currency"), rs.getString("amount")),
        rs.getString("description"),
        rs.getInt("quantity"),
        rs.getInt("version"),
        ParticipantMode.valueOf(rs.getString("participant_mode")),
        info,
        SeatMode.valueOf(rs.getString("seat_mode")));
  }

  private List<Offer> attachSeats(List<Offer> offers) {
    List<String> derivedIds =
        offers.stream().filter(offer -> offer.derivativeInfo() != null).map(Offer::id).toList();
    Map<String, List<Seat>> seatsByOffer = seats.findByOfferIds(derivedIds);
    if (seatsByOffer.isEmpty()) {
      return offers;
    }
    List<Offer> result = new ArrayList<>(offers.size());
    for (Offer offer : offers) {
      List<Seat> offerSeats = seatsByOffer.get(offer.id());
      result.add(
          offerSeats == null
              ? offer
              : offer.withDerivativeInfo(offer.derivativeInfo().withSeats(offerSeats)));
    }
    return result;
  }
}
