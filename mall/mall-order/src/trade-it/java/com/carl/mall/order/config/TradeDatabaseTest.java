package com.carl.mall.order.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.core.io.FileSystemResource;
import org.testcontainers.containers.MySQLContainer;
import java.sql.*;
import static org.junit.jupiter.api.Assertions.*;

/** 仅 -Ptrade-it 时编译。所有 DDL 和测试数据只写一次性容器。 */
class TradeDatabaseTest {
    private MySQLContainer<?> mysql() {
        return new MySQLContainer<>("mysql:8.0").withDatabaseName("mall_db");
    }

    private void prepare(MockEnvironment env, MySQLContainer<?> mysql, String name) throws SQLException {
        mysql.start();
        String key = "MALL_SHARD_" + name;
        env.setProperty(key+"_URL",mysql.getJdbcUrl());
        env.setProperty(key+"_USER",mysql.getUsername());
        env.setProperty(key+"_PASS",mysql.getPassword());
        try (Connection c = mysql.createConnection("")) {
            boolean biz = name.equals("BIZ");
            if (biz) ScriptUtils.executeSqlScript(c,new FileSystemResource("../../deploy/biz-init.sql"));
            ScriptUtils.executeSqlScript(c,new FileSystemResource("../sql/" +
                    (biz ? "017_biz_trade.sql" : "018_flash_trade.sql")));
        }
    }

    @Test void writesAndRollbacks() throws Exception {
        try (var biz=mysql(); var ds0=mysql(); var ds1=mysql()) {
            var env = new MockEnvironment();
            prepare(env,biz,"BIZ");
            prepare(env,ds0,"DS0");
            prepare(env,ds1,"DS1");
            var source = new ShardingDataSourceConfig(env).shardingDataSource();
            try {
                var jdbc = new JdbcTemplate(source);
                var tx = new org.springframework.transaction.support.TransactionTemplate(
                        new org.springframework.jdbc.datasource.DataSourceTransactionManager(source));
                for (int i=0; i<5; i++) {
                    int slot = i;
                    String no = "20261217080000012345" + i;
                    jdbc.update("INSERT INTO t_order (route_slot,id,user_id,order_no,shop_id,address_lng,address_lat,total,pay_amount,activity_item_id) VALUES (?,?,?,?,1,0,0,10,10,?)",
                            slot,100L+i,100L+i,no,i==4 ? null : 8L);
                    assertEquals(Integer.valueOf(slot),jdbc.queryForObject(
                            "SELECT route_slot FROM t_order WHERE order_no=?",Integer.class,no));
                    tx.executeWithoutResult(status -> {
                        jdbc.update("INSERT INTO t_outbox (route_slot,id,user_id,order_no,event_type,payload) VALUES (?,?,?,?,'probe','{}')",
                                slot,100L+slot,100L+slot,no);
                        status.setRollbackOnly();
                    });
                    var instance = i==4 ? biz : (i%2==0 ? ds0 : ds1);
                    String physical = i==4 ? "biz_t_order" : "flash_t_order_"+(i/2);
                    try (Connection c=instance.createConnection(""); Statement st=c.createStatement();
                         ResultSet rs=st.executeQuery("SELECT order_no FROM "+physical)) {
                        assertTrue(rs.next());
                        assertEquals(no,rs.getString(1));
                        assertFalse(rs.next());
                    }
                }
                assertEquals(Integer.valueOf(0),jdbc.queryForObject("SELECT COUNT(*) FROM t_outbox", Integer.class));
                assertEquals(Integer.valueOf(5),jdbc.queryForObject("SELECT COUNT(*) FROM t_order", Integer.class));
            } finally {
                if (source instanceof AutoCloseable closeable) closeable.close();
            }
        }
    }
}
