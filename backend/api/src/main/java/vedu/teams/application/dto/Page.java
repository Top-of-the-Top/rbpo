package vedu.teams.application.dto;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import vedu.teams.application.TeamException;

public record Page<T>(List<T> nodes, PageInfo pageInfo) {
  public record PageInfo(boolean hasNextPage, String endCursor) {}

  public static void checkSize(int first) {
    if (first < 1 || first > 50) throw new TeamException("INVALID_INPUT");
  }

  public static String encode(String scope, String key) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString((scope + ":" + key).getBytes(UTF_8));
  }

  public static String decode(String scope, String after) {
    if (after == null) return null;
    if (after.length() > 2048) throw new TeamException("INVALID_INPUT");
    try {
      String raw = new String(Base64.getUrlDecoder().decode(after), UTF_8);
      if (raw.startsWith(scope + ":") && raw.length() > scope.length() + 1 && !raw.contains("\0")) {
        String key = raw.substring(scope.length() + 1);
        if (encode(scope, key).equals(after)) return key;
      }
    } catch (IllegalArgumentException ex) {
      throw new TeamException("INVALID_INPUT");
    }
    throw new TeamException("INVALID_INPUT");
  }

  public static UUID fromId(String scope, String cursor) {
    return cursor == null ? null : parseId(decode(scope, cursor));
  }

  public static UUID parseId(String value) {
    try {
      UUID id = UUID.fromString(value);
      if (id.toString().equals(value)) return id;
      throw new TeamException("INVALID_INPUT");
    } catch (IllegalArgumentException ex) {
      throw new TeamException("INVALID_INPUT");
    }
  }

  public static <T> Page<T> of(List<T> rows, int first, String scope, Function<T, String> cursor) {
    var items = List.copyOf(rows.subList(0, Math.min(first, rows.size())));
    var end = items.isEmpty() ? null : encode(scope, cursor.apply(items.getLast()));
    return new Page<>(items, new PageInfo(rows.size() > first, end));
  }
}
