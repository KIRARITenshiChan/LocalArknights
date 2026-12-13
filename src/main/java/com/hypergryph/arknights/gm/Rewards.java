package com.hypergryph.arknights.gm;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import com.hypergryph.arknights.core.work.processArray;

import java.util.*;

import static java.util.Map.entry;

/** Only expose grants whose complete client delta is known. Paths, not old balances, are queued. */
final class Rewards {
    private static final Map<String, String> STATUS = Map.ofEntries(
        entry("GOLD", "gold"), entry("DIAMOND_SHD", "diamondShard"),
        entry("HGG_SHD", "hggShard"), entry("LGG_SHD", "lggShard"),
        entry("SOCIAL_PT", "socialPoint"), entry("AP_GAMEPLAY", "ap"),
        entry("TKT_TRY", "practiceTicket"), entry("TKT_RECRUIT", "recruitLicense"),
        entry("TKT_INST_FIN", "instantFinishTicket"), entry("TKT_GACHA", "gachaTicket"),
        entry("TKT_GACHA_10", "tenGachaTicket"), entry("CLASSIC_SHD", "classicShard"),
        entry("CLASSIC_TKT_GACHA", "classicGachaTicket"), entry("CLASSIC_TKT_GACHA_10", "classicTenGachaTicket"));
    private static final Set<String> INVENTORY = Set.of("MATERIAL", "CARD_EXP", "EPGS_COIN", "REP_COIN",
            "EXTERMINATION_AGENT", "TKT_GACHA_PRSV");
    private static final Set<String> RESOURCES = Set.of("4006", "3401", "EPGS_COIN", "REP_COIN",
            "EXTERMINATION_AGENT", "TKT_GACHA_PRSV");
    private static final Map<String, String> SPECIAL = Map.of(
            "RETRO_COIN", "retro.coin", "CRS_SHOP_COIN", "crisis.shop.coin",
            "CRS_SHOP_COIN_V2", "crisisV2.shop.coin", "AP_BASE", "building.status.labor.value");

    static boolean training(String type) {
        return type != null && type.matches("VOUCHER_(ELITE_II|SKILL_SPECIALLEVELMAX|LEVELMAX)_[456]");
    }

    record Reward(String id, String name, String type, String category, int limit) {}
    record Change(JSONArray items, Set<String> paths) {}

    static Reward lookup(String id) {
        if (id == null || !id.matches("[a-zA-Z0-9_]{1,80}")) return null;
        JSONObject def = ArknightsApplication.itemTable.getJSONObject(id);
        if (def != null) {
            String type = def.getString("itemType");
            if (training(type)) return new Reward(id, def.getString("name"), type, "养成", 10_000);
            if (SPECIAL.containsKey(type) || STATUS.containsKey(type) || "DIAMOND".equals(type) || INVENTORY.contains(type)) {
                String category = INVENTORY.contains(type) && !RESOURCES.contains(type) && !RESOURCES.contains(id) ? "材料" : "资源";
                if (id.startsWith("p_char_")) category = "信物";
                return new Reward(id, def.getString("name"), type, category,
                        "AP_GAMEPLAY".equals(type) ? 999 : 10_000_000);
            }
        }
        JSONObject op = ArknightsApplication.characterJson.getJSONObject(id);
        if (op != null && id.matches("char_[0-9]+_\\w+") && Boolean.FALSE.equals(op.getBoolean("isNotObtainable"))) {
            return new Reward(id, op.getString("name"), "CHAR", "干员", 1);
        }
        return null;
    }

    static List<Reward> catalog() {
        List<Reward> result = new ArrayList<>();
        for (var table : List.of(ArknightsApplication.itemTable, ArknightsApplication.characterJson)) {
            for (String id : table.keySet()) {
                Reward reward = lookup(id);
                if (reward != null) result.add(reward);
            }
        }
        result.sort(Comparator.comparing(Reward::id));
        return result;
    }

