package pl.edu.uj.student.wzorceprojektowe.reservation.model;

import java.util.Collections;
import java.util.List;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Participant;

public record UpdateParticipantsRequest(List<Participant> participants) {
  public UpdateParticipantsRequest {
    participants =
            participants == null ? List.of() : Collections.unmodifiableList(participants);
  }
}