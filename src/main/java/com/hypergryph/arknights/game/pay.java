package com.hypergryph.arknights.game;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.JSONArray;
import com.hypergryph.arknights.ArknightsApplication;
import com.hypergryph.arknights.core.dao.orderIdDao;
import com.hypergryph.arknights.core.dao.userDao;
import com.hypergryph.arknights.core.pojo.Account;
import com.hypergryph.arknights.core.monthlycard.MonthlyCard;
import com.hypergryph.arknights.core.shop.GPGoodGrant;
import com.hypergryph.arknights.core.shop.ShopPurchase;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import static com.hypergryph.arknights.core.work.getProduct.*;

/** Local-only test orders. No payment processor, callback, or external QR destination. */
@RestController
@RequestMapping("/pay")
public class pay {
    private static final SecureRandom RNG = new SecureRandom();

    private static JSONObject reply(int code) {
        JSONObject result = new JSONObject(true);
        result.put("result", code);
        JSONObject delta = new JSONObject(true);
        delta.put("modified", new JSONObject(true));
        delta.put("deleted", new JSONObject(true));
        result.put("playerDataDelta", delta);
        result.put("pushMessage", new JSONArray());
        result.put("orderIdList", new JSONArray());
        result.put("orderList", new JSONArray());
        return result;
    }

    private static Account account(String secret) {
        if (secret == null || secret.isBlank() || !ArknightsApplication.enableServer) return null;
        List<Account> accounts = userDao.queryAccountBySecret(secret);
        return accounts.size() == 1 && accounts.get(0).getBan() != 1L ? accounts.get(0) : null;
    }

    private static boolean available(JSONObject user, String id, int store) {
        JSONObject product = getProduct(store);
        if (product == null || id == null || !id.equals(product.getString("product_id"))) return false;
        if (getCashGood(id) != null) return true;
        JSONObject gp = MonthlyCard.findGood(id);
        if (gp == null || (!MonthlyCard.isMonthlyCard(gp) && (gp.getJSONArray("items") == null
                || gp.getJSONArray("items").isEmpty()))) return false;
        JSONArray items = gp.getJSONArray("items");
        for (int i = 0; items != null && i < items.size(); i++) {
            if (!GPGoodGrant.supports(items.getJSONObject(i).getString("type"))) return false;
        }
        String[] path = ShopPurchase.gpShopPath(id);
        return path == null || ShopPurchase.checkAvailCount(gp, user, path, id, 1) == null;
    }

    @PostMapping("/createOrder")
    public JSONObject createOrder(@RequestHeader("secret") String secret, @RequestBody JSONObject body) {
        Account account = account(secret);
        String goodId = body.getString("goodId");
        int storeId = body.getIntValue("storeId");
        if (account == null || !available(JSON.parseObject(account.getUser()), goodId, storeId)) return reply(1);
        JSONObject product = getProduct(storeId);
        String orderId = orderIdDao.LOCAL_PREFIX + String.format(java.util.Locale.ROOT, "%016d",
                RNG.nextLong(10_000_000_000_000_000L));
        JSONObject result = reply(0);
        JSONObject extension = new JSONObject();
        int price = product.getIntValue("price");
        String pName = "【本地模拟】" + product.getString("name");
        long create_time = ArknightsApplication.getTimestamp();
        extension.put("appCode", "7318def77669979d");
        extension.put("amount", price);
        extension.put("productName", pName);
        JSONObject ext2 = new JSONObject();
        ext2.put("appStoreProductId", goodId);
        ext2.put("harmonyProductId", goodId);
        extension.put("uid", account.getUid());
        extension.put("outOrderId", orderId);
        extension.put("ts", create_time);
        ext2.put("platform", 2);
        ext2.put("sign", "0cf6ed10808afa887cab5ab747e11e1e");
        extension.put("extension", ext2);
        result.put("orderId", orderId);
        String ext_string = JSON.toJSONString(extension);
        result.put("extension", ext_string);
        result.put("alertMinor", 0);
        orderIdDao.UpdateTable(secret, orderId, goodId, storeId, price, pName, 0, create_time);
        return result;
    }

