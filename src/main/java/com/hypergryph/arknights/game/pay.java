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
        result.put("alertMinor", false);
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
        if (id == null || !id.matches(orderIdDao.LOCAL_PREFIX + "[0-9]{16}")) {
            ArknightsApplication.LOGGER.warn("[pay] confirmOrder rejected: invalid local order id");
            return reply(1);
        }
        JSONObject result = settle(secret, id);
        ArknightsApplication.LOGGER.info("[pay] confirmOrder result={} shopType={} quantity={}",
                result.get("result"), result.get("shopType"), result.get("quantity"));
        return result;
    }

    @PostMapping("/pollUnconfirmedOrders")
    public JSONObject pollUnconfirmedOrders(@RequestHeader("secret") String secret) {
        if (account(secret) == null) return reply(1);
        List<String> ids = orderIdDao.pending(secret);
        if (!ids.isEmpty()) ArknightsApplication.LOGGER.info("[pay] pollUnconfirmedOrders pending={}", ids.size());
        return pendingOrders(ids);
    }

    // A poll can be retried or dropped. Only confirmOrder (or login recovery) may consume an order.
    static JSONObject pendingOrders(List<String> ids) {
        JSONObject result = reply(0);
        for (String id : ids) {
            JSONObject info = new JSONObject(true);
            info.put("id", id);
            info.put("type", 0); // UnconfirmedOrderSourceType.UNREDEEMED
            result.getJSONArray("orderList").add(info);
        }
        return result;
    }

    // Claim and save in the same database transaction. Retried confirmations are read-only.
    static JSONObject settle(String secret, String requested) {
        TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(
                ArknightsApplication.jdbcTemplate.getDataSource()));
        return tx.execute(transaction -> {
            Account account = account(secret);
            if (account == null) return reply(1);
            List<String> ids = requested == null ? orderIdDao.pending(secret) : List.of(requested);
            JSONObject result = reply(0);
            if (ids.isEmpty()) return result;
            String json = ArknightsApplication.jdbcTemplate.queryForObject(
                    "SELECT `user` FROM account WHERE uid=? AND secret=? AND ban=0 FOR UPDATE",
                    String.class, account.getUid(), secret);
            JSONObject user = JSON.parseObject(json);
            boolean changed = false;
            for (String id : ids) {
                JSONObject order = orderIdDao.queryAllByOrderId(id);
                if (order == null || !secret.equals(order.getString("secret"))) {
                    if (requested != null) return reply(1);
                    continue;
                }
                String goodId = order.getString("good_id");
                if (order.getIntValue("times") == orderIdDao.CLAIMED) {
                    if (requested == null) continue;
                    JSONObject saved = orderIdDao.receipt(id);
                    // Never re-grant an older build's order that has no stored receipt.
                    if (saved == null) return confirmation(order, new JSONArray(), new JSONArray(), new JSONObject());
                    JSONObject modified = new JSONObject(true);
                    restoreCurrentValues(modified, user, saved.getJSONObject("fields"));
                    return confirmation(order, saved.getJSONArray("items"), saved.getJSONArray("checkInItems"), modified);
                }
                if (order.getIntValue("times") != orderIdDao.READY ||
                        !available(user, goodId, order.getIntValue("store_id")) || !orderIdDao.claim(secret, id)) {
                    if (requested != null) return reply(1);
                    continue;
                }
                JSONObject changes = new JSONObject(true);
                JSONObject cash = getCashGood(goodId);
                JSONArray daily = new JSONArray();
                JSONArray granted;
                if (cash != null) {
                    granted = new JSONArray();
                    grantCash(user, goodId, cash, changes, granted);
                } else {
                    granted = GPGoodGrant.grant(user, MonthlyCard.findGood(goodId), account.getUid(), changes, daily);
                }
                JSONObject receipt = makeReceipt(granted, changes);
                receipt.put("checkInItems", daily);
                orderIdDao.saveReceipt(id, receipt);
                changed = true;
                if (requested != null) result = confirmation(order, granted, daily, changes);
            }
            if (changed && userDao.setUserData(account.getUid(), user) != 1)
                throw new IllegalStateException("Failed to persist local order");
            return result;
        });
    }

    static JSONObject confirmation(JSONObject order, JSONArray items, JSONArray daily, JSONObject changes) {
        JSONObject result = reply(0);
        String goodId = order.getString("good_id");
        result.put("goodId", goodId);
        result.put("quantity", 1);
        result.put("displayName", order.getString("product_name"));
        result.put("shopType", goodId.startsWith("CS_") ? 0 : 2); // PayConfirmOrderShopType.CASH / GP
        JSONObject goods = new JSONObject(true);
        goods.put("items", items);
        goods.put("checkInItems", daily == null ? new JSONArray() : daily);
        result.put("receiveItems", goods);
        result.getJSONObject("playerDataDelta").put("modified", changes);
        return result;
    }

    // Keep only reward details and changed field names. A retry must use current balances.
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
