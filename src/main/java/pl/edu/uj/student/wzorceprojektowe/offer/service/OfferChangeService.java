package pl.edu.uj.student.wzorceprojektowe.offer.service;


import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.edu.uj.student.wzorceprojektowe.offer.exception.OfferNotFoundException;
import pl.edu.uj.student.wzorceprojektowe.offer.model.UpdateOfferRequest;
import pl.edu.uj.student.wzorceprojektowe.offer.repository.OfferRepository;
import pl.edu.uj.student.wzorceprojektowe.offer.util.OfferValidator;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestConflictException;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestValidationException;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Offer;
import pl.edu.uj.student.wzorceprojektowe.shared.model.OfferKind;

import java.util.Objects;

@Service
@RequiredArgsConstructor
public class OfferChangeService {
  private final OfferRepository offerRepository;
  private final OfferValidator offerValidator;

  public Offer updateOffer(UpdateOfferRequest request) {
    Offer existingOffer =
        offerRepository
            .findById(request.id())
            .orElseThrow(() ->
                new OfferNotFoundException("Offer with id %s not found".formatted(request.id())));
    if (request.vendor() != null && !request.vendor().equals(existingOffer.vendor())) {
      throw new RequestValidationException("Order vendor cannot be changed");
    }
    if (request.participantMode() != null && request.participantMode() != existingOffer.participantMode()) {
      throw new RequestValidationException("Participant mode cannot be changed");
    }
    if (request.seatMode() != null && request.seatMode() != existingOffer.seatMode()) {
      throw new RequestValidationException("Seat mode cannot be changed");
    }
    if (existingOffer.kind() == OfferKind.SEAT
        && request.quantity() != null
        && request.quantity() != existingOffer.quantity()) {
      throw new RequestValidationException("Seat offer quantity follows from its free seats");
    }
    Offer newOffer = mergeOffers(existingOffer, request);
    offerValidator.validateOffer(newOffer);
    return offerRepository.update(newOffer);
  }

  @Transactional
  public Offer deleteOffer(String offerId) {
    if (offerRepository.hasDerivedOffers(offerId)) {
      throw new RequestConflictException(
          "Offer %s has derived offers and cannot be deleted".formatted(offerId));
    }
    return offerRepository
        .deleteById(offerId)
        .orElseThrow(
            () -> new OfferNotFoundException("Offer with id %s not found".formatted(offerId)));
  }

  public Offer reserveQuantity(String offerId, int quantity) {
    if (quantity <= 0) {
      throw new RequestValidationException("Reserved quantity must be positive");
    }
    Offer offer = offerRepository.findById(offerId)
        .orElseThrow(() -> new OfferNotFoundException("Offer not found: " + offerId));
    if (quantity > offer.quantity()) {
      throw new RequestConflictException("Insufficient inventory: " + offerId);
    }
    Offer updated = new Offer(
        offer.id(), offer.name(), offer.vendor(), offer.price(), offer.description(),
        offer.quantity() - quantity, offer.version(), offer.participantMode(),
        offer.derivativeInfo(), offer.seatMode());
    offerValidator.validateOffer(updated);
    offerRepository.update(updated);
    return offer;
  }

  public boolean releaseQuantity(String offerId, int quantity) {
    if (quantity <= 0) {
      throw new RequestValidationException("Released quantity must be positive");
    }
    return offerRepository.addQuantity(offerId, quantity);
  }

  private Offer mergeOffers(Offer existingOffer, UpdateOfferRequest request) {
    return new Offer(
        existingOffer.id(),
        Objects.requireNonNullElse(request.name(), existingOffer.name()),
        Objects.requireNonNullElse(request.vendor(), existingOffer.vendor()),
        Objects.requireNonNullElse(request.price(), existingOffer.price()),
        Objects.requireNonNullElse(request.description(), existingOffer.description()),
        request.quantity() != null ? request.quantity() : existingOffer.quantity(),
        existingOffer.version(),
        existingOffer.participantMode(),
        existingOffer.derivativeInfo(),
        existingOffer.seatMode());
  }
}
