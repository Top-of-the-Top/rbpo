package vedu.teams.application.ports;

import java.util.function.Supplier;

public interface Transactions {
  <T> T run(Supplier<T> action);
}
