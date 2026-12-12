package pl.edu.uj.student.wzorceprojektowe.shared.model;

public record Seat(String label, Boolean available) {
  public Seat {
    label = label == null ? null : label.strip();
    available = available == null || available;
  }
}