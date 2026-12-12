package pl.edu.uj.student.wzorceprojektowe.offer.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pl.edu.uj.student.wzorceprojektowe.shared.model.Seat;

import java.util.*;

@Repository
@RequiredArgsConstructor
public class SeatRepository {
  private static final String INSERT_TEMPLATE =
      "INSERT INTO seat(offer_id, parent_offer_id, label, line_id) VALUES (?, ?, ?, NULL)";
  private static final String CLAIM_TEMPLATE =
      "UPDATE seat SET line_id = ? WHERE offer_id = ? AND label = ? AND line_id IS NULL";
  private static final String RELEASE_TEMPLATE = "UPDATE seat SET line_id = NULL WHERE line_id IN (%s)";
  private static final String DELETE_BY_OFFER_TEMPLATE = "DELETE FROM seat WHERE offer_id = ?";
  private static final String SELECT_BY_OFFERS_TEMPLATE =
      """
          SELECT offer_id, label, line_id IS NULL AS available
          FROM seat WHERE offer_id IN (%s)
          ORDER BY offer_id, rowid
          """;
  private static final String SELECT_EXISTING_LABELS_TEMPLATE =
      "SELECT label FROM seat WHERE parent_offer_id = ? AND label IN (%s)";

  private final JdbcTemplate jdbc;

  public void insertAll(String offerId, String parentId, List<String> labels) {
    jdbc.batchUpdate(
        INSERT_TEMPLATE,
        labels,
        labels.size(),
        (ps, label) -> {
          ps.setString(1, offerId);
          ps.setString(2, parentId);
          ps.setString(3, label);
        });
  }

  public Set<String> findExistingLabels(String parentId, Collection<String> labels) {
    if (labels.isEmpty()) {
      return Set.of();
    }
    List<Object> args = new ArrayList<>();
    args.add(parentId);
    args.addAll(labels);
    return new LinkedHashSet<>(
        jdbc.queryForList(
            SELECT_EXISTING_LABELS_TEMPLATE.formatted(placeholders(labels.size())),
            String.class,
            args.toArray()));
  }

  public Map<String, List<Seat>> findByOfferIds(Collection<String> offerIds) {
    if (offerIds.isEmpty()) {
      return Map.of();
    }
    Map<String, List<Seat>> result = new LinkedHashMap<>();
    jdbc.query(
        SELECT_BY_OFFERS_TEMPLATE.formatted(placeholders(offerIds.size())),
        rs -> {
          result
              .computeIfAbsent(rs.getString("offer_id"), id -> new ArrayList<>())
              .add(new Seat(rs.getString("label"), rs.getInt("available") == 1));
        },
        offerIds.toArray());
    return result;
  }

  public boolean claim(String offerId, String label, String lineId) {
    return jdbc.update(CLAIM_TEMPLATE, lineId, offerId, label) == 1;
  }

  public int releaseByLineIds(Collection<String> lineIds) {
    if (lineIds.isEmpty()) {
      return 0;
    }
    return jdbc.update(
        RELEASE_TEMPLATE.formatted(placeholders(lineIds.size())), lineIds.toArray());
  }

  public void deleteByOfferId(String offerId) {
    jdbc.update(DELETE_BY_OFFER_TEMPLATE, offerId);
  }

  private static String placeholders(int count) {
    return String.join(",", Collections.nCopies(count, "?"));
  }
}