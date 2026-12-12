package com.hypergryph.arknights.game;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Opt-in projections for /account/syncData only. Never pass the result to the DAO. */
public final class SyncDataCompatibility {
    private static final Logger LOG = LogManager.getLogger();

    private SyncDataCompatibility() {}

    /** 启动时打印开关状态：系统属性拼写错误会让开关静默失效，排查时很难发现。 */
    public static void logFlags() {
        boolean fixVoice = Boolean.getBoolean("localak.sync.fixVoice");
        boolean compact = Boolean.getBoolean("localak.sync.compact");
        if (fixVoice || compact) {
            LOG.info("[sync-compat] fixVoice={} compact={}", fixVoice, compact);
        } else {
            LOG.info("[sync-compat] 未启用（-Dlocalak.sync.fixVoice / -Dlocalak.sync.compact 都是 false）");
        }
    }

    static JSONObject forResponse(JSONObject user, long now) {
        JSONObject view = user;
        if (user.containsKey("localVoiceOverrides")) {
            view = new JSONObject(true);
            view.putAll(user);
            view.remove("localVoiceOverrides");
        }
        if (Boolean.getBoolean("localak.sync.fixVoice")) {
            JSONObject charword = ArknightsApplication.charwordTable;
            view = normalizeVoices(view, charword == null ? null : charword.getJSONObject("charDefaultTypeDict"));
        }
        if (Boolean.getBoolean("localak.sync.compact")) {
            view = compactMissions(view, ArknightsApplication.DefaultSyncData, activity.activityTable(), now);
        }
        return view;
    }

    private static JSONObject replace(JSONObject parent, String key, Object value) {
        JSONObject copy = new JSONObject(true);
        copy.putAll(parent);
        copy.put(key, value);
        return copy;
    }

    static JSONObject normalizeVoices(JSONObject user, JSONObject defaults) {
        JSONObject troop = user.getJSONObject("troop");
        JSONObject chars = troop == null ? null : troop.getJSONObject("chars");
        if (chars == null || defaults == null) return user;

        JSONObject updated = new JSONObject(true);
        int count = 0;
        for (String id : chars.keySet()) {
            JSONObject ch = chars.getJSONObject(id);
            if (ch != null && ch.get("voiceLan") == null && ch.getString("charId") != null) {
                String voice = defaults.getString(ch.getString("charId"));
                ch = replace(ch, "voiceLan", voice == null ? "NONE" : voice);
                count++;
            }
            updated.put(id, ch);
        }
        if (count == 0) return user;
        LOG.info("[syncData] 响应中补齐 {} 个空语音枚举", count);
        return replace(user, "troop", replace(troop, "chars", updated));
    }

    private static JSONObject activityMissions(JSONObject user) {
        JSONObject mission = user.getJSONObject("mission");
        JSONObject missions = mission == null ? null : mission.getJSONObject("missions");
        return missions == null ? null : missions.getJSONObject("ACTIVITY");
    }

    static JSONObject compactMissions(JSONObject user, JSONObject template, JSONObject table, long now) {
        JSONObject all = activityMissions(user);
        JSONObject defaults = activityMissions(template);
        JSONObject events = table.getJSONObject("basicInfo");
        JSONArray definitions = table.getJSONArray("missionData");
        if (all == null || defaults == null || events == null || definitions == null) return user;

        JSONObject retained = new JSONObject(true);
        retained.putAll(all);
        for (int i = 0; i < definitions.size(); i++) {
            JSONObject def = definitions.getJSONObject(i);
            if (def == null || !"ACTIVITY".equals(def.getString("type"))) continue;
            String id = def.getString("id");
            JSONObject event = events.getJSONObject(def.getString("missionGroup"));
            if (id == null || event == null) continue;
            long end = event.getLongValue("endTime");
            long rewardEnd = event.getLongValue("rewardEndTime");
            if (end <= 0 || rewardEnd <= 0 || end >= now || rewardEnd >= now) continue;

            JSONObject entry = all.getJSONObject(id);
            if (entry != null && entry.equals(defaults.get(id)) && untouched(entry)) {
                retained.remove(id);
            }
        }
        if (retained.size() == all.size()) return user;
        LOG.info("[syncData] 仅在响应中略去 {} 条已过领奖期的零进度模板任务", all.size() - retained.size());
        JSONObject mission = user.getJSONObject("mission");
        JSONObject missions = replace(mission.getJSONObject("missions"), "ACTIVITY", retained);
        return replace(user, "mission", replace(mission, "missions", missions));
    }

    private static boolean untouched(JSONObject entry) {
        int state = entry.getIntValue("state");
        JSONArray progress = entry.getJSONArray("progress");
        if ((state != 1 && state != 2) || progress == null || progress.isEmpty()) return false;
        for (int i = 0; i < progress.size(); i++) {
            JSONObject item = progress.getJSONObject(i);
            if (item == null || !Integer.valueOf(0).equals(item.get("value"))) return false;
        }
        return true;
    }
}
