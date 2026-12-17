package vedu;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.listener.ListenerExecutionFailedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
		"spring.config.import=classpath:worker-test.properties",
		"REDIS_HOST=localhost",
		"REDIS_PORT=6379",
		"REDIS_PASSWORD=test",
		"RABBITMQ_HOST=localhost",
		"RABBITMQ_PORT=5672",
		"RABBITMQ_USER=test",
		"RABBITMQ_PASSWORD=test"
})
class VeduWorkerApplicationTests {

	@Test
	void contextLoads() {
	}

	@Test
	void sr13UnreadableDeliveryIsRejectedEvenWithManualAcks(@Autowired RabbitListenerEndpointRegistry registry) {
		assertEquals(2, registry.getListenerContainers().size());
		for (var listener : registry.getListenerContainers()) {
			var handler = ((SimpleMessageListenerContainer) listener).getErrorHandler();
			var message = new Message("test-marker".getBytes());
			message.getMessageProperties().setHeader("__TypeId__", "obsolete.unsupported");
			var failure = new ListenerExecutionFailedException("Conversion failed",
					new IllegalArgumentException("Untrusted type"), message);
			var rejection = assertThrows(AmqpRejectAndDontRequeueException.class, () -> handler.handleError(failure));
			assertTrue(rejection.isRejectManual());
			assertNull(rejection.getCause());
			assertFalse(rejection.getMessage().contains("test-marker"));
		}
	}
}
