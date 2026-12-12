package pl.edu.uj.student.wzorceprojektowe.offer.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.edu.uj.student.wzorceprojektowe.offer.exception.OfferNotFoundException;
import pl.edu.uj.student.wzorceprojektowe.offer.exception.OfferValidationException;
import pl.edu.uj.student.wzorceprojektowe.offer.repository.OfferRepository;
import pl.edu.uj.student.wzorceprojektowe.offer.repository.SeatRepository;
import pl.edu.uj.student.wzorceprojektowe.offer.util.OfferValidator;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestConflictException;
import pl.edu.uj.student.wzorceprojektowe.shared.model.*;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import static pl.edu.uj.student.wzorceprojektowe.shared.util.validator.ValidationPolicy.notBlankPolicy;
import static pl.edu.uj.student.wzorceprojektowe.shared.util.validator.ValidationPolicy.notNullPolicy;

@Service
@RequiredArgsConstructor
public class OfferCreateService {
  private final OfferRepository offerRepository;
  private final VendorService vendorService;
  private final OfferValidator offerValidator;
  private final SeatRepository seatRepository;

  @Transactional
  public Offer create(Offer newOffer) {
    offerValidator.validateOffer(
        newOffer,
        List.of(
            notNullPolicy(Offer::vendor, "Offer must have vendor"),
            notBlankPolicy(
                offer -> offer.vendor() == null ? "" : offer.vendor().name(),
                "Offer vendor name cannot be empty")));
    Vendor vendor = vendorService.findOrCreate(newOffer.vendor().name());
    DerivativeInfo info = newOffer.derivativeInfo();
    int quantity = newOffer.quantity();
    if (info != null) {
      checkParent(newOffer, vendor, info);
      if (newOffer.kind() == OfferKind.SEAT) {
        checkSeatsAreNew(info);
        quantity = info.seats().size();
      }
    }
    return offerRepository.insert(
        new Offer(
            "",
            newOffer.name(),
            vendor,
            newOffer.price(),
            Objects.requireNonNullElse(newOffer.description(), ""),
            quantity,
            null,
            newOffer.participantMode(),
            info,
            newOffer.seatMode()));
  }

  private void checkParent(Offer newOffer, Vendor vendor, DerivativeInfo info) {
    Offer parent =
        offerRepository
            .findById(info.parentId())
            .orElseThrow(
                () ->
                    new OfferNotFoundException(
                        "Parent offer %s not found".formatted(info.parentId())));
    if (parent.derivativeInfo() != null) {
      throw new OfferValidationException("Parent offer cannot itself be a derived offer");
    }
    if (newOffer.kind() == OfferKind.SEAT && parent.seatMode() == SeatMode.NONE) {
      throw new OfferValidationException(
          "Parent offer does not use seats (its seatMode is NONE)");
    }
    if (!parent.vendor().equals(vendor)) {
      throw new OfferValidationException("Derived offer must have the same vendor as its parent");
    }
    if (!parent.price().currency().equals(newOffer.price().currency())) {
      throw new OfferValidationException(
          "Derived offer must have the same currency as its parent");
    }
  }

  private void checkSeatsAreNew(DerivativeInfo info) {
    List<String> labels = info.seats().stream().map(Seat::label).toList();
    Set<String> taken = seatRepository.findExistingLabels(info.parentId(), labels);
    if (!taken.isEmpty()) {
      throw new RequestConflictException(
          "Seats already exist for offer %s: %s".formatted(info.parentId(), taken));
    }
  }
}
