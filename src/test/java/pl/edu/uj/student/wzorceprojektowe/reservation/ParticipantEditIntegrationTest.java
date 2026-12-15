package pl.edu.uj.student.wzorceprojektowe.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import pl.edu.uj.student.wzorceprojektowe.payment.controller.PaymentController;
import pl.edu.uj.student.wzorceprojektowe.shared.model.BlikPaymentDetails;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Payment;
import pl.edu.uj.student.wzorceprojektowe.shared.model.PaymentDetails;
import pl.edu.uj.student.wzorceprojektowe.shared.model.PaymentMethod;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(
        properties = {
                "spring.datasource.url=jdbc:sqlite:build/participants-test-${random.uuid}.db",
                "spring.datasource.hikari.connection-init-sql=PRAGMA foreign_keys = ON",
                "spring.datasource.hikari.data-source-properties.busy_timeout=10000",
                "spring.datasource.hikari.maximum-pool-size=4"
        })
class ParticipantEditIntegrationTest {
  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private JsonMapper mapper;
  @Autowired private PaymentController payments;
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
  void namesCanBeReplacedWhileReservedAndAfterPayment() throws Exception {
    String offer = createOffer("NAMED", 5);
    JsonNode reserved = reserve(createClient(), offer, 2, names("Anna", "Jan"));
    String id = reserved.get("id").asString();
    String lineId = lineId(reserved, offer);

    JsonNode edited = editNames(id, lineId, names("  Ewa ", "Piotr"), 200);

    assertThat(participantNames(edited, offer)).containsExactly("Ewa", "Piotr");
    assertThat(participantNames(fetch(id), offer)).containsExactly("Ewa", "Piotr");
    assertThat(edited.get("status").asString()).isEqualTo("RESERVED");

    assertThat(pay(id, "200.00").getStatusCode()).isEqualTo(HttpStatus.OK);
    JsonNode afterPayment = editNames(id, lineId, names("Zofia", "Adam"), 200);

    assertThat(participantNames(afterPayment, offer)).containsExactly("Zofia", "Adam");
    assertThat(afterPayment.get("status").asString()).isEqualTo("PAID");
    assertThat(lineStatus(afterPayment, offer)).isEqualTo("PAID");
  }

  @Test
  void editingNamesChangesNeitherPriceNorStockNorVersionOfTheOffer() throws Exception {
    String offer = createOffer("NAMED", 5);
    JsonNode reserved = reserve(createClient(), offer, 2, names("Anna", "Jan"));
    int version = offerVersion(offer);

    JsonNode edited = editNames(reserved.get("id").asString(), lineId(reserved, offer), names("Ewa", "Piotr"), 200);

    assertThat(edited.get("items").get(0).get("amount")).isEqualTo(reserved.get("items").get(0).get("amount"));
    assertThat(stock(offer)).isEqualTo(3);
    assertThat(offerVersion(offer)).isEqualTo(version);
  }

  @Test
  void rejectsListsThatDoNotMatchTheTicketsAndLeavesTheOldNames() throws Exception {
    String offer = createOffer("NAMED", 5);
    JsonNode reserved = reserve(createClient(), offer, 2, names("Anna", "Jan"));
    String id = reserved.get("id").asString();
    String lineId = lineId(reserved, offer);

    editNames(id, lineId, names("Ewa"), 400);
    editNames(id, lineId, names("Ewa", "Piotr", "Adam"), 400);
    editNames(id, lineId, names("Ewa", " "), 400);
    editNames(id, lineId, names("Ewa", "x".repeat(256)), 400);
    editNames(id, lineId, "{\"participants\":[{\"name\":\"Ewa\"},null]}", 400);
    editNames(id, lineId, "{}", 400);
    editNames(id, lineId, "{\"participants\":[]}", 400);

    assertThat(participantNames(fetch(id), offer)).containsExactly("Anna", "Jan");
  }

  @Test
  void offersWithoutNamedTicketsRefuseEdits() throws Exception {
    for (String mode : List.of("NONE", "GROUP")) {
      String offer = createOffer(mode, 5);
      JsonNode reserved = reserve(createClient(), offer, 2, null);
      String id = reserved.get("id").asString();
      String lineId = lineId(reserved, offer);

      editNames(id, lineId, names("Anna", "Jan"), 400);
      editNames(id, lineId, "{\"participants\":[]}", 400);

      assertThat(participantNames(fetch(id), offer)).isEmpty();
    }
  }

  @Test
  void cancelledUnknownAndMissingTargetsAreRejected() throws Exception {
    String offer = createOffer("NAMED", 5);
    JsonNode reserved = reserve(createClient(), offer, 1, names("Anna"));
    String id = reserved.get("id").asString();
    String lineId = lineId(reserved, offer);

    editNames(id, "missing", names("Ewa"), 404);
    editNames("missing", lineId, names("Ewa"), 404);

    mvcStatus(post("/reservations/{id}/items/{lineId}/cancel", id, lineId), null, 200);
    editNames(id, lineId, names("Ewa"), 409);
    assertThat(participantNames(fetch(id), offer)).containsExactly("Anna");
  }

