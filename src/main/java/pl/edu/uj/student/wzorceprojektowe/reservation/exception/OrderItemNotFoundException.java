package pl.edu.uj.student.wzorceprojektowe.reservation.exception;

import pl.edu.uj.student.wzorceprojektowe.shared.exception.NotFoundException;

public class OrderItemNotFoundException extends NotFoundException {
  public OrderItemNotFoundException(String message) {
    super(message);
  }
}