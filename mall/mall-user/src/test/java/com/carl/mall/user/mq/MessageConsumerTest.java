package com.carl.mall.user.mq;

import com.carl.mall.user.service.MessageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MessageConsumerTest {
    @Test void rollBackFailedDeliveryAndIgnoreRedelivery() throws Exception {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:messages;MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
        var jdbc = new JdbcTemplate(ds);
        jdbc.execute("create table t_shop(id bigint,owner_user_id bigint,deleted int)");
        jdbc.execute("insert into t_shop values(1,100,0)");
        jdbc.execute("create table t_message_receipt(event_id varchar(64),routing_key varchar(64),primary key(event_id,routing_key))");
        var service = mock(MessageService.class);
        var consumer = new MessageConsumer(service,jdbc,new ObjectMapper());
        var properties = new MessageProperties();
        properties.setMessageId("10001");
        properties.setReceivedRoutingKey("order.paid");
        var message = new Message(new ObjectMapper().writeValueAsBytes(
                java.util.Map.of("orderNo","test","shopId",1)),properties);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        doThrow(new IllegalStateException()).doNothing().when(service)
                .insert(eq(100L),eq("ORDER_PAID"),anyString(),anyString(),eq("test"));
        assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->consumer.onOrderEvent(message)));
        assertEquals(0,jdbc.queryForObject("select count(*) from t_message_receipt",Integer.class));
        for(int i=0;i<2;i++) tx.executeWithoutResult(s->consumer.onOrderEvent(message));
        assertEquals(1,jdbc.queryForObject("select count(*) from t_message_receipt",Integer.class));
        verify(service,times(2)).insert(eq(100L),eq("ORDER_PAID"),anyString(),anyString(),eq("test"));
    }
}