  @Test
  void aCancelledLineOfAPartlyCancelledReservationIsFrozenButTheOthersAreNot() throws Exception {
    String offer = createOffer("NAMED", 5);
    String client = createClient();
    JsonNode reserved =
            mvcStatus(
                    post("/reservations"),
                    """
                    {"clientId":"%s","items":[
                      {"offerId":"%s","quantity":1,"participants":[{"name":"Anna"}]},
                      {"offerId":"%s","quantity":1,"participants":[{"name":"Jan"}]}]}
                    """.formatted(client, offer, offer),
                    200);
    String id = reserved.get("id").asString();
    String first = reserved.get("items").get(0).get("lineId").asString();
    String second = reserved.get("items").get(1).get("lineId").asString();
    mvcStatus(post("/reservations/{id}/items/{lineId}/cancel", id, first), null, 200);

    editNames(id, first, names("Ewa"), 409);
    JsonNode edited = editNames(id, second, names("Piotr"), 200);

    assertThat(edited.get("items").get(0).get("participants").get(0).get("name").asString()).isEqualTo("Anna");
    assertThat(edited.get("items").get(1).get("participants").get(0).get("name").asString()).isEqualTo("Piotr");
  }

  @Test
  void racingEditsAndACancelLeaveACancelledLineWithTicketsGivenBackOnce() throws Exception {
    String offer = createOffer("NAMED", 5);
    JsonNode reserved = reserve(createClient(), offer, 2, names("Anna", "Jan"));
    String id = reserved.get("id").asString();
    String lineId = lineId(reserved, offer);
    List<MockHttpServletRequestBuilder> requests = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      requests.add(
              put("/reservations/{id}/items/{lineId}/participants", id, lineId)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(names("Ewa" + i, "Piotr" + i)));
    }
    requests.add(post("/reservations/{id}/cancel", id));

    List<Integer> statuses = runConcurrently(requests);

    assertThat(statuses).allMatch(code -> code == 200 || code == 409);
    assertThat(statuses.get(4)).isEqualTo(200);
    assertThat(stock(offer)).isEqualTo(5);
    JsonNode after = fetch(id);
    assertThat(lineStatus(after, offer)).isEqualTo("CANCELED");
    assertThat(participantNames(after, offer)).hasSize(2);
  }

  private String createOffer(String participantMode, int quantity) {
    return mvcStatus(
            post("/offer/create"),
            """
            {"name":"Concert","vendor":{"name":"Vendor"},"participantMode":"%s",
             "price":{"amount":"100","currency":"PLN"},"quantity":%d}
            """.formatted(participantMode, quantity),
            200)
            .get("id").asString();
  }

  private String createClient() {
    return mvcStatus(post("/clients"), "{\"name\":\"Buyer\",\"email\":\"buyer@example.org\"}", 200)
            .get("id").asString();
  }

  private JsonNode reserve(String clientId, String offerId, int quantity, String participantsJson) {
    String participants = participantsJson == null ? "" : "," + participantsJson.substring(1, participantsJson.length() - 1);
    return mvcStatus(
            post("/reservations"),
            "{\"clientId\":\"%s\",\"items\":[{\"offerId\":\"%s\",\"quantity\":%d%s}]}"
                    .formatted(clientId, offerId, quantity, participants),
            200);
  }

  private JsonNode editNames(String reservationId, String lineId, String body, int expected) {
    return mvcStatus(
            put("/reservations/{id}/items/{lineId}/participants", reservationId, lineId), body, expected);
  }

  private static String names(String... names) {
    StringBuilder builder = new StringBuilder("{\"participants\":[");
    for (int i = 0; i < names.length; i++) {
      builder.append(i == 0 ? "" : ",").append("{\"name\":\"").append(names[i]).append("\"}");
    }
    return builder.append("]}").toString();
  }

  private JsonNode fetch(String reservationId) {
    return mvcStatus(get("/reservations/{id}", reservationId), null, 200);
  }

  private static List<String> participantNames(JsonNode reservation, String offerId) {
    List<String> names = new ArrayList<>();
    for (JsonNode line : reservation.get("items")) {
      if (line.get("offerSnapshot").get("id").asString().equals(offerId)) {
        line.get("participants").forEach(participant -> names.add(participant.get("name").asString()));
      }
    }
    return names;
  }

  private static String lineId(JsonNode reservation, String offerId) {
    for (JsonNode line : reservation.get("items")) {
      if (line.get("offerSnapshot").get("id").asString().equals(offerId)) {
        return line.get("lineId").asString();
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

  private int stock(String offerId) {
    return mvcStatus(get("/offer/{id}", offerId), null, 200).get("quantity").asInt();
  }

  private int offerVersion(String offerId) {
    return mvcStatus(get("/offer/{id}", offerId), null, 200).get("version").asInt();
  }

  private org.springframework.http.ResponseEntity<?> pay(String reservationId, String amount) {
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

  @SneakyThrows
  private JsonNode mvcStatus(MockHttpServletRequestBuilder request, String body, int expected) {
    if (body != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    var result = mvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse();
    return result.getContentAsString().isEmpty()
            ? null
            : mapper.readTree(result.getContentAsString());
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
}