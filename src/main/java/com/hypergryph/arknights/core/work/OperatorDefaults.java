package com.hypergryph.arknights.core.work;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;

/** Shared by recruiting, gacha, shop, GM and old save migration. */
public final class OperatorDefaults {
    private OperatorDefaults() {}

    private static boolean supports(JSONObject op, String language) {
        JSONObject table = ArknightsApplication.charwordTable;
        JSONObject voices = table == null ? null : table.getJSONObject("voiceLangDict");
        JSONObject entry = voices == null ? null : voices.getJSONObject(op.getString("charId"));
        JSONObject languages = entry == null ? null : entry.getJSONObject("dict");
        return language != null && languages != null && languages.containsKey(language);
    }

    public static void setVoice(JSONObject user, JSONObject op) {
        JSONObject status = user.getJSONObject("status");
        String language = status == null ? null : status.getString("globalVoiceLan");
        if (supports(op, language)) {
            op.put("voiceLan", language);
        } else if (op.get("voiceLan") == null) {
            JSONObject table = ArknightsApplication.charwordTable;
            JSONObject defaults = table == null ? null : table.getJSONObject("charDefaultTypeDict");
            String fallback = defaults == null ? null : defaults.getString(op.getString("charId"));
            op.put("voiceLan", fallback == null ? "NONE" : fallback);
        }
    }

    public static void selectVoices(JSONObject user, JSONArray ids, String language) {
        JSONObject chars = user.getJSONObject("troop").getJSONObject("chars");
        JSONObject overrides = user.getJSONObject("localVoiceOverrides");
        if (overrides == null) overrides = new JSONObject(true);
        for (int i = 0; ids != null && i < ids.size(); i++) {
            String id = ids.getString(i);
            JSONObject op = chars.getJSONObject(id);
            if (op == null || !supports(op, language)) continue;
            op.put("voiceLan", language);
            overrides.put(id, language);
        }
        user.put("localVoiceOverrides", overrides);
    }

    private static boolean unlocked(JSONArray skills, Integer index) {
        return index != null && index >= 0 && index < skills.size() && skills.getJSONObject(index) != null
                && skills.getJSONObject(index).getIntValue("unlock") == 1;
    }

    public static void selectSkill(JSONObject data) {
        JSONArray skills = data.getJSONArray("skills");
        if (skills == null || unlocked(skills, data.getInteger("defaultSkillIndex"))) return;
        int first = -1;
        for (int i = 0; i < skills.size(); i++) {
            if (unlocked(skills, i)) {
                first = i;
                break;
            }
        }
        data.put("defaultSkillIndex", first);
    }

    public static void repair(JSONObject user) {
        JSONObject troop = user.getJSONObject("troop");
        JSONObject chars = troop == null ? null : troop.getJSONObject("chars");
        if (chars == null) return;
        JSONObject overrides = user.getJSONObject("localVoiceOverrides");
        JSONObject status = user.getJSONObject("status");
        String global = status == null ? null : status.getString("globalVoiceLan");
        for (String id : chars.keySet()) {
            JSONObject op = chars.getJSONObject(id);
            if (op == null) continue;
            if (supports(op, global) && (overrides == null || !supports(op, overrides.getString(id))))
                op.put("voiceLan", global);
            selectSkill(op);
            JSONObject templates = op.getJSONObject("tmpl");
            if (templates != null) for (String key : templates.keySet()) {
                if (templates.getJSONObject(key) != null) selectSkill(templates.getJSONObject(key));
            }
        }
        JSONObject squads = troop.getJSONObject("squads");
        if (squads != null) for (String key : squads.keySet()) {
            JSONObject squad = squads.getJSONObject(key);
            if (squad != null) repairSlots(chars, squad.getJSONArray("slots"));
        }
    }

    public static void repairSlots(JSONObject chars, JSONArray slots) {
        for (int i = 0; slots != null && i < slots.size(); i++) {
            JSONObject slot = slots.getJSONObject(i);
            if (slot == null) continue;
            JSONObject op = chars.getJSONObject(slot.getString("charInstId"));
            if (op == null) continue;
            JSONObject data = processArray.templateNode(op, slot.getString("tmplId"));
            JSONArray skills = data == null ? null : data.getJSONArray("skills");
            if (skills != null && !unlocked(skills, slot.getInteger("skillIndex"))) {
                slot.put("skillIndex", data.getIntValue("defaultSkillIndex"));
            }
        }
    }
}
