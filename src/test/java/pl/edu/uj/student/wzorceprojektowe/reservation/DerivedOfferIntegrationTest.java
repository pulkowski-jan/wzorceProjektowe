package pl.edu.uj.student.wzorceprojektowe.reservation;

import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import pl.edu.uj.student.wzorceprojektowe.payment.controller.PaymentController;
import pl.edu.uj.student.wzorceprojektowe.payment.model.PaymentResult;
import pl.edu.uj.student.wzorceprojektowe.shared.model.BlikPaymentDetails;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Payment;
import pl.edu.uj.student.wzorceprojektowe.shared.model.PaymentDetails;
import pl.edu.uj.student.wzorceprojektowe.shared.model.PaymentMethod;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Derived offers (seat tiers, discounts, add-ons) over real HTTP and SQLite.
 */
@SpringBootTest(
    properties = {
        "spring.datasource.url=jdbc:sqlite:build/derived-test-${random.uuid}.db",
        "spring.datasource.hikari.connection-init-sql=PRAGMA foreign_keys = ON",
        "spring.datasource.hikari.data-source-properties.busy_timeout=10000",
        "spring.datasource.hikari.maximum-pool-size=4"
    })
class DerivedOfferIntegrationTest {
  @Autowired
  private WebApplicationContext context;
  @Autowired
  private JdbcTemplate jdbc;
  @Autowired
  private JsonMapper mapper;
  @Autowired
  private PaymentController payments;
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    mvc = MockMvcBuilders.webAppContextSetup(context).build();
    jdbc.update("DELETE FROM payment");
    jdbc.update("DELETE FROM reservation");
    jdbc.update("DELETE FROM client");
    jdbc.update("DELETE FROM seat");
    jdbc.update("DELETE FROM offer");
    jdbc.update("DELETE FROM vendor");
  }

  @Test
  void seatTierStockIsItsNumberOfSeatsAndSeatsStartFree() throws Exception {
    String base = createSeatedBase(5);
    JsonNode tier = createSeatTier(base, "1A", "2A", "3A");

    assertThat(tier.get("quantity").asInt()).isEqualTo(3);
    JsonNode seats = response(get("/offer/{id}", tier.get("id").asString()), null, 200)
        .get("derivativeInfo").get("seats");
    assertThat(seats).hasSize(3);
    for (JsonNode seat : seats) {
      assertThat(seat.get("available").asBoolean()).isTrue();
    }
  }

  @Test
  void derivedOfferNeedsAnExistingParentOfTheSameVendorThatIsNotDerived() throws Exception {
    String base = createBase(5);
    response(post("/offer/create"), derived("missing", "\"discount\":{\"percentOff\":\"10\"}", 0, "Vendor"), 404);
    response(post("/offer/create"), derived(base, "\"discount\":{\"percentOff\":\"10\"}", 0, "Other vendor"), 400);

    String discount = createDiscount(base, "10");
    response(post("/offer/create"), derived(discount, "\"discount\":{\"percentOff\":\"10\"}", 0, "Vendor"), 400);
    assertThat(count("offer")).isEqualTo(2);
  }

  @Test
  void rejectsMalformedDerivedOffers() throws Exception {
    String base = createBase(5);
    response(post("/offer/create"), derived(base, "\"discount\":{\"percentOff\":\"0\"}", 0, "Vendor"), 400);
    response(post("/offer/create"), derived(base, "\"discount\":{\"percentOff\":\"101\"}", 0, "Vendor"), 400);
    response(post("/offer/create"), derived(base, "\"seats\":[]", 0, "Vendor"), 400);
    response(post("/offer/create"), derived(base, "\"seats\":[{\"label\":\"1A\"},{\"label\":\"1A\"}]", 0, "Vendor"), 400);
    response(post("/offer/create"), derived(base, "\"seats\":[{\"label\":\"  \"}]", 0, "Vendor"), 400);
    assertThat(count("offer")).isEqualTo(1);
    assertThat(count("seat")).isZero();
  }

  @Test
  void aSeatLabelExistsOncePerParentAcrossTiers() throws Exception {
    String base = createSeatedBase(5);
    createSeatTier(base, "1A");
    response(post("/offer/create"), derived(base, "\"seats\":[{\"label\":\"1A\"}]", 0, "Vendor"), 409);
    assertThat(count("offer")).isEqualTo(2);
    assertThat(count("seat")).isEqualTo(1);
  }

  @Test
  void derivedLineNeedsItsParentInTheSameReservationAndNotMoreThanIt() throws Exception {
    String base = createBase(5);
    String discount = createDiscount(base, "20");
    String client = createClient();

    response(post("/reservations"), basket(client, item(discount, 1)), 400);
    response(post("/reservations"), basket(client, item(base, 1) + "," + item(discount, 2)), 400);
    assertThat(stock(base)).isEqualTo(5);
    assertThat(stock(discount)).isEqualTo(5);
    assertThat(count("reservation")).isZero();

    response(post("/reservations"), basket(client, item(base, 2) + "," + item(discount, 2)), 200);
    assertThat(stock(base)).isEqualTo(3);
  }

  @Test
  void seatsAreChosenPerTicketAndTakenSeatsRollEverythingBack() throws Exception {
    String base = createSeatedBase(5);
    String tier = createSeatTier(base, "1A", "2A", "3A").get("id").asString();
    String client = createClient();

    response(post("/reservations"), basket(client, item(base, 2) + "," + seatItem(tier, 2, "1A")), 400);
    response(post("/reservations"), basket(client, item(base, 2) + "," + seatItem(tier, 2, "1A", "1A")), 400);
    response(post("/reservations"), basket(client, item(base, 2) + "," + item(tier, 2)), 400);
    response(post("/reservations"), basket(client, item(base, 1) + "," + seatItem(tier, 1, "9Z")), 409);
    assertThat(stock(base)).isEqualTo(5);
    assertThat(stock(tier)).isEqualTo(3);

    JsonNode reserved =
        response(post("/reservations"), basket(client, item(base, 2) + "," + seatItem(tier, 2, "1A", "2A")), 200);
    assertThat(stock(tier)).isEqualTo(1);
    assertThat(seatsOfLine(reserved, tier)).containsExactly("1A", "2A");
    assertThat(availability(tier)).containsEntry("1A", false).containsEntry("2A", false).containsEntry("3A", true);

    // 1A is taken: the second reservation fails as a whole, including the base ticket
    response(post("/reservations"), basket(client, item(base, 1) + "," + seatItem(tier, 1, "1A")), 409);
    assertThat(stock(base)).isEqualTo(3);
    assertThat(stock(tier)).isEqualTo(1);
  }

  @Test
  void cancellingGivesSeatsBackAndTheyCanBeBookedAgain() throws Exception {
    String base = createSeatedBase(5);
    String tier = createSeatTier(base, "1A", "2A").get("id").asString();
    String client = createClient();
    String id =
        response(post("/reservations"), basket(client, item(base, 2) + "," + seatItem(tier, 2, "1A", "2A")), 200)
            .get("id").asString();

    response(post("/reservations/{id}/cancel", id), null, 200);

    assertThat(availability(tier)).containsEntry("1A", true).containsEntry("2A", true);
    assertThat(stock(tier)).isEqualTo(2);
    assertThat(stock(base)).isEqualTo(5);
    response(post("/reservations"), basket(client, item(base, 1) + "," + seatItem(tier, 1, "1A")), 200);
  }

  @Test
  void deletingABaseOfferDeletesItsDerivedOffersAndTheirSeats() throws Exception {
    String base = createSeatedBase(5);
    String discount = createDiscount(base, "10");
    String tier = createSeatTier(base, "1A", "2A").get("id").asString();
    String other = createBase(5);

    response(delete("/offer/{id}", base), null, 200);

    response(get("/offer/{id}", discount), null, 404);
    response(get("/offer/{id}", tier), null, 404);
    response(get("/offer/{id}", base), null, 404);
    assertThat(count("seat")).isZero();
    assertThat(count("offer")).isEqualTo(1);
    assertThat(stock(other)).isEqualTo(5);
  }

  @Test
  void deletingADerivedOfferLeavesItsBaseOffer() throws Exception {
    String base = createBase(5);
    String discount = createDiscount(base, "10");

    response(delete("/offer/{id}", discount), null, 200);

    assertThat(stock(base)).isEqualTo(5);
  }

  @Test
  void deletingASeatTierDeletesItsSeats() throws Exception {
    String base = createSeatedBase(5);
    String tier = createSeatTier(base, "1A", "2A").get("id").asString();

    response(delete("/offer/{id}", tier), null, 200);

    assertThat(count("seat")).isZero();
    createSeatTier(base, "1A");
  }

  @Test
  void seatTierStockCannotBeEditedByHand() throws Exception {
    String base = createSeatedBase(5);
    String tier = createSeatTier(base, "1A", "2A").get("id").asString();

    response(post("/offer/update"), "{\"id\":\"" + tier + "\",\"quantity\":10}", 400);
    assertThat(stock(tier)).isEqualTo(2);
  }

  @Test
  void searchByParentListsDerivedOffersWithSeats() throws Exception {
    String base = createSeatedBase(5);
    String tier = createSeatTier(base, "1A").get("id").asString();
    createDiscount(base, "10");

    JsonNode found = response(get("/offer/search").param("parentId", base), null, 200);

    assertThat(found).hasSize(2);
    assertThat(found.toString()).contains(tier).contains("\"label\":\"1A\"");
  }

  @Test
  void aSeatCanBeReservedTogetherWithADiscountInOneReservation() throws Exception {
    String base = createSeatedBase(5);
    String discount = createDiscount(base, "20");
    String tier = createSeatTier(base, "1A", "2A", "3A").get("id").asString();
    String client = createClient();

    JsonNode reserved =
        response(
            post("/reservations"),
            basket(
                client,
                item(base, 2) + "," + item(discount, 1) + "," + seatItem(tier, 2, "1A", "3A")),
            200);

    assertThat(reserved.get("items")).hasSize(3);
    assertThat(seatsOfLine(reserved, tier)).containsExactly("1A", "3A");
    assertThat(seatsOfLine(reserved, discount)).isEmpty();
    assertThat(seatsOfLine(reserved, base)).isEmpty();
    assertThat(stock(base)).isEqualTo(3);
    assertThat(stock(discount)).isEqualTo(4);
    assertThat(stock(tier)).isEqualTo(1);

    response(post("/reservations/{id}/cancel", reserved.get("id").asString()), null, 200);
    assertThat(stock(base)).isEqualTo(5);
    assertThat(stock(discount)).isEqualTo(5);
    assertThat(stock(tier)).isEqualTo(3);
    assertThat(availability(tier)).containsOnlyKeys("1A", "2A", "3A").containsValues(true, true, true);
  }

  @Test
  void offersTellWhetherTheyNeedSeats() throws Exception {
    String base = createSeatedBase(5);
    String discount = createDiscount(base, "20");
    String tier = createSeatTier(base, "1A").get("id").asString();

    assertThat(response(get("/offer/{id}", base), null, 200).get("derivativeInfo").isNull()).isTrue();
    assertThat(
        response(get("/offer/{id}", discount), null, 200).get("derivativeInfo").get("seats").isNull())
        .isTrue();
    assertThat(response(get("/offer/{id}", tier), null, 200).get("derivativeInfo").get("seats"))
        .hasSize(1);
  }

  @Test
  void seatOfferRequiresSeatsAndOtherOffersRefuseThem() throws Exception {
    String seated = createSeatedBase(5);
    String tier = createSeatTier(seated, "1A", "2A").get("id").asString();
    String plain = createBase(5);
    String discount = createDiscount(plain, "20");
    String client = createClient();

    // seat tier without seats
    response(post("/reservations"), basket(client, item(seated, 1) + "," + item(tier, 1)), 400);
    // seats on an offer that has none
    response(post("/reservations"), basket(client, seatItem(plain, 1, "1A")), 400);
    response(post("/reservations"), basket(client, item(plain, 1) + "," + seatItem(discount, 1, "1A")), 400);

    assertThat(count("reservation")).isZero();
    assertThat(stock(seated)).isEqualTo(5);
    assertThat(stock(plain)).isEqualTo(5);
    assertThat(stock(discount)).isEqualTo(5);
    assertThat(stock(tier)).isEqualTo(2);
    assertThat(availability(tier)).containsValues(true, true);
  }

  @Test
  void racingReservationsOfOneSeatWithADiscountLetExactlyOneWin() throws Exception {
    int callers = 5; // createDiscount stocks 5, so every caller could get a discount ticket
    String base = createSeatedBase(callers);
    String discount = createDiscount(base, "20");
    String tier = createSeatTier(base, "1A", "2A", "3A").get("id").asString();
    String client = createClient();
    String body =
        basket(client, item(base, 1) + "," + item(discount, 1) + "," + seatItem(tier, 1, "1A"));

    List<Integer> statuses = postConcurrently(java.util.Collections.nCopies(callers, body));

    assertThat(statuses.stream().filter(code -> code == 200)).hasSize(1);
    assertThat(statuses.stream().filter(code -> code == 409)).hasSize(callers - 1);
    assertThat(count("reservation")).isEqualTo(1);
    // losers rolled back everything: only the winner's tickets are gone
    assertThat(stock(base)).isEqualTo(callers - 1);
    assertThat(stock(discount)).isEqualTo(callers - 1);
    assertThat(stock(tier)).isEqualTo(2);
    assertThat(availability(tier)).containsEntry("1A", false).containsEntry("2A", true).containsEntry("3A", true);
  }

  @Test
  void racingReservationsNeverShareASeatAndEverySeatEndsUpWithOneLine() throws Exception {
    String base = createSeatedBase(20);
    String tier = createSeatTier(base, "1A", "2A", "3A").get("id").asString();
    String client = createClient();
    List<String> bodies = new java.util.ArrayList<>();
    for (String seat : List.of("1A", "2A", "3A")) {
      for (int i = 0; i < 3; i++) {
        bodies.add(basket(client, item(base, 1) + "," + seatItem(tier, 1, seat)));
      }
    }

    List<Integer> statuses = postConcurrently(bodies);

    assertThat(statuses.stream().filter(code -> code == 200)).hasSize(3);
    assertThat(statuses.stream().filter(code -> code == 409)).hasSize(6);
    assertThat(count("reservation")).isEqualTo(3);
    assertThat(stock(tier)).isZero();
    assertThat(stock(base)).isEqualTo(17);
    assertThat(availability(tier)).containsValues(false, false, false);
    assertThat(
        jdbc.queryForObject(
            "SELECT COUNT(DISTINCT line_id) FROM seat WHERE line_id IS NOT NULL", Integer.class))
        .isEqualTo(3);
  }

  @Test
  void requiredSeatsMeanEveryTicketNeedsExactlyOneSeat() throws Exception {
    String base = createSeatedBase(5);
    String tier = createSeatTier(base, "1A", "2A", "3A").get("id").asString();
    String client = createClient();

    response(post("/reservations"), basket(client, item(base, 2)), 400);
    response(post("/reservations"), basket(client, item(base, 2) + "," + seatItem(tier, 1, "1A")), 400);
    response(post("/reservations"), basket(client, item(base, 1) + "," + seatItem(tier, 2, "1A", "2A")), 400);
    assertThat(count("reservation")).isZero();
    assertThat(stock(base)).isEqualTo(5);
    assertThat(stock(tier)).isEqualTo(3);

    response(post("/reservations"), basket(client, item(base, 2) + "," + seatItem(tier, 2, "1A", "2A")), 200);
    assertThat(stock(base)).isEqualTo(3);
  }

  @Test
  void ticketsWithRequiredSeatsMaySpanSeveralSeatTiers() throws Exception {
    String base = createSeatedBase(5);
    String cheap = createSeatTier(base, "1A", "2A").get("id").asString();
    String expensive = createSeatTier(base, "1B", "2B").get("id").asString();
    String client = createClient();

    response(
        post("/reservations"),
        basket(client, item(base, 2) + "," + seatItem(cheap, 1, "2A") + "," + seatItem(expensive, 1, "1B")),
        200);

    assertThat(stock(cheap)).isEqualTo(1);
    assertThat(stock(expensive)).isEqualTo(1);
  }

  @Test
  void offerWithoutSeatsSellsFreelyUntilOutOfStockAndHasNoSeatTiers() throws Exception {
    String base = createBase(3);
    String client = createClient();

    response(post("/offer/create"), derived(base, "\"seats\":[{\"label\":\"1A\"}]", 0, "Vendor"), 400);
    assertThat(count("seat")).isZero();

    response(post("/reservations"), basket(client, item(base, 3)), 200);
    response(post("/reservations"), basket(client, item(base, 1)), 409);
    assertThat(stock(base)).isZero();
  }

  @Test
  void seatModeIsFixedAtCreationAndOnlyForBaseOffers() throws Exception {
    String plain = createBase(5);
    String seated = createSeatedBase(5);

    assertThat(response(get("/offer/{id}", plain), null, 200).get("seatMode").asString()).isEqualTo("NONE");
    assertThat(response(get("/offer/{id}", seated), null, 200).get("seatMode").asString()).isEqualTo("REQUIRED");

    response(post("/offer/update"), "{\"id\":\"" + plain + "\",\"seatMode\":\"REQUIRED\"}", 400);
    response(post("/offer/update"), "{\"id\":\"" + seated + "\",\"seatMode\":\"NONE\"}", 400);
    response(post("/offer/update"), "{\"id\":\"" + seated + "\",\"seatMode\":\"REQUIRED\",\"quantity\":6}", 200);
    assertThat(response(get("/offer/{id}", seated), null, 200).get("seatMode").asString()).isEqualTo("REQUIRED");

    response(
        post("/offer/create"),
        derived(plain, "\"discount\":{\"percentOff\":\"10\"}", 5, "Vendor")
            .replace("\"quantity\"", "\"seatMode\":\"REQUIRED\",\"quantity\""),
        400);
  }

  @Test
  void aTicketGetsAtMostOneDiscount() throws Exception {
    String base = createBase(2);
    String tenOff = createDiscount(base, "10");
    String twentyOff = createDiscount(base, "20");
    String client = createClient();

    // three discount tickets for two base tickets would stack two discounts on one ticket
    response(post("/reservations"), basket(client, item(base, 2) + "," + item(tenOff, 1) + "," + item(twentyOff, 2)), 400);
    response(post("/reservations"), basket(client, item(base, 2) + "," + item(tenOff, 2) + "," + item(twentyOff, 1)), 400);
    assertThat(count("reservation")).isZero();

    // one discount per ticket, mixing the two discount offers, is fine
    response(post("/reservations"), basket(client, item(base, 2) + "," + item(tenOff, 1) + "," + item(twentyOff, 1)), 200);
    // a discount cannot hang off another discount
    response(post("/offer/create"), derived(tenOff, "\"discount\":{\"percentOff\":\"5\"}", 5, "Vendor"), 400);
  }

  @Test
  void reservationTotalAndPaymentUseTheDiscountedAmount() throws Exception {
    String base = createBase(5);
    String tenOff = createDiscount(base, "10");
    String twentyOff = createDiscount(base, "20");
    String client = createClient();
    JsonNode reserved =
        response(
            post("/reservations"),
            basket(client, item(base, 2) + "," + item(tenOff, 1) + "," + item(twentyOff, 1)),
            200);
    String id = reserved.get("id").asString();

    // 2 x 100.00, minus 10% of one ticket and 20% of the other
    assertThat(lineAmount(reserved, base)).isEqualTo("170.00");
    assertThat(lineAmount(reserved, tenOff)).isEqualTo("0.00");
    assertThat(lineAmount(response(get("/reservations/{id}", id), null, 200), base))
        .isEqualTo("170.00");

    for (String wrong : List.of("200.00", "180.00", "169.99")) {
      assertThat(pay(id, wrong).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }
    assertThat(count("payment")).isZero();
    assertThat(pay(id, "170.00").getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response(get("/reservations/{id}", id), null, 200).get("status").asString())
        .isEqualTo("PAID");
  }

  @Test
  void seatsAddUpWithDiscountsInTheReservationTotal() throws Exception {
    String base = createSeatedBase(5);
    String discount = createDiscount(base, "50");
    JsonNode seatTier =
        response(
            post("/offer/create"),
            """
                {"name":"Front row","vendor":{"name":"Vendor"},
                 "price":{"amount":"30","currency":"PLN"},"quantity":0,
                 "derivativeInfo":{"parentId":"%s","seats":[{"label":"1A"},{"label":"2A"}]}}
                """.formatted(base),
            200);
    String tier = seatTier.get("id").asString();
    String client = createClient();

    JsonNode reserved =
        response(
            post("/reservations"),
            basket(client, item(base, 2) + "," + item(discount, 1) + "," + seatItem(tier, 2, "1A", "2A")),
            200);

    // tickets: 100 + 50 (half off), seats: 2 x 30
    assertThat(lineAmount(reserved, base)).isEqualTo("150.00");
    assertThat(lineAmount(reserved, tier)).isEqualTo("60.00");
    assertThat(pay(reserved.get("id").asString(), "210.00").getStatusCode()).isEqualTo(HttpStatus.OK);
  }

  @Test
  void cancellingABaseLineCancelsItsDerivedLinesAndGivesEverythingBack() throws Exception {
    String base = createSeatedBase(5);
    String discount = createDiscount(base, "20");
    String tier = createSeatTier(base, "1A", "2A", "3A").get("id").asString();
    String client = createClient();
    JsonNode reserved =
        response(
            post("/reservations"),
            basket(client, item(base, 2) + "," + item(discount, 1) + "," + seatItem(tier, 2, "1A", "2A")),
            200);

    JsonNode cancelled = cancelLine(reserved, base, 200);

    assertThat(lineStatus(cancelled, base)).isEqualTo("CANCELED");
    assertThat(lineStatus(cancelled, discount)).isEqualTo("CANCELED");
    assertThat(lineStatus(cancelled, tier)).isEqualTo("CANCELED");
    assertThat(cancelled.get("status").asString()).isEqualTo("CANCELED");
    assertThat(stock(base)).isEqualTo(5);
    assertThat(stock(discount)).isEqualTo(5);
    assertThat(stock(tier)).isEqualTo(3);
    assertThat(availability(tier)).containsValues(true, true, true);
  }

  @Test
  void cancellingTheDiscountLineRestoresTheBasePrice() throws Exception {
    String base = createBase(5);
    String discount = createDiscount(base, "20");
    String client = createClient();
    JsonNode reserved =
        response(post("/reservations"), basket(client, item(base, 2) + "," + item(discount, 1)), 200);
    assertThat(lineAmount(reserved, base)).isEqualTo("180.00");

    JsonNode cancelled = cancelLine(reserved, discount, 200);

    assertThat(lineAmount(cancelled, base)).isEqualTo("200.00");
    assertThat(lineStatus(cancelled, base)).isEqualTo("RESERVED");
    assertThat(lineStatus(cancelled, discount)).isEqualTo("CANCELED");
    assertThat(cancelled.get("status").asString()).isEqualTo("RESERVED");
    assertThat(stock(discount)).isEqualTo(5);
    assertThat(stock(base)).isEqualTo(3);
    String id = cancelled.get("id").asString();
    assertThat(pay(id, "180.00").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(pay(id, "200.00").getStatusCode()).isEqualTo(HttpStatus.OK);
  }

  @Test
  void anAddonLineCanBeCancelledAloneAndItsPriceLeavesTheTotal() throws Exception {
    String base = createBase(5);
    String addon =
        response(
            post("/offer/create"),
            """
                {"name":"Parking","vendor":{"name":"Vendor"},
                 "price":{"amount":"5","currency":"PLN"},"quantity":5,
                 "derivativeInfo":{"parentId":"%s"}}
                """.formatted(base),
            200)
            .get("id").asString();
    String client = createClient();
    JsonNode reserved =
        response(post("/reservations"), basket(client, item(base, 2) + "," + item(addon, 2)), 200);

    JsonNode cancelled = cancelLine(reserved, addon, 200);

    assertThat(lineStatus(cancelled, addon)).isEqualTo("CANCELED");
    assertThat(lineStatus(cancelled, base)).isEqualTo("RESERVED");
    assertThat(stock(addon)).isEqualTo(5);
    assertThat(pay(cancelled.get("id").asString(), "200.00").getStatusCode()).isEqualTo(HttpStatus.OK);
  }

  @Test
  void aSeatLineOfAnOfferThatRequiresSeatsCannotBeCancelledAlone() throws Exception {
    String base = createSeatedBase(5);
    String tier = createSeatTier(base, "1A", "2A", "3A").get("id").asString();
    String client = createClient();
    JsonNode reserved =
        response(post("/reservations"), basket(client, item(base, 2) + "," + seatItem(tier, 2, "1A", "2A")), 200);

    cancelLine(reserved, tier, 409);

    JsonNode after = response(get("/reservations/{id}", reserved.get("id").asString()), null, 200);
    assertThat(lineStatus(after, tier)).isEqualTo("RESERVED");
    assertThat(lineStatus(after, base)).isEqualTo("RESERVED");
    assertThat(stock(tier)).isEqualTo(1);
    assertThat(availability(tier)).containsEntry("1A", false).containsEntry("2A", false);
  }

  @Test
  void aBaseLineCanOnlyBeCancelledWhileTheRestOfTheReservationStaysValid() throws Exception {
    String base = createBase(5);
    String discount = createDiscount(base, "50");
    String client = createClient();
    JsonNode reserved =
        response(
            post("/reservations"),
            basket(client, item(base, 1) + "," + item(base, 1) + "," + item(discount, 2)),
            200);
    String id = reserved.get("id").asString();
    String firstBaseLine = reserved.get("items").get(0).get("lineId").asString();

    response(post("/reservations/{id}/items/{lineId}/cancel", id, firstBaseLine), null, 409);
    assertThat(stock(base)).isEqualTo(3);

    JsonNode withoutDiscounts = cancelLine(reserved, discount, 200);
    assertThat(withoutDiscounts.get("items").get(0).get("amount").get("amount").asString()).isEqualTo("100.00");

    JsonNode withOneBaseLeft =
        response(post("/reservations/{id}/items/{lineId}/cancel", id, firstBaseLine), null, 200);
    assertThat(withOneBaseLeft.get("status").asString()).isEqualTo("RESERVED");
    assertThat(stock(base)).isEqualTo(4);
    assertThat(pay(id, "100.00").getStatusCode()).isEqualTo(HttpStatus.OK);
  }

  @Test
  void cancellingALineRejectsUnknownAndAlreadyCancelledAndPaidLines() throws Exception {
    String base = createBase(5);
    String client = createClient();
    JsonNode reserved = response(post("/reservations"), basket(client, item(base, 1)), 200);
    String id = reserved.get("id").asString();
    String lineId = reserved.get("items").get(0).get("lineId").asString();

    response(post("/reservations/{id}/items/{lineId}/cancel", id, "missing"), null, 404);
    response(post("/reservations/{id}/items/{lineId}/cancel", "missing", lineId), null, 404);
    response(post("/reservations/{id}/items/{lineId}/cancel", id, lineId), null, 200);
    response(post("/reservations/{id}/items/{lineId}/cancel", id, lineId), null, 409);
    assertThat(stock(base)).isEqualTo(5);

    JsonNode second = response(post("/reservations"), basket(client, item(base, 1)), 200);
    assertThat(pay(second.get("id").asString(), "100.00").getStatusCode()).isEqualTo(HttpStatus.OK);
    response(
        post(
            "/reservations/{id}/items/{lineId}/cancel",
            second.get("id").asString(),
            second.get("items").get(0).get("lineId").asString()),
        null,
        409);
  }

  @Test
  void racingLineAndReservationCancelsGiveTicketsBackExactlyOnce() throws Exception {
    String base = createBase(5);
    String discount = createDiscount(base, "10");
    String client = createClient();
    JsonNode reserved =
        response(post("/reservations"), basket(client, item(base, 1) + "," + item(discount, 1)), 200);
    String id = reserved.get("id").asString();
    String baseLine = lineId(reserved, base);
    List<MockHttpServletRequestBuilder> requests = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      requests.add(post("/reservations/{id}/cancel", id));
      requests.add(post("/reservations/{id}/items/{lineId}/cancel", id, baseLine));
    }

    List<Integer> statuses = runConcurrently(requests);

    assertThat(statuses).allMatch(code -> code == 200 || code == 409);
    assertThat(statuses.stream().filter(code -> code == 200)).hasSize(1);
    assertThat(stock(base)).isEqualTo(5);
    assertThat(stock(discount)).isEqualTo(5);
    assertThat(response(get("/reservations/{id}", id), null, 200).get("status").asString())
        .isEqualTo("CANCELED");
  }

  @Test
  void aPartlyCancelledReservationCanBeCancelledAsAWholeAndPaidForTheRest() throws Exception {
    String base = createBase(5);
    String discount = createDiscount(base, "20");
    String client = createClient();
    JsonNode first =
        response(post("/reservations"), basket(client, item(base, 2) + "," + item(discount, 1)), 200);
    JsonNode second =
        response(post("/reservations"), basket(client, item(base, 1) + "," + item(discount, 1)), 200);
    cancelLine(first, discount, 200);
    cancelLine(second, discount, 200);

    JsonNode cancelled =
        response(post("/reservations/{id}/cancel", first.get("id").asString()), null, 200);

    assertThat(cancelled.get("status").asString()).isEqualTo("CANCELED");
    assertThat(lineStatus(cancelled, base)).isEqualTo("CANCELED");
    assertThat(stock(base)).isEqualTo(4);
    assertThat(stock(discount)).isEqualTo(5);

    assertThat(pay(second.get("id").asString(), "100.00").getStatusCode()).isEqualTo(HttpStatus.OK);
    JsonNode paid = response(get("/reservations/{id}", second.get("id").asString()), null, 200);
    assertThat(paid.get("status").asString()).isEqualTo("PAID");
    assertThat(lineStatus(paid, base)).isEqualTo("PAID");
    assertThat(lineStatus(paid, discount)).isEqualTo("CANCELED");
  }

  // ---------------------------------------------------------------- helpers

  /**
   * Base offer that sells freely: no seats.
   */
  private String createBase(int quantity) throws Exception {
    return createBase(quantity, "NONE");
  }

  /**
   * Base offer that sells only with a seat per ticket.
   */
  private String createSeatedBase(int quantity) throws Exception {
    return createBase(quantity, "REQUIRED");
  }

  private String createBase(int quantity, String seatMode) throws Exception {
    return response(
        post("/offer/create"),
        """
            {"name":"Concert","vendor":{"name":"Vendor"},"seatMode":"%s",
             "price":{"amount":"100","currency":"PLN"},"quantity":%d}
            """.formatted(seatMode, quantity),
        200)
        .get("id").asString();
  }

  private JsonNode createSeatTier(String parent, String... labels) throws Exception {
    String seats =
        java.util.Arrays.stream(labels)
            .map(label -> "{\"label\":\"" + label + "\"}")
            .collect(java.util.stream.Collectors.joining(","));
    return response(
        post("/offer/create"), derived(parent, "\"seats\":[" + seats + "]", 0, "Vendor"), 200);
  }

  private static String derived(String parent, String shape, int quantity, String vendor) {
    return """
        {"name":"Derived","vendor":{"name":"%s"},
         "price":{"amount":"0","currency":"PLN"},"quantity":%d,
         "derivativeInfo":{"parentId":"%s",%s}}
        """.formatted(vendor, quantity, parent, shape);
  }

  private String createDiscount(String parent, String percent) throws Exception {
    return response(
        post("/offer/create"),
        derived(parent, "\"discount\":{\"percentOff\":\"" + percent + "\"}", 5, "Vendor"),
        200)
        .get("id").asString();
  }

  private List<Integer> postConcurrently(List<String> bodies) throws Exception {
    List<MockHttpServletRequestBuilder> requests = new ArrayList<>();
    for (String body : bodies) {
      requests.add(post("/reservations").contentType(MediaType.APPLICATION_JSON).content(body));
    }
    return runConcurrently(requests);
  }

  private List<Integer> runConcurrently(List<MockHttpServletRequestBuilder> requests)
      throws Exception {
    CountDownLatch ready = new CountDownLatch(requests.size());
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(requests.size())) {
      List<Future<Integer>> results = new ArrayList<>();
      for (MockHttpServletRequestBuilder request : requests) {
        results.add(
            executor.submit(
                () -> {
                  ready.countDown();
                  if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out waiting for concurrent start");
                  }
                  return mvc.perform(request).andReturn().getResponse().getStatus();
                }));
      }
      assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
      start.countDown();
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> result : results) {
        statuses.add(result.get(30, TimeUnit.SECONDS));
      }
      return statuses;
    }
  }

  private JsonNode cancelLine(JsonNode reservation, String offerId, int expectedStatus) {
    return response(post(
            "/reservations/{id}/items/{lineId}/cancel",
            reservation.get("id").asString(),
            lineId(reservation, offerId)),
        null,
        expectedStatus);
  }

  private java.util.Map<String, Boolean> availability(String tier) throws Exception {
    java.util.Map<String, Boolean> result = new java.util.LinkedHashMap<>();
    for (JsonNode seat :
        response(get("/offer/{id}", tier), null, 200).get("derivativeInfo").get("seats")) {
      result.put(seat.get("label").asString(), seat.get("available").asBoolean());
    }
    return result;
  }

  private static String lineId(JsonNode reservation, String offerId) {
    for (JsonNode line : reservation.get("items")) {
      if (line.get("offerSnapshot").get("id").asString().equals(offerId)) {
        return line.get("lineId").asString();
      }
    }
    throw new AssertionError("no line for " + offerId);
  }

  private static java.util.List<String> seatsOfLine(JsonNode reservation, String offerId) {
    for (JsonNode line : reservation.get("items")) {
      if (line.get("offerSnapshot").get("id").asString().equals(offerId)) {
        java.util.List<String> seats = new java.util.ArrayList<>();
        line.get("seats").forEach(seat -> seats.add(seat.asString()));
        return seats;
      }
    }
    throw new AssertionError("no line for " + offerId);
  }

  private static String lineStatus(JsonNode reservation, String offerId) {
    for (JsonNode line : reservation.get("items")) {
      if (line.get("offerSnapshot").get("id").asString().equals(offerId)) {
        return line.get("orderItemReservationStatus").asString();
      }
    }
    throw new AssertionError("no line for " + offerId);
  }

  private static String lineAmount(JsonNode reservation, String offerId) {
    for (JsonNode line : reservation.get("items")) {
      if (line.get("offerSnapshot").get("id").asString().equals(offerId)) {
        return line.get("amount").get("amount").asString();
      }
    }
    throw new AssertionError("no line for " + offerId);
  }

  private ResponseEntity<PaymentResult> pay(String reservationId, String amount) {
    return payments.pay(
        new Payment(
            null,
            reservationId,
            amount,
            "PLN",
            new PaymentDetails(
                PaymentMethod.BLIK, null, null, new BlikPaymentDetails("111111", "buyer@example.org")),
            null));
  }

  private String createClient() throws Exception {
    return response(post("/clients"), "{\"name\":\"Buyer\",\"email\":\"buyer@example.org\"}", 200)
        .get("id").asString();
  }

  private int stock(String offerId) throws Exception {
    return response(get("/offer/{id}", offerId), null, 200).get("quantity").asInt();
  }

  private int count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }

  @SneakyThrows
  private JsonNode response(MockHttpServletRequestBuilder request, String body, int expected) {
    if (body != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    var result = mvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse();
    return result.getContentAsString().isEmpty()
        ? null
        : mapper.readTree(result.getContentAsString());
  }

  private static String basket(String clientId, String items) {
    return "{\"clientId\":\"" + clientId + "\",\"items\":[" + items + "]}";
  }

  private static String item(String offerId, int quantity) {
    return "{\"offerId\":\"" + offerId + "\",\"quantity\":" + quantity + "}";
  }

  private static String seatItem(String offerId, int quantity, String... seats) {
    String labels =
        java.util.Arrays.stream(seats)
            .map(seat -> "\"" + seat + "\"")
            .collect(java.util.stream.Collectors.joining(","));
    return "{\"offerId\":\"" + offerId + "\",\"quantity\":" + quantity + ",\"seats\":[" + labels + "]}";
  }
}