    @GetMapping("/order/v1/state")
    public JSONObject getOrderState(@RequestParam("orderId") String orderId) {
        JSONObject result = new JSONObject();
        JSONObject data = new JSONObject();
        if (!orderId.matches(orderIdDao.LOCAL_PREFIX + "[0-9]{16}")) return reply(1);
        int wait = Math.max(0, ArknightsApplication.serverConfig.getJSONObject("pay").getIntValue("time"));
        orderIdDao.poll(orderId, wait);
        JSONObject product = orderIdDao.queryAllByOrderId(orderId);
        if (product == null) return reply(1);
        long createTime = product.getLong("create_at");
        String productName  = product.getString("product_name");
        int amount = product.getInteger("price");
        data.put("productName", productName);
        data.put("amount", amount);
        data.put("createTime", createTime);
        data.put("productType", 2);
        data.put("appCode", "7318def77669979d");
        data.put("orderId", orderId);
        data.put("orderType", 0);
        data.put("pc", 1);
        result.put("data", data);
        result.put("type", "A");
        boolean ready = product.getIntValue("times") < 0;
        result.put("status", ready ? 0 : 101);
        result.put("msg", ready ? "本地模拟完成" : "本地模拟中");
        return result;
    }

    @PostMapping("/getUnconfirmedOrderIdList")
    public JSONObject pending(@RequestHeader("secret") String secret) {
        if (account(secret) == null) return reply(1);
        JSONObject result = reply(0);
        result.getJSONArray("orderIdList").addAll(orderIdDao.pending(secret));
        return result;
    }

    @PostMapping("/confirmOrder")
    public JSONObject confirmOrder(@RequestHeader("secret") String secret, @RequestBody JSONObject body) {
        String id = body.getString("orderId");
        if (id == null || !id.matches(orderIdDao.LOCAL_PREFIX + "[0-9]{16}")) return reply(1);
        return settle(secret, id);
    }

    @PostMapping("/pollUnconfirmedOrders")
    public JSONObject pollUnconfirmedOrders(@RequestHeader("secret") String secret) {
        return settle(secret, null);
    }

