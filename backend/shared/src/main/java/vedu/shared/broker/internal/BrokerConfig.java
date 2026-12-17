package vedu.shared.broker.internal;

import java.util.Map;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.DefaultJacksonJavaTypeMapper;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vedu.shared.broker.api.SendAssignmentMessage;
import vedu.shared.broker.api.SendEmailMessage;
import vedu.shared.broker.api.SendOtpMessage;

@Configuration
class BrokerConfig {
  private static final String SEND_EMAIL_TYPE_ID = "ru.veduteam.vedu.shared.broker.api.SendEmailMessage";

  @Bean
  TopicExchange brokerExchange() {
    return new TopicExchange(BrokerTopology.EXCHANGE, true, false);
  }

  @Bean
  Queue emailQueue() {
    return QueueBuilder.durable(BrokerTopology.EMAIL_QUEUE)
        .quorum()
        .withArgument("x-delivery-limit", 3)
        .withArgument("x-delayed-retry-type", "failed")
        .withArgument("x-delayed-retry-min", 5000)
        .withArgument("x-delayed-retry-max", 30000)
        .withArgument("x-overflow", "reject-publish")
        .withArgument("x-dead-letter-strategy", "at-least-once")
        .deadLetterExchange("")
        .deadLetterRoutingKey("vedu.email.dlq")
        .build();
  }

  @Bean
  Queue emailDeadLetters() {
    return QueueBuilder.durable("vedu.email.dlq").quorum().build();
  }

  @Bean
  Queue otpQueue() {
    return QueueBuilder.durable("vedu.otp").quorum().ttl(300000).build();
  }

  @Bean
  Binding emailBinding(@Qualifier("emailQueue") Queue emailQueue, TopicExchange brokerExchange) {
    return BindingBuilder.bind(emailQueue).to(brokerExchange).with(BrokerTopology.EMAIL_BINDING_KEY);
  }

  @Bean
  Binding otpBinding(@Qualifier("otpQueue") Queue otpQueue, TopicExchange brokerExchange) {
    return BindingBuilder.bind(otpQueue).to(brokerExchange).with("otp.send");
  }

  @Bean
  JacksonJsonMessageConverter messageConverter() {
    var converter = new JacksonJsonMessageConverter();
    var typeMapper = (DefaultJacksonJavaTypeMapper) converter.getJavaTypeMapper();
    typeMapper.setTrustedPackages(SendEmailMessage.class.getPackageName());
    typeMapper.setIdClassMapping(Map.of(
        SEND_EMAIL_TYPE_ID, SendEmailMessage.class,
        "otp.v1", SendOtpMessage.class,
        "assignment.v1", SendAssignmentMessage.class));
    return converter;
  }
}
