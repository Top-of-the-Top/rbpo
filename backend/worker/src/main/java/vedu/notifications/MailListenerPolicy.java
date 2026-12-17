package vedu.notifications;

import java.io.IOException;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.listener.ListenerExecutionFailedException;
import org.springframework.amqp.rabbit.config.ContainerCustomizer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.stereotype.Component;

@Component
final class MailListenerPolicy implements ContainerCustomizer<SimpleMessageListenerContainer> {
  @Override
  public void configure(SimpleMessageListenerContainer container) {
    var fallback = container.getErrorHandler();
    container.setErrorHandler(failure -> {
      if (failure instanceof ListenerExecutionFailedException && !(failure.getCause() instanceof IOException)) {
        // Conversion can fail before the manual-ack listener receives a delivery tag.
        throw new AmqpRejectAndDontRequeueException("Unreadable mail job", true, null);
      }
      fallback.handleError(failure);
    });
  }
}
