package com.hypergryph.arknights.core.dao;

import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;

import java.util.List;
import java.util.Map;

public class orderIdDao {
    public  orderIdDao() {
    }

    public static String queryOrderIdBtSecret(String secret) {
        String sql = "SELECT order_id FROM orders WHERE secret = ? AND times >= 0 AND order_id LIKE ? ORDER BY id DESC LIMIT 1";
        List<String> list = ArknightsApplication.jdbcTemplate.queryForList(sql, String.class, secret, LOCAL_PREFIX + "%");
        return list.isEmpty() ? null : list.get(0);
    }

    public static JSONObject queryAllByOrderId(String order_id) {
        String sql = "SELECT * FROM orders WHERE order_id = ?";
        List<Map<String, Object>> list = ArknightsApplication.jdbcTemplate.queryForList(sql, order_id);
        if (list.isEmpty()) {
            return null;
        }
        return new JSONObject(list.get(0));
    }

    public static JSONObject queryAllBySecret(String secret) {
        String sql = "SELECT * FROM orders WHERE secret = ? AND times >= 0 AND order_id LIKE ? ORDER BY id DESC LIMIT 1";
        List<Map<String, Object>> list = ArknightsApplication.jdbcTemplate.queryForList(sql, secret, LOCAL_PREFIX + "%");
        if (list.isEmpty()) {
            return null;
        }
        return new JSONObject(list.get(0));
    }

    public static int UpdateTable(String secret, String orderId, String goodId, int storeId, int price, String pName, int times, long create_time) {
        String sql = "INSERT INTO orders (secret, order_id, good_id, store_id, price, product_name, times, create_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        return ArknightsApplication.jdbcTemplate.update(sql, secret, orderId, goodId, storeId, price, pName, times, create_time);
    }

    // Only new local simulations use this prefix. Legacy orders have no reliable receipt.
    public static final String LOCAL_PREFIX = "97";
    public static final int READY = -1;
    public static final int CLAIMED = -2;

    public static void poll(String id, int wait) {
        ArknightsApplication.jdbcTemplate.update(
                "UPDATE orders SET times = IF(times >= ?, ?, times + 1) WHERE order_id = ? AND times >= 0",
                wait, READY, id);
    }

    public static List<String> pending(String secret) {
        return ArknightsApplication.jdbcTemplate.queryForList(
                "SELECT order_id FROM orders WHERE secret = ? AND times = ? AND order_id LIKE ? ORDER BY id",
                String.class, secret, READY, LOCAL_PREFIX + "%");
    }

    public static boolean claim(String secret, String id) {
        return ArknightsApplication.jdbcTemplate.update(
                "UPDATE orders SET times = ? WHERE secret = ? AND order_id = ? AND times = ?",
                CLAIMED, secret, id, READY) == 1;
    }

    // Keep the original orders schema compatible with the other launcher profiles.
    public static void ensureReceiptTable() {
        ArknightsApplication.jdbcTemplate.execute(
                "CREATE TABLE IF NOT EXISTS localak_order_receipt (" +
                "order_id CHAR(18) PRIMARY KEY, receipt MEDIUMTEXT NOT NULL) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
    }

    public static void saveReceipt(String orderId, JSONObject receipt) {
        ArknightsApplication.jdbcTemplate.update(
                "INSERT INTO localak_order_receipt (order_id, receipt) VALUES (?, ?)",
                orderId, receipt.toJSONString());
    }

    public static JSONObject receipt(String orderId) {
        List<String> rows = ArknightsApplication.jdbcTemplate.queryForList(
                "SELECT receipt FROM localak_order_receipt WHERE order_id = ?", String.class, orderId);
        return rows.isEmpty() ? null : JSONObject.parseObject(rows.get(0));
    }

    public static int insertTable() {
        String sql = "SET NAMES utf8mb4;\n" +
                "SET FOREIGN_KEY_CHECKS = 0;\n" +
                "DROP TABLE IF EXISTS `orders`;\n" +
                "CREATE TABLE `orders` (\n" +
                "\t`id` INT NOT NULL AUTO_INCREMENT,\n" +
                "\t`secret` VARCHAR ( 255 ) CHARACTER \n" +
                "\tSET utf8mb4 COLLATE utf8mb4_bin NULL DEFAULT NULL,\n" +
                "\t`order_id` VARCHAR ( 255 ) CHARACTER \n" +
                "\tSET utf8mb4 COLLATE utf8mb4_bin NULL DEFAULT NULL,\n" +
                "\t`store_id` INT NULL DEFAULT NULL,\n" +
                "\t`times` INT NULL DEFAULT NULL,\n" +
                "\t`price` INT NULL DEFAULT NULL,\n" +
                "\t`create_at` LONG NULL DEFAULT NULL,\n" +
                "\t`good_id` VARCHAR ( 255 ) CHARACTER \n" +
                "\tSET utf8mb4 COLLATE utf8mb4_bin NULL DEFAULT NULL,\n" +
                "\t`product_name` VARCHAR ( 255 ) CHARACTER \n" +
                "\tSET utf8mb4 COLLATE utf8mb4_bin NULL DEFAULT NULL,\n" +
                "\tPRIMARY KEY USING BTREE ( `id` ) \n" +
                ") ENGINE = INNODB CHARACTER \n" +
                "SET = utf8mb4 COLLATE = utf8mb4_bin ROW_FORMAT = Dynamic;\n" +
                "SET FOREIGN_KEY_CHECKS = 1;";
        return ArknightsApplication.jdbcTemplate.update(sql);
    }

    public static List tableExists(String table_name) {
        String sql = "SHOW TABLES LIKE ?";
        Object[] params = new Object[]{table_name};
        return ArknightsApplication.jdbcTemplate.queryForList(sql, params);
    }
}