    // Claim and save in the same database transaction. Retried confirmations are read-only.
    static JSONObject settle(String secret, String requested) {
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(
                ArknightsApplication.jdbcTemplate.getDataSource()));
        return tx.execute(transaction -> {
            Account account = account(secret);
            if (account == null) return reply(1);
            List<String> ids = requested == null ? orderIdDao.pending(secret) : List.of(requested);
            JSONObject result = orderReply();
            JSONObject modified = result.getJSONObject("playerDataDelta").getJSONObject("modified");
            if (ids.isEmpty()) return result;

            String json = ArknightsApplication.jdbcTemplate.queryForObject(
                    "SELECT `user` FROM account WHERE uid=? AND secret=? AND ban=0 FOR UPDATE",
                    String.class, account.getUid(), secret);
            JSONObject user = JSON.parseObject(json);
            for (String id : ids) {
                JSONObject order = orderIdDao.queryAllByOrderId(id);
                if (order == null || !secret.equals(order.getString("secret"))) return reply(1);
                String goodId = order.getString("good_id");
                if (order.getIntValue("times") == orderIdDao.CLAIMED) {
                    if (requested == null) continue;
                    result.put("goodId", goodId);
                    JSONObject saved = orderIdDao.receipt(id);
                    // An older build may have delivered this order without storing a receipt.
                    if (saved != null) {
                        result.getJSONObject("receiveItems").put("items", saved.getJSONArray("items"));
                        restoreCurrentValues(modified, user, saved.getJSONObject("fields"));
                    }
                    return result;
                }
                if (order.getIntValue("times") != orderIdDao.READY) return reply(1);
                if (!available(user, goodId, order.getIntValue("store_id"))) {
                    if (requested != null) return reply(1);
                    continue;
                }
                if (!orderIdDao.claim(secret, id)) continue;
                JSONObject changes = new JSONObject(true);
                JSONObject cash = getCashGood(goodId);
                JSONArray granted;
                if (cash != null) {
                    granted = new JSONArray();
                    grantCash(user, goodId, cash, changes, granted);
                } else {
                    granted = GPGoodGrant.grant(user, MonthlyCard.findGood(goodId), account.getUid(), changes);
                }
                orderIdDao.saveReceipt(id, makeReceipt(granted, changes));
                for (String node : changes.keySet()) {
                    ShopPurchase.mergeNode(modified, node, changes.getJSONObject(node));
                }
                appendOrder(result, order, granted);
            }
            if (!result.getJSONArray("orderIdList").isEmpty()) {
                if (userDao.setUserData(account.getUid(), user) != 1)
                    throw new IllegalStateException("Failed to persist local order");
            }
            return result;
        });
    }

    static JSONObject orderReply() {
        JSONObject result = reply(0);
        JSONObject received = new JSONObject(true);
        received.put("items", new JSONArray());
        result.put("receiveItems", received);
        return result;
    }

    // The PC client reads orderList as UnconfirmedOrderInfo[], not as string[].
    static void appendOrder(JSONObject result, JSONObject order, JSONArray granted) {
        String id = order.getString("order_id");
        String goodId = order.getString("good_id");
        JSONObject info = new JSONObject(true);
        info.put("orderId", id);
        info.put("goodId", goodId);
        info.put("storeId", order.getIntValue("store_id"));
        JSONObject received = new JSONObject(true);
        // Separate the per-order items from the combined list to avoid Fastjson $ref values.
        received.put("items", JSON.parseArray(granted.toJSONString()));
        info.put("receiveItems", received);
        result.getJSONArray("orderList").add(info);
        result.getJSONArray("orderIdList").add(id);
        result.put("goodId", goodId);
        result.getJSONObject("receiveItems").getJSONArray("items").addAll(granted);
    }

    // Keep only reward details and changed field names. A confirm after poll must
    // return current balances, even if another order was settled in between.
    static JSONObject makeReceipt(JSONArray granted, JSONObject modified) {
        JSONObject receipt = new JSONObject(true);
        JSONObject fields = new JSONObject(true);
        for (String node : modified.keySet()) {
            fields.put(node, new JSONArray(new ArrayList<>(modified.getJSONObject(node).keySet())));
        }
        receipt.put("items", granted);
        receipt.put("fields", fields);
        return receipt;
    }

    static void restoreCurrentValues(JSONObject modified, JSONObject user, JSONObject fields) {
        for (String node : fields.keySet()) {
            JSONObject current = user.getJSONObject(node);
            if (current == null) continue;
            JSONObject values = new JSONObject(true);
            for (String key : fields.getJSONArray(node).toJavaList(String.class)) {
                if (current.containsKey(key)) values.put(key, current.get(key));
                else if ("inventory".equals(node)) values.put(key, 0);
            }
            if (!values.isEmpty()) modified.put(node, values);
        }
    }

    private static void grantCash(JSONObject user, String id, JSONObject cash, JSONObject modified, JSONArray items) {
        int amount = ArknightsApplication.serverConfig.getJSONObject("pay").getBooleanValue("cashDoubleCount")
                ? cash.getIntValue("doubleCount") : Math.addExact(cash.getIntValue("diamondNum"), cash.getIntValue("plusNum"));
        JSONObject status = user.getJSONObject("status");
        JSONObject changes = new JSONObject(true);
        for (String key : List.of("androidDiamond", "iosDiamond")) {
            status.put(key, Math.addExact(status.getIntValue(key), amount));
            changes.put(key, status.get(key));
        }
        ShopPurchase.mergeNode(modified, "status", changes);
        ShopPurchase.recordPurchase(modified, user, new String[]{"CASH"}, id, 1, null, 0);
        JSONObject reward = new JSONObject(true);
        reward.put("id", "4002");
        reward.put("type", "DIAMOND");
        reward.put("count", amount);
        items.add(reward);
    }
}
