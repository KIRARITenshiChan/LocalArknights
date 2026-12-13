package com.hypergryph.arknights.game;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.core.function.MissionHelper;
import com.hypergryph.arknights.core.work.Favor;

import java.util.*;

/** Daily local trust rewards. The client consumes bubble.add, ts is our last issue time. */
final class BuildingTrust {
    private BuildingTrust() {}

    private static JSONObject child(JSONObject parent, String key) {
        return (JSONObject) parent.computeIfAbsent(key, k -> new JSONObject(true));
    }

    private static void members(Set<String> ids, JSONArray list) {
        for (int i = 0; list != null && i < list.size(); i++) {
            String id = list.getString(i);
            if (id != null && id.matches("[1-9][0-9]*")) ids.add(id);
        }
    }

    // Missing bubble types deserialize as zero (claimable) on older saves.
    static JSONObject refresh(JSONObject base, long day) {
        JSONObject changed = new JSONObject(true);
        JSONObject chars = base == null ? null : base.getJSONObject("chars");
        if (chars == null) return changed;
        Set<String> workers = new HashSet<>(), assistants = new HashSet<>(), owners = new HashSet<>();
        JSONObject slots = base.getJSONObject("roomSlots");
        if (slots != null) for (String key : slots.keySet()) {
            JSONObject slot = slots.getJSONObject(key);
            if (slot != null && slot.getIntValue("state") == 2) members(workers, slot.getJSONArray("charInstIds"));
        }
        members(assistants, base.getJSONArray("assist"));
        JSONObject rooms = base.getJSONObject("rooms");
        JSONObject privateRooms = rooms == null ? null : rooms.getJSONObject("PRIVATE");
        if (privateRooms != null) for (String key : privateRooms.keySet()) {
            JSONObject room = privateRooms.getJSONObject(key);
            if (room != null && room.get("owners") instanceof JSONArray ids) members(owners, ids);
        }
        for (String id : chars.keySet()) {
            JSONObject c = chars.getJSONObject(id);
            if (c == null) continue;
            JSONObject bubble = child(c, "bubble");
            boolean dirty = update(bubble, "normal", day, workers.contains(id));
            dirty |= update(bubble, "assist", day, assistants.contains(id));
            dirty |= update(bubble, "private", day, owners.contains(id));
            if (dirty) child(changed, id).put("bubble", bubble);
        }
        return changed;
    }

    private static boolean update(JSONObject bubble, String key, long day, boolean eligible) {
        JSONObject entry = child(bubble, key);
        if (entry.getIntValue("add") > 0) {
            if (entry.getLongValue("ts") >= day) return false;
            entry.put("ts", day); // retain any unclaimed reward, without stacking missed days
        } else if (eligible && entry.getLongValue("ts") < day) {
            entry.put("add", 1);
            entry.put("ts", day);
        } else if (entry.getIntValue("add") != -1) {
            entry.put("add", -1);
        } else return false;
        return true;
    }

    static JSONObject claim(JSONObject user, String target, String kind, long day) {
        JSONObject result = new JSONObject(true);
        JSONObject delta = child(result, "playerDataDelta");
        JSONObject modified = child(delta, "modified");
        child(delta, "deleted");
        JSONObject base = user.getJSONObject("building"), troop = user.getJSONObject("troop");
        JSONObject chars = base.getJSONObject("chars");
        JSONObject changed = refresh(base, day);
        int total = 0;
        for (String type : List.of("normal", "assist", "private")) {
            if (kind != null && !type.equals(kind)) continue;
            int count = 0;
            for (String id : chars.keySet()) {
                if (target != null && !target.equals(id)) continue;
                JSONObject op = troop.getJSONObject("chars").getJSONObject(id);
                if (op == null || chars.getJSONObject(id) == null) continue;
                JSONObject bubble = chars.getJSONObject(id).getJSONObject("bubble");
                JSONObject entry = bubble.getJSONObject(type);
                int add = entry.getIntValue("add");
                if (add > 0) {
                    int points = (int) Math.min(Favor.max(), (long) op.getIntValue("favorPoint") + add);
                    Favor.set(troop, id, points);
                    JSONObject td = child(modified, "troop");
                    child(child(td, "chars"), id).put("favorPoint", points);
                    child(child(td, "charGroup"), op.getString("charId")).put("favorPoint", points);
                    entry.put("add", -1);
                    count++;
                }
                if (add > 0 || target != null) child(changed, id).put("bubble", bubble);
            }
            total += count;
            if (kind == null) result.put("private".equals(type) ? "privateRelated" : type, count);
        }
        if (!changed.isEmpty()) child(modified, "building").put("chars", changed);
        if (total > 0 && user.getJSONObject("mission") != null) {
            MissionHelper.addProgress(user, "GainIntimacy", total);
            modified.put("mission", user.getJSONObject("mission"));
        }
        return result;
    }
}
