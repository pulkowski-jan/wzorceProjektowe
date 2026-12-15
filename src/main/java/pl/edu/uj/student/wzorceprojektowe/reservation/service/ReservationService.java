package pl.edu.uj.student.wzorceprojektowe.reservation.service;

import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.edu.uj.student.wzorceprojektowe.offer.service.OfferChangeService;
import pl.edu.uj.student.wzorceprojektowe.offer.service.SeatService;
import pl.edu.uj.student.wzorceprojektowe.reservation.client.exception.ClientNotFoundException;
import pl.edu.uj.student.wzorceprojektowe.reservation.client.service.ClientService;
import pl.edu.uj.student.wzorceprojektowe.reservation.exception.OrderItemNotFoundException;
import pl.edu.uj.student.wzorceprojektowe.reservation.exception.ReservationNotFoundException;
import pl.edu.uj.student.wzorceprojektowe.reservation.hooks.ReservationUpdateObserver;
import pl.edu.uj.student.wzorceprojektowe.reservation.model.CreateReservationRequest;
import pl.edu.uj.student.wzorceprojektowe.reservation.participant.ParticipantRule;
import pl.edu.uj.student.wzorceprojektowe.reservation.participant.ParticipantRuleRegistry;
import pl.edu.uj.student.wzorceprojektowe.reservation.repository.ReservationRepository;
import pl.edu.uj.student.wzorceprojektowe.reservation.util.CreateReservationRequestValidator;
import pl.edu.uj.student.wzorceprojektowe.reservation.util.DerivativeDependencyValidator;
import pl.edu.uj.student.wzorceprojektowe.reservation.util.DiscountPricer;
import pl.edu.uj.student.wzorceprojektowe.reservation.util.LineCancellationPlanner;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestConflictException;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestValidationException;
import pl.edu.uj.student.wzorceprojektowe.shared.model.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ReservationService {
  private final ReservationRepository repository;
  private final OfferChangeService offerChangeService;
  private final ClientService clients;
  private final ParticipantRuleRegistry participantRules;
  private final CreateReservationRequestValidator createReservationRequestValidator;
  private final List<ReservationUpdateObserver> reservationUpdateObservers;
  private final DerivativeDependencyValidator derivativeDependencyValidator;
  private final SeatService seatService;
  private final DiscountPricer discountPricer;
  private final LineCancellationPlanner lineCancellationPlanner;

  @Transactional
  public Reservation create(CreateReservationRequest request) {
    createReservationRequestValidator.validateRequest(request);
    Map<String, Integer> quantities = new LinkedHashMap<>();
    for (var item : request.items()) {
      quantities.merge(item.offerId(), quantity(item), Integer::sum);
    }

    String id = UUID.randomUUID().toString();
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    if (!repository.insertForClient(id, request.clientId(), now)) {
      throw new ClientNotFoundException("Client not found: " + request.clientId());
    }

    Map<String, Offer> offerSnapshots = new LinkedHashMap<>();
    for (var entry : quantities.entrySet()) {
      Offer offer = offerChangeService.reserveQuantity(entry.getKey(), entry.getValue());
      offerSnapshots.put(offer.id(), offer.asSnapshot());
    }
    derivativeDependencyValidator.validate(quantities, offerSnapshots);

    List<OrderItem> items = new ArrayList<>();
    for (var item : request.items()) {
      Offer snapshot = offerSnapshots.get(item.offerId());
      participantRules
          .forMode(snapshot.participantMode())
          .validate(snapshot, quantity(item), item.participants());
      String lineId = UUID.randomUUID().toString();
      List<String> seats = seatService.select(snapshot, quantity(item), item.seats(), lineId);
      items.add(
          new OrderItem(
              lineId,
              snapshot,
              quantity(item),
              now,
              item.participants(),
              ReservationStatus.RESERVED,
              seats));
    }
    items = discountPricer.applyDiscounts(items);
    repository.storeItems(id, items);
    return new Reservation(id, request.clientId(), items, ReservationStatus.RESERVED, now, now);
  }

  public Reservation findById(String id) {
    return repository
        .findById(id)
        .orElseThrow(() -> new ReservationNotFoundException("Reservation not found: " + id));
  }

  public List<Reservation> findByClientId(String clientId) {
    clients.findById(clientId);
    return repository.findByClientId(clientId);
  }

  @Transactional
  public Reservation changeItemsStatus(String reservationId, ReservationStatus reservationStatus) {
    Reservation reservation = lockAndLoad(reservationId);
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    boolean hasActiveItem =
        reservation.items().stream()
            .anyMatch(item -> item.orderItemReservationStatus() == ReservationStatus.RESERVED);
    List<OrderItem> updatedItems =
        reservation.items().stream()
            .map(
                item ->
                    hasActiveItem && item.orderItemReservationStatus() == ReservationStatus.CANCELED
                        ? item
                        : updateItemStatus(reservationStatus, item, now))
            .toList();
    return save(reservation, updatedItems, now);
  }

  @Transactional
  public Reservation cancelItem(String reservationId, String lineId) {
    Reservation reservation = lockAndLoad(reservationId);
    Set<String> linesToCancel = lineCancellationPlanner.plan(reservation.items(), lineId);
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    List<OrderItem> updatedItems =
        reservation.items().stream()
            .map(
                item ->
                    linesToCancel.contains(item.lineId())
                        ? updateItemStatus(ReservationStatus.CANCELED, item, now)
                        : item)
            .toList();
    return save(reservation, discountPricer.applyDiscounts(updatedItems), now);
  }

  @Transactional
  public Reservation updateParticipants(
          String reservationId, String lineId, List<Participant> participants) {
    Reservation reservation = lockAndLoad(reservationId);
    OrderItem target =
            reservation.items().stream()
                    .filter(item -> item.lineId().equals(lineId))
                    .findFirst()
                    .orElseThrow(() -> new OrderItemNotFoundException("Item not found: " + lineId));
    if (target.orderItemReservationStatus() == ReservationStatus.CANCELED) {
      throw new RequestConflictException(
              "Participants of cancelled item %s cannot be changed".formatted(lineId));
    }
    Offer snapshot = target.offerSnapshot();
    ParticipantRule rule = participantRules.forMode(snapshot.participantMode());
    if (!rule.takesParticipants()) {
      throw new RequestValidationException(
              "Offer %s (%s) does not accept participants"
                      .formatted(snapshot.id(), snapshot.participantMode()));
    }
    rule.validate(snapshot, target.quantity(), participants);
    List<OrderItem> updatedItems =
            reservation.items().stream()
                    .map(item -> item.lineId().equals(lineId) ? item.withParticipants(participants) : item)
                    .toList();
    return save(reservation, updatedItems, Instant.now().truncatedTo(ChronoUnit.MILLIS));
  }

  private Reservation lockAndLoad(String reservationId) {
    if (!repository.lockForUpdate(reservationId)) {
      throw new ReservationNotFoundException("Reservation not found: " + reservationId);
    }
    return findById(reservationId);
  }

  private Reservation save(Reservation reservation, List<OrderItem> updatedItems, Instant now) {
    Reservation updatedReservation =
        new Reservation(
            reservation.id(),
            reservation.clientId(),
            updatedItems,
            reservation.status(),
            reservation.createTimestamp(),
            now);
    for (ReservationUpdateObserver observer : reservationUpdateObservers) {
      updatedReservation = observer.handleReservationUpdate(reservation, updatedReservation);
    }
    if (!repository.update(updatedReservation)) {
      throw new IllegalStateException(
          "Could not update order items for reservation " + reservation.id());
    }
    return updatedReservation;
  }

  private static OrderItem updateItemStatus(
      ReservationStatus reservationStatus, OrderItem item, Instant now) {
    if (!item.orderItemReservationStatus().canChangeTo(reservationStatus)) {
      throw new RequestConflictException(
          "Item %s status cannot be changed from %s to %s"
              .formatted(item.lineId(), item.orderItemReservationStatus(), reservationStatus));
    }
    return new OrderItem(
        item.lineId(),
        item.offerSnapshot(),
        item.quantity(),
        now,
        item.participants(),
        reservationStatus,
        item.seats(),
        item.amount());
  }

  private static @NonNull Integer quantity(CreateReservationRequest.Item item) {
    return Objects.requireNonNullElse(item.quantity(), 1);
  }
}
