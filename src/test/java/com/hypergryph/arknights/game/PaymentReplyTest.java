package com.hypergryph.arknights.game;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PaymentReplyTest {
    @Test void pollOnlyAdvertisesIdentifiersReadByTheClient() {
        var ids = List.of("970000000000000001", "970000000000000002");
        var body = JSON.parseObject(pay.pendingOrders(ids).toJSONString());
        JSONArray orders = body.getJSONArray("orderList");
        assertEquals(ids.size(), orders.size());
        for (int i = 0; i < orders.size(); i++) {
            var order = assertInstanceOf(JSONObject.class, orders.get(i));
            assertEquals(Set.of("id", "type"), order.keySet());
            assertEquals(ids.get(i), order.get("id"));
            assertEquals(0, order.get("type"));
        }
        assertFalse(body.containsKey("receiveItems"));
        assertTrue(body.getJSONObject("playerDataDelta").getJSONObject("modified").isEmpty());
        assertTrue(pay.pendingOrders(List.of()).getJSONArray("orderList").isEmpty());
    }

    @Test void confirmationDescribesOnePurchaseAndKeepsDailyItemsSeparate() {
        for (String id : List.of("CS_1_r7", "GP_mCard_1")) {
            var order = new JSONObject();
            order.put("good_id", id);
            order.put("product_name", "Local");
            order.put("secret", "private");
            var items = JSON.parseArray("[{\"id\":\"4002\",\"count\":1}]");
            var daily = id.startsWith("GP_") ? JSON.parseArray("[{\"id\":\"4003\",\"count\":200}]") : null;
            var body = JSON.parseObject(pay.confirmation(order, items, daily, new JSONObject()).toJSONString());
            assertEquals(0, body.get("result"));
            assertEquals(id, body.get("goodId"));
            assertEquals("Local", body.get("displayName"));
            assertEquals(1, body.get("quantity"));
            assertEquals(id.startsWith("GP_") ? 2 : 0, body.get("shopType"));
            assertEquals(items, body.getJSONObject("receiveItems").get("items"));
            assertEquals(daily == null ? new JSONArray() : daily, body.getJSONObject("receiveItems").get("checkInItems"));
            assertFalse(body.toJSONString().contains("private"));
            assertFalse(body.toJSONString().contains("$ref"));
        }
    }

    @Test void repeatedConfirmationUsesLiveBalancesAndNeverRestoresSpentItems() {
        JSONObject changes = JSON.parseObject("{\"status\":{\"androidDiamond\":12345},\"inventory\":{\"30013\":1}}");
        JSONObject receipt = pay.makeReceipt(new JSONArray(), changes);
        assertFalse(receipt.toJSONString().contains("12345"));
        JSONObject user = JSON.parseObject("{\"status\":{\"androidDiamond\":2,\"gold\":9},\"inventory\":{}}");
        JSONObject modified = new JSONObject();
        pay.restoreCurrentValues(modified, user, JSON.parseObject(receipt.toJSONString()).getJSONObject("fields"));
        assertEquals(Set.of("androidDiamond"), modified.getJSONObject("status").keySet());
        assertEquals(2, modified.getJSONObject("status").get("androidDiamond"));
        assertEquals(0, modified.getJSONObject("inventory").get("30013"));
        assertTrue(user.getJSONObject("inventory").isEmpty());
    }
}
