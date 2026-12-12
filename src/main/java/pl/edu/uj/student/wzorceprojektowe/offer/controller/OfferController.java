package pl.edu.uj.student.wzorceprojektowe.offer.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.*;
import pl.edu.uj.student.wzorceprojektowe.offer.exception.OfferNotFoundException;
import pl.edu.uj.student.wzorceprojektowe.offer.model.UpdateOfferRequest;
import pl.edu.uj.student.wzorceprojektowe.offer.service.OfferChangeService;
import pl.edu.uj.student.wzorceprojektowe.offer.service.OfferCreateService;
import pl.edu.uj.student.wzorceprojektowe.offer.service.OfferSearchService;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestConflictException;
import pl.edu.uj.student.wzorceprojektowe.shared.exception.RequestValidationException;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Offer;

import java.util.List;

@RestController
@RequestMapping("/offer")
@RequiredArgsConstructor
public class OfferController {

  private final OfferSearchService offerSearchService;
  private final OfferCreateService offerCreateService;
  private final OfferChangeService offerChangeService;

  @GetMapping("/{id}")
  public Offer byId(@PathVariable String id) {
    return offerSearchService.searchById(id);
  }

  @GetMapping("/search")
  public List<Offer> search(
      @RequestParam(required = false, defaultValue = "") String name,
      @RequestParam(required = false, defaultValue = "") String vendor,
      @RequestParam(required = false, defaultValue = "") String parentId) {
    return offerSearchService.search(name, vendor, parentId);
  }

  @PostMapping("/create")
  public Offer create(@RequestBody Offer offer) {
    return offerCreateService.create(offer);
  }

  @PostMapping("/update")
  public Offer update(@RequestBody UpdateOfferRequest request) {
    return offerChangeService.updateOffer(request);
  }

  @DeleteMapping("/{id}")
  public Offer delete(@PathVariable String id) {
    return offerChangeService.deleteOffer(id);
  }

  @ExceptionHandler(RequestValidationException.class)
  public ErrorResponse handleRequestValidationException(RequestValidationException e) {
    return badRequest(e);
  }

  @ExceptionHandler(IllegalArgumentException.class)
  public ErrorResponse handleRequestValidationException(IllegalArgumentException e) {
    return badRequest(e);
  }

  @ExceptionHandler(OfferNotFoundException.class)
  public ErrorResponse handleOfferNotFoundException(OfferNotFoundException e) {
    return notFound(e);
  }

  @ExceptionHandler({OptimisticLockingFailureException.class, RequestConflictException.class})
  public ErrorResponse handleConflictException(RuntimeException e) {
    return conflict(e);
  }

  private static ErrorResponse badRequest(Exception e) {
    return ErrorResponse.create(e, HttpStatus.BAD_REQUEST, e.getMessage());
  }

  private static ErrorResponse notFound(Exception e) {
    return ErrorResponse.create(e, HttpStatus.NOT_FOUND, e.getMessage());
  }

  private static ErrorResponse conflict(Exception e) {
    return ErrorResponse.create(e, HttpStatus.CONFLICT, e.getMessage());
  }
}
