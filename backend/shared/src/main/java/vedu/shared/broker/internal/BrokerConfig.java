package vedu.shared.broker.internal;

import java.util.Map;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.DefaultJacksonJavaTypeMapper;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import vedu.shared.broker.api.SendEmailMessage;

@Configuration
class BrokerConfig {
  // Keep the AMQP type ID stable across Java package renames.
  private static final String SEND_EMAIL_TYPE_ID = "ru.veduteam.vedu.shared.broker.api.SendEmailMessage";

  @Bean
  TopicExchange brokerExchange() {
    return new TopicExchange(BrokerTopology.EXCHANGE, true, false);
  }

  @Bean
  Queue emailQueue() {
    return QueueBuilder.durable(BrokerTopology.EMAIL_QUEUE).build();
  }

  @Bean
  Binding emailBinding(Queue emailQueue, TopicExchange brokerExchange) {
    return BindingBuilder.bind(emailQueue).to(brokerExchange).with(BrokerTopology.EMAIL_BINDING_KEY);
  }

  @Bean
  JacksonJsonMessageConverter messageConverter() {
    var converter = new JacksonJsonMessageConverter();
    var typeMapper = (DefaultJacksonJavaTypeMapper) converter.getJavaTypeMapper();
    typeMapper.setTrustedPackages(SendEmailMessage.class.getPackageName());
    typeMapper.setIdClassMapping(Map.of(SEND_EMAIL_TYPE_ID, SendEmailMessage.class));
    return converter;
  }
}
