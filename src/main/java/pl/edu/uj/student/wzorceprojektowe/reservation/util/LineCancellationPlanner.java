package pl.edu.uj.student.wzorceprojektowe.reservation.util;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import pl.edu.uj.student.wzorceprojektowe.reservation.exception.OrderItemNotFoundException;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestConflictException;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestValidationException;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Offer;
import pl.edu.uj.student.wzorceprojektowe.shared.model.OrderItem;
import pl.edu.uj.student.wzorceprojektowe.shared.model.ReservationStatus;

import java.util.*;

@Component
@RequiredArgsConstructor
public class LineCancellationPlanner {
  private final DerivativeDependencyValidator dependencyValidator;

  public Set<String> plan(List<OrderItem> items, String lineId) {
    OrderItem target =
        items.stream()
            .filter(item -> item.lineId().equals(lineId))
            .findFirst()
            .orElseThrow(() -> new OrderItemNotFoundException("Item not found: " + lineId));
    if (!target.orderItemReservationStatus().canChangeTo(ReservationStatus.CANCELED)) {
      throw new RequestConflictException(
          "Item %s status cannot be changed from %s to %s"
              .formatted(lineId, target.orderItemReservationStatus(), ReservationStatus.CANCELED));
    }
    Set<String> cancelled = new LinkedHashSet<>();
    cancelled.add(lineId);
    if (isBase(target) && lastActiveLineOfOffer(items, target)) {
      items.stream()
          .filter(LineCancellationPlanner::isActive)
          .filter(item -> isDerivedFrom(item, target.offerSnapshot().id()))
          .forEach(item -> cancelled.add(item.lineId()));
    }
    requireRemainingLinesToStayValid(items, cancelled, lineId);
    return cancelled;
  }

  private void requireRemainingLinesToStayValid(
      List<OrderItem> items, Set<String> cancelled, String lineId) {
    Map<String, Integer> quantities = new LinkedHashMap<>();
    Map<String, Offer> offers = new LinkedHashMap<>();
    for (OrderItem item : items) {
      if (isActive(item) && !cancelled.contains(item.lineId())) {
        quantities.merge(item.offerSnapshot().id(), item.quantity(), Integer::sum);
        offers.put(item.offerSnapshot().id(), item.offerSnapshot());
      }
    }
    try {
      dependencyValidator.validate(quantities, offers);
    } catch (RequestValidationException e) {
      throw new RequestConflictException(
          "Item %s cannot be cancelled: %s".formatted(lineId, e.getMessage()));
    }
  }

  private static boolean lastActiveLineOfOffer(List<OrderItem> items, OrderItem target) {
    return items.stream()
        .filter(LineCancellationPlanner::isActive)
        .noneMatch(
            item ->
                !item.lineId().equals(target.lineId())
                    && item.offerSnapshot().id().equals(target.offerSnapshot().id()));
  }

  private static boolean isActive(OrderItem item) {
    return item.orderItemReservationStatus() == ReservationStatus.RESERVED;
  }

  private static boolean isBase(OrderItem item) {
    return item.offerSnapshot().derivativeInfo() == null;
  }

  private static boolean isDerivedFrom(OrderItem item, String parentId) {
    return item.offerSnapshot().derivativeInfo() != null
        && parentId.equals(item.offerSnapshot().derivativeInfo().parentId());
  }
}