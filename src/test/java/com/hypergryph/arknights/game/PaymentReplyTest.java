package com.hypergryph.arknights.game;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PaymentReplyTest {
    @Test void pollSerializesOrderObjectsAndKeepsEachRewardSeparate() {
        JSONObject result = pay.orderReply();
        for (int i = 1; i <= 2; i++) {
            JSONObject order = new JSONObject();
            order.put("order_id", "97000000000000000" + i);
            order.put("good_id", "good" + i);
            order.put("store_id", 100 + i);
            order.put("secret", "private");
            pay.appendOrder(result, order, JSON.parseArray("[{\"id\":\"4002\",\"count\":" + i + "}]"));
        }
        String json = result.toJSONString();
        assertFalse(json.contains("$ref"));
        assertFalse(json.contains("private"));
        JSONObject body = JSON.parseObject(json);
        assertEquals(List.of("970000000000000001", "970000000000000002"), body.getJSONArray("orderIdList"));
        JSONArray orders = body.getJSONArray("orderList");
        assertEquals(2, orders.size());
        for (int i = 0; i < 2; i++) {
            JSONObject order = assertInstanceOf(JSONObject.class, orders.get(i));
            assertEquals(body.getJSONArray("orderIdList").get(i), order.get("orderId"));
            assertEquals("good" + (i + 1), order.get("goodId"));
            assertEquals(101 + i, order.get("storeId"));
            JSONArray items = order.getJSONObject("receiveItems").getJSONArray("items");
            assertEquals(1, items.size());
            assertEquals(i + 1, items.getJSONObject(0).get("count"));
        }
        assertEquals(2, body.getJSONObject("receiveItems").getJSONArray("items").size());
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
