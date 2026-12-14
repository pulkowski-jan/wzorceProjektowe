package pl.edu.uj.student.wzorceprojektowe.reservation.util;

import org.junit.jupiter.api.Test;
import pl.edu.uj.student.wzorceprojektowe.shared.model.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DiscountPricerTest {
  private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
  private final DiscountPricer pricer = new DiscountPricer();

  @Test
  void linesWithoutDiscountsKeepFullPrice() {
    var lines = List.of(line("l1", base("base", "100.00"), 2));

    assertThat(amounts(pricer.applyDiscounts(lines))).containsExactly("200.00");
  }

  @Test
  void aDiscountTakesItsPercentOffOneBaseTicketPerUnit() {
    var lines =
        List.of(
            line("l1", base("base", "100.00"), 2), line("l2", discount("d20", "base", "20"), 1));

    var priced = pricer.applyDiscounts(lines);

    assertThat(amounts(priced)).containsExactly("180.00", "0.00");
  }

  @Test
  void differentDiscountOffersLandOnDifferentTickets() {
    var lines =
        List.of(
            line("l1", base("base", "100.00"), 2),
            line("l2", discount("d10", "base", "10"), 1),
            line("l3", discount("d20", "base", "20"), 1));

    assertThat(amounts(pricer.applyDiscounts(lines))).containsExactly("170.00", "0.00", "0.00");
  }

  @Test
  void discountsSpreadOverSeveralLinesOfTheSameBaseOffer() {
    Offer base = base("base", "100.00");
    var lines =
        List.of(line("l1", base, 1), line("l2", base, 1), line("l3", discount("d50", "base", "50"), 2));

    assertThat(amounts(pricer.applyDiscounts(lines))).containsExactly("50.00", "50.00", "0.00");
  }

  @Test
  void eachDiscountedTicketIsRoundedToWholeCents() {
    var lines =
        List.of(line("l1", base("base", "0.99"), 3), line("l2", discount("d33", "base", "33"), 3));

    // 0.99 * 33% = 0.3267 -> 0.33 per ticket; 3 * 0.99 - 3 * 0.33 = 1.98
    assertThat(amounts(pricer.applyDiscounts(lines))).containsExactly("1.98", "0.00");
  }

  @Test
  void aFullDiscountMakesTheTicketFree() {
    var lines =
        List.of(line("l1", base("base", "100.00"), 1), line("l2", discount("free", "base", "100"), 1));

    assertThat(amounts(pricer.applyDiscounts(lines))).containsExactly("0.00", "0.00");
  }

  @Test
  void seatsAndAddonsAreNotDiscountedAndKeepTheirPrice() {
    Offer seatTier =
        new Offer("seat", "Seat", new Vendor("V"), new Money("PLN", "30.00"), "", 3, 1)
            .withDerivativeInfo(new DerivativeInfo("base", null, List.of(new Seat("1A", true))));
    var lines =
        List.of(
            line("l1", base("base", "100.00"), 1),
            line("l2", seatTier, 1),
            line("l3", discount("d10", "base", "10"), 1));

    assertThat(amounts(pricer.applyDiscounts(lines))).containsExactly("90.00", "30.00", "0.00");
  }

  @Test
  void aCancelledDiscountLineTakesNothingOffAndAnOldReductionIsUndone() {
    OrderItem reduced = line("l1", base("base", "100.00"), 2).withAmount(new Money("PLN", "180.00"));
    OrderItem cancelledDiscount = cancelled("l2", discount("d20", "base", "20"), 1);

    var priced = pricer.applyDiscounts(List.of(reduced, cancelledDiscount));

    assertThat(amounts(priced)).containsExactly("200.00", "0.00");
  }

  @Test
  void aCancelledBaseLineIsLeftAloneAndTheDiscountLandsOnAnActiveOne() {
    Offer base = base("base", "100.00");
    var lines =
        List.of(
            cancelled("l1", base, 1), line("l2", base, 1), line("l3", discount("d50", "base", "50"), 1));

    assertThat(amounts(pricer.applyDiscounts(lines))).containsExactly("100.00", "50.00", "0.00");
  }

  private static List<String> amounts(List<OrderItem> lines) {
    return lines.stream().map(line -> line.amount().getAmountAsString()).toList();
  }

  private static OrderItem line(String lineId, Offer offer, int quantity) {
    return new OrderItem(lineId, offer, quantity, NOW, List.of(), ReservationStatus.RESERVED);
  }

  private static OrderItem cancelled(String lineId, Offer offer, int quantity) {
    return new OrderItem(lineId, offer, quantity, NOW, List.of(), ReservationStatus.CANCELED);
  }

  private static Offer base(String id, String price) {
    return new Offer(id, "Concert", new Vendor("V"), new Money("PLN", price), "", 10, 1);
  }

  private static Offer discount(String id, String parent, String percent) {
    return new Offer(id, "Discount", new Vendor("V"), new Money("PLN", "0"), "", 10, 1)
        .withDerivativeInfo(new DerivativeInfo(parent, new Discount(new BigDecimal(percent)), null));
  }
}