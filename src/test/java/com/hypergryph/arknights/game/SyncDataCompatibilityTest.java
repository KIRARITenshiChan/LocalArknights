package com.hypergryph.arknights.game;

import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SyncDataCompatibilityTest {
    @Test
    void filtersOnlyExpiredPristineMissionsAndKeepsSourceIntact() {
        JSONObject user = JSONObject.parseObject("""
            {"mission":{"missions":{"DAILY":{"m":42},"ACTIVITY":{
              "expired":{"state":2,"progress":[{"value":0}]},
              "open":{"state":2,"progress":[{"value":0}]},
              "claimable":{"state":2,"progress":[{"value":0}]},
              "unknown":{"state":2,"progress":[{"value":0}]},
              "progressed":{"state":2,"progress":[{"value":1}]},
              "changed":{"state":1,"progress":[{"value":0}]},
              "claimed":{"state":3,"progress":[{"value":0}]}
            }}}}
            """);
        JSONObject template = JSONObject.parseObject(user.toJSONString());
        missions(template).getJSONObject("changed").put("state", 2);
        JSONObject table = JSONObject.parseObject("""
            {"basicInfo":{
               "old":{"endTime":50,"rewardEndTime":60},
               "current":{"endTime":120,"rewardEndTime":200},
               "rewards":{"endTime":50,"rewardEndTime":100}
            },"missionData":[
               {"id":"expired","type":"ACTIVITY","missionGroup":"old"},
               {"id":"open","type":"ACTIVITY","missionGroup":"current"},
               {"id":"claimable","type":"ACTIVITY","missionGroup":"rewards"},
               {"id":"progressed","type":"ACTIVITY","missionGroup":"old"},
               {"id":"changed","type":"ACTIVITY","missionGroup":"old"},
               {"id":"claimed","type":"ACTIVITY","missionGroup":"old"}
            ]}
            """);
        JSONObject before = JSONObject.parseObject(user.toJSONString());
        JSONObject view = SyncDataCompatibility.compactMissions(user, template, table, 100);
        assertEquals(before, user);
        missions(before).remove("expired");
        assertEquals(before, view);
        assertTrue(missions(template).containsKey("expired"));
        assertSame(user, SyncDataCompatibility.compactMissions(user, template, table, 50));
        assertSame(user, SyncDataCompatibility.compactMissions(user, template, new JSONObject(), 100));
    }

    private static JSONObject missions(JSONObject user) {
        return user.getJSONObject("mission").getJSONObject("missions").getJSONObject("ACTIVITY");
    }

    @Test
    void keepsPermanentActivitiesWithoutEndTime() {
        JSONObject user = JSONObject.parseObject("""
            {"mission":{"missions":{"ACTIVITY":{"permanent":{"state":2,"progress":[{"value":0}]}}}}}
            """);
        JSONObject template = JSONObject.parseObject(user.toJSONString());
        JSONObject table = JSONObject.parseObject("""
            {"basicInfo":{"permanent":{"endTime":0,"rewardEndTime":0}},
             "missionData":[{"id":"permanent","type":"ACTIVITY","missionGroup":"permanent"}]}
            """);
        assertSame(user, SyncDataCompatibility.compactMissions(user, template, table, 100L));
        assertTrue(missions(user).containsKey("permanent"));
    }

    @Test
    void fixVoiceDegradesWhenCharwordTableIsMissing() {
        String previousFlag = System.getProperty("localak.sync.fixVoice");
        JSONObject previousTable = ArknightsApplication.charwordTable;
        System.setProperty("localak.sync.fixVoice", "true");
        try {
            ArknightsApplication.charwordTable = null;
            JSONObject user = JSONObject.parseObject("""
                {"troop":{"chars":{"1":{"charId":"a","voiceLan":null}}}}
                """);
            assertSame(user, SyncDataCompatibility.forResponse(user, 0L));
        } finally {
            ArknightsApplication.charwordTable = previousTable;
            if (previousFlag == null) {
                System.clearProperty("localak.sync.fixVoice");
            } else {
                System.setProperty("localak.sync.fixVoice", previousFlag);
            }
        }
    }

    @Test
    void fillsOnlyMissingVoicesOnResponseCopies() {
        JSONObject user = JSONObject.parseObject("""
            {"troop":{"chars":{
              "1":{"charId":"a","voiceLan":null,"level":40},
              "2":{"charId":"b","voiceLan":"JP"},
              "3":{"charId":"c"}
            }}}
            """);
        JSONObject before = JSONObject.parseObject(com.alibaba.fastjson.JSON.toJSONString(user,
                com.alibaba.fastjson.serializer.SerializerFeature.WriteMapNullValue));
        JSONObject view = SyncDataCompatibility.normalizeVoices(user,
                JSONObject.parseObject("{\"b\":\"CN_MANDARIN\",\"c\":\"LINKAGE\"}"));
        JSONObject chars = view.getJSONObject("troop").getJSONObject("chars");
        assertEquals("NONE", chars.getJSONObject("1").getString("voiceLan"));
        assertEquals(40, chars.getJSONObject("1").getIntValue("level"));
        assertEquals("JP", chars.getJSONObject("2").getString("voiceLan"));
        assertEquals("LINKAGE", chars.getJSONObject("3").getString("voiceLan"));
        assertEquals(before, user);
    }
}
