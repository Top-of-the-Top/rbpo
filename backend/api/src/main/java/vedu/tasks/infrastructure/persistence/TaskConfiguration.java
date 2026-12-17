package vedu.tasks.infrastructure.persistence;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vedu.tasks.application.TaskService;
import vedu.tasks.application.ports.*;
import vedu.teams.application.TeamService;
import vedu.teams.application.ports.*;

@Configuration(proxyBeanMethods = false)
class TaskConfiguration {
  @Bean TaskService taskService(TeamService teams, TaskStore store, TaskReader reader,
                                AssignmentOutbox outbox, Changes changes, Transactions tx) {
    return new TaskService(teams, store, reader, outbox, changes, tx);
  }
}