    static JSONObject object(JSONObject parent, String key) {
        if (parent.get(key) instanceof JSONObject obj) return obj;
        throw new IllegalArgumentException("存档缺少 " + key + "，已取消发放");
    }

    static int balance(JSONObject parent, String key, int increase) {
        Object raw = parent.getOrDefault(key, 0);
        if (!(raw instanceof Integer || raw instanceof Long) || ((Number) raw).longValue() < 0 ||
                ((Number) raw).longValue() > Integer.MAX_VALUE - increase)
            throw new IllegalArgumentException("数量越界或存档字段异常");
        return ((Number) raw).intValue() + increase;
    }

    static Change apply(JSONObject user, Reward reward, int count) {
        if (count < 1 || count > reward.limit()) throw new IllegalArgumentException("发放数量超出范围");
        JSONObject status = object(user, "status");
        JSONObject inventory = object(user, "inventory");
        var paths = new LinkedHashSet<String>();
        String id = reward.id(), type = reward.type();
        if ("CHAR".equals(type)) {
            JSONObject troop = object(user, "troop");
            JSONObject chars = object(troop, "chars");
            JSONObject building = object(object(user, "building"), "chars");
            JSONObject groups = object(troop, "charGroup");
            JSONObject dex = object(user, "dexNav");
            String slot = Integer.toString(Integer.parseInt(id.split("_")[1]));
            boolean owned = chars.values().stream().anyMatch(c -> id.equals(((JSONObject) c).getString("charId")));
            if (!owned && (chars.containsKey(slot) || building.containsKey(slot) || groups.containsKey(id)))
                throw new IllegalArgumentException("干员编号或关联数据冲突，已取消发放");
            int tokens = balance(inventory, "p_" + id, 0);
            int gold = balance(status, "hggShard", 0);
            int green = balance(status, "lggShard", 0);
            JSONArray items = processArray.grantChar(user, id, 1);
            if (!owned) {
                // The normal gacha helper initializes tokens to 0. Preserve previously granted tokens.
                inventory.put("p_" + id, tokens);
                var op = object(chars, slot);
                if (op.get("voiceLan") == null) op.put("voiceLan", "NONE");
                paths.addAll(List.of("troop.curCharInstId", "troop.chars." + slot, "troop.charGroup." + id,
                                     "building.chars." + slot));
            }
            if (gold != balance(status, "hggShard", 0)) paths.add("status.hggShard");
            if (green != balance(status, "lggShard", 0)) paths.add("status.lggShard");
            balance(inventory, "p_" + id, 0);
            balance(object(object(dex, "character"), id), "count", 0);
            paths.add("inventory.p_" + id);
            paths.add("dexNav.character." + id);
            return new Change(items, paths);
        }
        if (training(type)) {
            BundleCatalog.addVoucher(user, id, count);
            paths.add("consumable." + id);
        } else if (SPECIAL.containsKey(type)) {
            String path = SPECIAL.get(type);
            String[] parts = path.split("\\.");
            JSONObject parent = user;
            for (int i = 0; i < parts.length - 1; i++) parent = object(parent, parts[i]);
            String field = parts[parts.length - 1];
            int next = balance(parent, field, count);
            if ("AP_BASE".equals(type) && next > parent.getIntValue("maxValue"))
                throw new IllegalArgumentException("超过当前无人机上限");
            parent.put(field, next);
            paths.add(path);
        } else if (INVENTORY.contains(type)) {
            inventory.put(id, balance(inventory, id, count));
            paths.add("inventory." + id);
        } else {
            var fields = "DIAMOND".equals(type) ? List.of("androidDiamond", "iosDiamond") : List.of(STATUS.get(type));
            for (String field : fields) {
                status.put(field, balance(status, field, count));
                paths.add("status." + field);
            }
        }
        JSONArray items = new JSONArray();
        items.add(new JSONObject(new HashMap<>(Map.of("type", type, "id", id, "count", count))));
        return new Change(items, paths);
    }
}
