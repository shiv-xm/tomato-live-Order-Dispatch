package com.tomato.dispatch;

import com.tomato.config.RabbitMQConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class DispatchConsumer {

    private static final Logger log = LoggerFactory.getLogger(DispatchConsumer.class);

    private final DispatchService dispatchService;

    public DispatchConsumer(DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @RabbitListener(queues = RabbitMQConfig.DISPATCH_QUEUE)
    public void onDispatchMessage(DispatchMessage message) {
        log.debug("Received dispatch message {} for order {} ({})",
                message.messageId(), message.orderId(), message.eventType());
        dispatchService.processDispatchMessage(message);
    }
}

