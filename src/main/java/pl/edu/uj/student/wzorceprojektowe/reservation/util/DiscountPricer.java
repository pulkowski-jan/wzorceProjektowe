package pl.edu.uj.student.wzorceprojektowe.reservation.util;

import org.springframework.stereotype.Component;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Money;
import pl.edu.uj.student.wzorceprojektowe.shared.model.OfferKind;
import pl.edu.uj.student.wzorceprojektowe.shared.model.OrderItem;
import pl.edu.uj.student.wzorceprojektowe.shared.model.ReservationStatus;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class DiscountPricer {

  public List<OrderItem> applyDiscounts(List<OrderItem> items) {
    List<OrderItem> result = new ArrayList<>(items);
    for (int i = 0; i < result.size(); i++) {
      OrderItem line = result.get(i);
      if (isActive(line)) {
        result.set(i, line.withAmount(fullPrice(line)));
      }
    }
    Map<String, Integer> discountedTickets = new HashMap<>();
    for (OrderItem line : items) {
      if (!isActive(line) || line.offerSnapshot().kind() != OfferKind.DISCOUNT) {
        continue;
      }
      var info = line.offerSnapshot().derivativeInfo();
      BigDecimal fraction = info.discount().percentOff().movePointLeft(2);
      for (int unit = 0; unit < line.quantity(); unit++) {
        int index = nextUndiscountedBaseLine(result, info.parentId(), discountedTickets);
        OrderItem base = result.get(index);
        Money off = base.offerSnapshot().price().multiply(fraction);
        result.set(index, base.withAmount(base.amount().subtract(off)));
        discountedTickets.merge(base.lineId(), 1, Integer::sum);
      }
    }
    return result;
  }

  private static Money fullPrice(OrderItem line) {
    return line.offerSnapshot().price().multiply(BigDecimal.valueOf(line.quantity()));
  }

  private static boolean isActive(OrderItem line) {
    return line.orderItemReservationStatus() == ReservationStatus.RESERVED;
  }

  private static int nextUndiscountedBaseLine(
      List<OrderItem> lines, String parentId, Map<String, Integer> discountedTickets) {
    for (int i = 0; i < lines.size(); i++) {
      OrderItem line = lines.get(i);
      if (isActive(line)
          && line.offerSnapshot().id().equals(parentId)
          && discountedTickets.getOrDefault(line.lineId(), 0) < line.quantity()) {
        return i;
      }
    }
    throw new IllegalStateException("More discounted tickets than tickets of offer " + parentId);
  }
}