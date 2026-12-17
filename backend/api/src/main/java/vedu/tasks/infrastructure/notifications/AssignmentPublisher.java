package vedu.tasks.infrastructure.notifications;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vedu.shared.broker.api.BrokerClient;
import vedu.shared.broker.api.BrokerPublishException;

@Component
class AssignmentPublisher {
  private final AssignmentRows rows;
  private final BrokerClient broker;

  AssignmentPublisher(AssignmentRows rows, BrokerClient broker) {
    this.rows = rows;
    this.broker = broker;
  }

  @Scheduled(fixedDelay = 1000)
  void publish() {
    for (int count = 0; count < 50; count++) {
      var pending = rows.claim();
      if (pending.isEmpty()) return;
      var event = pending.get();
      try {
        broker.publish(event);
        rows.published(event.messageId());
      } catch (BrokerPublishException failure) {
        System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "Assignment publication deferred");
        return;
      }
    }
  }
}
