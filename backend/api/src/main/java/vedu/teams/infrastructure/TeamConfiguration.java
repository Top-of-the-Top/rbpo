package vedu.teams.infrastructure;

import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import vedu.teams.application.TeamService;
import vedu.teams.application.ports.*;

@Configuration(proxyBeanMethods = false)
class TeamConfiguration {
  record Changed(UUID teamId, UUID removedUserId) {}

  @Bean TeamService teamService(TeamStore store, Changes changes, Transactions tx) {
    return new TeamService(store, changes, tx);
  }

  @Bean Transactions transactions(TransactionTemplate template) {
    return new Transactions() {
      public <T> T run(Supplier<T> action) {
        return template.execute(status -> action.get());
      }
    };
  }

  @Bean Changes changes(JdbcTemplate db, ApplicationEventPublisher publisher) {
    return (actor, team, task, action, subject) -> {
      db.update("INSERT INTO action_log(actor_id,team_id,task_id,action,subject_id) VALUES (?,?,?,?,?)",
          actor, team, task, action, subject);
      publisher.publishEvent(new Changed(team, "MEMBER_REMOVED".equals(action) ? subject : null));
    };
  }
}
