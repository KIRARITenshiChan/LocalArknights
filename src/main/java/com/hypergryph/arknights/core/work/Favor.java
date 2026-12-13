package com.hypergryph.arknights.core.work;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;

import java.util.Set;

/** The UI reads both the owned instance and the operator group's trust. */
public final class Favor {
    private Favor() {}

    public static int max() {
        JSONObject table = ArknightsApplication.favorTable;
        return table == null ? 25570 : table.getIntValue("maxFavor");
    }

    public static int[] thresholds() {
        JSONArray frames = ArknightsApplication.favorTable.getJSONArray("favorFrames");
        int[] points = new int[frames.size()];
        for (int i = 0; i < frames.size(); i++) {
            JSONObject data = frames.getJSONObject(i).getJSONObject("data");
            points[data.getIntValue("percent")] = data.getIntValue("favorPoint");
        }
        return points;
    }

    public static Set<String> set(JSONObject troop, String inst, int points) {
        if (points < 0 || points > max()) throw new IllegalArgumentException("信赖值超出范围");
        JSONObject chars = troop.getJSONObject("chars");
        JSONObject op = chars.getJSONObject(inst);
        String id = op.getString("charId");
        JSONObject groups = troop.getJSONObject("charGroup");
        if (groups == null) {
            groups = new JSONObject(true);
            troop.put("charGroup", groups);
        }
        op.put("favorPoint", points);
        JSONObject group = groups.getJSONObject(id);
        if (group == null) {
            group = new JSONObject(true);
            groups.put(id, group);
        }
        group.put("favorPoint", points);
        return Set.of("troop.chars." + inst, "troop.charGroup." + id + ".favorPoint");
    }
}
