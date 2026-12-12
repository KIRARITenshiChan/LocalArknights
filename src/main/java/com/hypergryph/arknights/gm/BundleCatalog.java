package com.hypergryph.arknights.gm;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hypergryph.arknights.ArknightsApplication;
import com.hypergryph.arknights.core.shop.GPGoodGrant;
import com.hypergryph.arknights.core.work.consumableNumberG;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;

/** Offline archive. Only the bundled definitions can authorize a complete grant. */
final class BundleCatalog {
    record Item(String id, String name, String type, int count) {}
    record Bundle(String id, String name, String category, Long start, Long end,
                  String source, String note, List<Item> items) {}

    private static final Map<String, Bundle> BUNDLES = load();
    private static final Set<String> VOUCHERS = Set.of("OPTIONAL_VOUCHER_PICK", "MATERIAL_ISSUE_VOUCHER",
            "VOUCHER_PICK", "VOUCHER_SKIN", "VOUCHER_LEVELMAX_5", "VOUCHER_LEVELMAX_6",
            "VOUCHER_SKILL_SPECIALLEVELMAX_4", "VOUCHER_SKILL_SPECIALLEVELMAX_5", "VOUCHER_SKILL_SPECIALLEVELMAX_6",
            "VOUCHER_ELITE_II_4", "VOUCHER_ELITE_II_5", "VOUCHER_ELITE_II_6",
            "EXCLUSIVE_TKT_GACHA", "EXCLUSIVE_TKT_GACHA_10");

    private static Map<String, Bundle> load() {
        Map<String, Bundle> result = new LinkedHashMap<>();
        try (var input = BundleCatalog.class.getResourceAsStream("/history-bundles.json")) {
            for (var bundle : new ObjectMapper().readValue(input, Bundle[].class)) {
                if (!bundle.id().matches("GP_[A-Za-z0-9_]{1,77}") || bundle.name().isBlank()
                        || bundle.items().isEmpty() || result.putIfAbsent(bundle.id(), bundle) != null)
                    throw new IllegalArgumentException("无效或重复的礼包编号 " + bundle.id());
                for (Item item : bundle.items()) {
                    if (!item.id().matches("[a-zA-Z0-9_@#-]{1,100}") || item.name().isBlank()
                            || item.type().isBlank() || item.count() <= 0 || item.count() > 10_000_000)
                        throw new IllegalArgumentException("无效的礼包奖励 " + bundle.id());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Collections.unmodifiableMap(result);
    }

    static Collection<Bundle> all() { return BUNDLES.values(); }
    static Bundle find(String id) { return BUNDLES.get(id); }

    // The caller holds the save lock and commits this private copy only after every line succeeds.
    static Rewards.Change apply(JSONObject user, Bundle bundle) {
        var paths = new LinkedHashSet<String>();
        var lines = new JSONArray();
        var collectibles = new JSONObject(true);
        long now = ArknightsApplication.getTimestamp();
        for (Item item : bundle.items()) {
            String id = item.id(), type = item.type();
            var line = new JSONObject(true);
            line.put("id", id);
            line.put("type", type);
            line.put("count", item.count());
            var reward = Rewards.lookup(id);
            if (reward != null && reward.type().equals(type)) {
                paths.addAll(Rewards.apply(user, reward, item.count()).paths());
            } else if (VOUCHERS.contains(type) || "RENAMING_CARD".equals(type)) {
                JSONObject definition = ArknightsApplication.itemTable.getJSONObject(id);
                if (definition == null || !type.equals(definition.getString("itemType")))
                    throw new IllegalArgumentException("当前版本未收录 " + id + "，整包已取消");
                if ("RENAMING_CARD".equals(type)) {
                    // /user/rebindNickName consumes the common inventory key.
                    JSONObject inventory = Rewards.object(user, "inventory");
                    inventory.put("renamingCard", Rewards.balance(inventory, "renamingCard", item.count()));
                    paths.add("inventory.renamingCard");
                } else {
                    addVoucher(user, id, item.count());
                    paths.add("consumable." + id);
                }
            } else if (item.count() != 1 || !GPGoodGrant.grantCollectible(user, collectibles, line, now)) {
                throw new IllegalArgumentException("尚不支持 " + item.name() + "，整包已取消");
            }
            lines.add(line);
        }
        for (String node : collectibles.keySet()) {
            JSONObject delta = collectibles.getJSONObject(node);
            for (String group : delta.keySet()) {
                if (delta.get(group) instanceof JSONObject entries) {
                    for (String key : entries.keySet()) paths.add(node + "." + group + "." + key);
                } else paths.add(node + "." + group);
            }
        }
        return new Rewards.Change(lines, paths);
    }

    private static void addVoucher(JSONObject user, String id, int count) {
        if (!user.containsKey("consumable")) user.put("consumable", new JSONObject(true));
        JSONObject consumable = Rewards.object(user, "consumable");
        if (!consumable.containsKey(id)) consumable.put(id, new JSONObject(true));
        JSONObject stacks = Rewards.object(consumable, id);
        for (String key : stacks.keySet()) {
            JSONObject stack = Rewards.object(stacks, key);
            if (stack.getLongValue("ts") == -1) {
                stack.put("count", Rewards.balance(stack, "count", count));
                return;
            }
        }
        // Never overwrite an existing timed stack. A voucher does not open its original pool.
        int number = consumableNumberG.nextItemNumber(consumable);
        if (number < 0) throw new IllegalArgumentException("消耗品序号超出范围");
        JSONObject stack = new JSONObject(true);
        stack.put("count", count);
        stack.put("ts", -1);
        stacks.put(Integer.toString(number), stack);
    }
}
