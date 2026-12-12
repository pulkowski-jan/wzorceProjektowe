package pl.edu.uj.student.wzorceprojektowe.offer.util;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import pl.edu.uj.student.wzorceprojektowe.offer.exception.OfferValidationException;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Offer;
import pl.edu.uj.student.wzorceprojektowe.shared.model.OfferKind;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Seat;
import pl.edu.uj.student.wzorceprojektowe.shared.model.SeatMode;
import pl.edu.uj.student.wzorceprojektowe.shared.util.validator.PolicyExecutor;
import pl.edu.uj.student.wzorceprojektowe.shared.util.validator.ValidationPolicy;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Stream;

import static pl.edu.uj.student.wzorceprojektowe.shared.util.validator.ValidationPolicy.*;

@RequiredArgsConstructor
@Component
public class OfferValidator {
  private final PolicyExecutor<Offer> policyExecutor;

  private static final List<ValidationPolicy<Offer>> OFFER_VALIDATION_POLICIES =
      List.of(
          notNullPolicy(Offer::name, "Offer must have name"),
          notNullPolicy(Offer::price, "Offer must have price"),
          notBlankPolicy(Offer::name, "Offer name cannot be empty"),
          maxLengthPolicy(Offer::name, 100, "Offer name cannot be more than 100 characters"),
          maxLengthPolicy(
              Offer::description, 1000, "Offer name cannot be more than 1000 characters"),
          notBlankPolicy(
              offer -> offer.price() == null ? "" : offer.price().currency(),
              "Offer price currency cannot be empty"),
          policyOf(offer -> offer.quantity() >= 0, "Offer quantity cannot be negative"),
          policyOf(
              offer ->
                  offer.price() == null || offer.price().amount().compareTo(BigDecimal.ZERO) >= 0,
              "Offer price cannot be negative"),
          policyOf(
              offer ->
                  offer.derivativeInfo() == null
                      || StringUtils.hasText(offer.derivativeInfo().parentId()),
              "Derived offer must have a parent offer id"),
          policyOf(
              offer ->
                  offer.derivativeInfo() == null
                      || offer.derivativeInfo().seats() == null
                      || offer.derivativeInfo().discount() == null,
              "Offer cannot be both a seat tier and a discount"),
          policyOf(
              offer -> offer.derivativeInfo() == null || offer.seatMode() == SeatMode.NONE,
              "Only a base offer can require seats"),
          policyOf(
              offer -> offer.kind() != OfferKind.DISCOUNT || validPercent(offer),
              "Discount must be more than 0 and at most 100 percent"),
          policyOf(
              offer ->
                  offer.kind() != OfferKind.DISCOUNT
                      || offer.price() == null
                      || offer.price().amount().signum() == 0,
              "Discount offer must be free (price 0)"),
          policyOf(
              offer -> offer.kind() != OfferKind.SEAT || !offer.derivativeInfo().seats().isEmpty(),
              "Seat offer must have at least one seat"),
          policyOf(
              offer -> offer.kind() != OfferKind.SEAT || validSeatLabels(offer),
              "Seat labels must not be blank or longer than 50 characters"),
          policyOf(
              offer -> offer.kind() != OfferKind.SEAT || distinctSeatLabels(offer),
              "Seat labels must be unique"));

  private static boolean validPercent(Offer offer) {
    BigDecimal percent = offer.derivativeInfo().discount().percentOff();
    return percent != null
        && percent.signum() > 0
        && percent.compareTo(BigDecimal.valueOf(100)) <= 0;
  }

  private static boolean validSeatLabels(Offer offer) {
    return offer.derivativeInfo().seats().stream()
        .allMatch(
            seat -> seat != null && StringUtils.hasText(seat.label()) && seat.label().length() <= 50);
  }

  private static boolean distinctSeatLabels(Offer offer) {
    List<Seat> seats = offer.derivativeInfo().seats();
    return seats.stream().filter(java.util.Objects::nonNull).map(Seat::label).distinct().count()
        == seats.stream().filter(java.util.Objects::nonNull).count();
  }

  public void validateOffer(Offer offer) {
    validateOffer(offer, List.of());
  }

  public void validateOffer(Offer offer, List<ValidationPolicy<Offer>> additionalPolicies) {
    if (offer == null) {
      throw new OfferValidationException("Offer must not be null");
    }
    policyExecutor.executePolicies(
        Stream.concat(additionalPolicies.stream(), OFFER_VALIDATION_POLICIES.stream()),
        offer,
        OfferValidationException::new);
  }
}
