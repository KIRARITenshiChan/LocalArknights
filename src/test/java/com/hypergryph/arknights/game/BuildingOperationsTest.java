package com.hypergryph.arknights.game;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BuildingOperationsTest {
    @BeforeAll static void load() {
        if (ArknightsApplication.itemTable.isEmpty()) ArknightsApplication.reloadServerConfig();
    }

    private static JSONObject save() {
        return JSON.parseObject("""
                {status:{uid:'103'},troop:{chars:{'2':{charId:'char_002_amiya',favorPoint:14}}},
                 building:{roomSlots:{m:{state:2,roomId:'MEETING',charInstIds:[2,-1],level:1}},
                 chars:{'2':{bubble:{normal:{add:-1,ts:0},assist:{add:-1,ts:0}}}},rooms:{}}}
                """);
    }

    @Test void allAndSingleTrustShareOneClaimAndResetAtFour() {
        var user = save();
        var base = user.getJSONObject("building");
        base.put("assist", JSON.parseArray("[2,-1,-1,-1,-1]"));
        long day = building.dailyResetTs(1797103343L);
        assertEquals(day - 86400, building.dailyResetTs(day - 1));
        assertEquals(day, building.dailyResetTs(day));
        var first = BuildingTrust.claim(user, null, null, day);
        assertEquals(1, first.getIntValue("normal"));
        assertEquals(1, first.getIntValue("assist"));
        assertEquals(0, first.getIntValue("privateRelated"));
        var changed = first.getJSONObject("playerDataDelta").getJSONObject("modified");
        var bubbles = changed.getJSONObject("building").getJSONObject("chars").getJSONObject("2").getJSONObject("bubble");
        assertEquals(-1, bubbles.getJSONObject("normal").getIntValue("add"));
        assertEquals(-1, bubbles.getJSONObject("private").getIntValue("add"));
        var group = user.getJSONObject("troop").getJSONObject("charGroup").getJSONObject("char_002_amiya");
        assertEquals(16, group.getIntValue("favorPoint"));
        BuildingTrust.claim(user, "2", "normal", day);
        assertEquals(0, BuildingTrust.claim(user, null, null, day).getIntValue("normal"));
        assertEquals(16, group.getIntValue("favorPoint"));
        BuildingTrust.claim(user, "2", "normal", day + 86400);
        assertEquals(17, group.getIntValue("favorPoint"));
    }

    @Test void existingPrivateRewardIsConsumedOnceAndCapped() {
        var user = save();
        var bubbles = user.getJSONObject("building").getJSONObject("chars").getJSONObject("2").getJSONObject("bubble");
        bubbles.put("private", JSON.parseObject("{add:30000,ts:0}"));
        var result = BuildingTrust.claim(user, "2", "private", 10000);
        assertEquals(25570, result.getJSONObject("playerDataDelta").getJSONObject("modified")
                .getJSONObject("troop").getJSONObject("chars").getJSONObject("2").getIntValue("favorPoint"));
        assertEquals(-1, bubbles.getJSONObject("private").getIntValue("add"));
        assertEquals(0, BuildingTrust.claim(user, null, null, 10000).getIntValue("privateRelated"));
    }

    @Test void meetingPausesResumesAndDoesNotCountVacantTimeOrBlockDuringExchange() {
        JSONObject user = save();
        JSONObject slot = user.getJSONObject("building").getJSONObject("roomSlots").getJSONObject("m");
        JSONObject node = JSON.parseObject("{infoShare:{ts:9999999999},ownStock:[],state:1,speed:105,processPoint:0}");
        long start = 1797103343;
        building.advanceMeeting(user, slot, node, start);
        assertEquals(1, node.getIntValue("state"));
        assertEquals(105, node.getIntValue("speed"));
        assertTrue(node.getLongValue("completeWorkTime") > start);
        assertEquals("103", node.getJSONObject("dailyReward").getString("uid"));
        building.advanceMeeting(user, slot, node, start + 100);
        assertEquals(10500, node.getIntValue("processPoint"));
        slot.put("charInstIds", JSON.parseArray("[-1,-1]"));
        building.advanceMeeting(user, slot, node, start + 100);
        assertEquals(0, node.getIntValue("state"));
        slot.put("charInstIds", JSON.parseArray("[2,-1]"));
        building.advanceMeeting(user, slot, node, start + 100000);
        assertEquals(10500, node.getIntValue("processPoint"));
        building.advanceMeeting(user, slot, node, start + 170000);
        JSONArray stock = node.getJSONArray("ownStock");
        assertEquals(1, stock.size());
        assertNotEquals(node.getJSONObject("dailyReward").getString("id"), stock.getJSONObject(0).getString("id"));
        building.advanceMeeting(user, slot, node, start + 2000000);
        assertEquals(10, stock.size());
        assertEquals(0, node.getIntValue("state"));
        stock.remove(0);
        building.advanceMeeting(user, slot, node, start + 3000000);
        assertEquals(9, stock.size());
        assertEquals(1, node.getIntValue("state"));
    }

    @Test void trainingItemsConsumeOneMatchingStackAndSkillsRequireEliteTwo() {
        var user = JSON.parseObject(ArknightsApplication.DefaultSyncData.toJSONString());
        var bag = user.getJSONObject("consumable");
        var op = user.getJSONObject("troop").getJSONObject("chars").getJSONObject("2");
        for (String id : new String[]{"voucher_elite_II_5", "voucher_skill_specialLevelMax_5",
                "voucher_levelmax_5", "voucher_elite_II_6"}) {
            bag.put(id, JSON.parseObject("{'5':{count:2,ts:-1}}"));
        }
        JSONObject request = JSON.parseObject("{charInstId:2,instId:5,itemId:'voucher_elite_II_6'}");
        assertEquals(1, charBuild.useTrainingItem(user, "evolveCharUseItem", request).getIntValue("result"));
        assertEquals(2, bag.getJSONObject("voucher_elite_II_6").getJSONObject("5").getIntValue("count"));
        request.put("itemId", "voucher_elite_II_5");
        assertEquals(0, charBuild.useTrainingItem(user, "evolveCharUseItem", request).getIntValue("result"));
        assertEquals(2, op.getIntValue("evolvePhase"));
        assertEquals(1, op.getIntValue("level"));
        assertEquals(1, charBuild.useTrainingItem(user, "evolveCharUseItem", request).getIntValue("result"));
        assertEquals(1, bag.getJSONObject("voucher_elite_II_5").getJSONObject("5").getIntValue("count"));
        request = JSON.parseObject("{charInsId:2,itemInsId:5,itemId:'voucher_levelmax_5'}");
        assertEquals(0, charBuild.useTrainingItem(user, "upgradeCharLevelMaxUseItem", request).getIntValue("result"));
        assertEquals(80, op.getIntValue("level"));
        request.put("itemId","voucher_skill_specialLevelMax_5");
        request.put("skillIndex", 2);
        String action = "upgradeSpecializedSkillUseItem";
        assertEquals(1, charBuild.useTrainingItem(user, action, request).getIntValue("result"));
        op.put("mainSkillLvl", 7);
        user.getJSONObject("building").getJSONObject("rooms").put("TRAINING",
                JSON.parseObject("{slot:{trainee:{charInstId:2,state:1}}}"));
        assertEquals(1, charBuild.useTrainingItem(user, action, request).getIntValue("result"));
        user.getJSONObject("building").getJSONObject("rooms").remove("TRAINING");
        assertEquals(0, charBuild.useTrainingItem(user, action, request).getIntValue("result"));
        assertEquals(3, op.getJSONArray("skills").getJSONObject(2).getIntValue("specializeLevel"));
        assertEquals(0, op.getJSONArray("skills").getJSONObject(1).getIntValue("specializeLevel"));
        assertEquals(1, charBuild.useTrainingItem(user, action, request).getIntValue("result"));
        assertEquals(1, bag.getJSONObject("voucher_skill_specialLevelMax_5").getJSONObject("5").getIntValue("count"));
    }

    @Test void migratePreviousMeetingTimerOnlyOnceAndPauseWhenFull() {
        JSONObject user = save();
        JSONObject base = user.getJSONObject("building");
        var old = JSON.parseObject("{state:1,speed:105,lastUpdateTime:1797103343,processPoint:6000000,ownStock:[]}");
        base.getJSONObject("rooms").put("MEETING", JSON.parseObject("{m:{}}"));
        base.getJSONObject("rooms").getJSONObject("MEETING").put("m", old);
        building.repairRoomData(user);
        building.advanceMeetings(user, 1797103343L, null);
        assertEquals(1200000, old.getIntValue("processPoint"));
        building.advanceMeetings(user, 1797103343L, null);
        assertEquals(1200000, old.getIntValue("processPoint"));
        assertTrue(old.getBooleanValue("gatheredPoints"));
    }

    @Test void vacantPowerGetsOnePositionAndExistingWorkersSurviveRepair() {
        var power = JSON.parseObject("{roomId:'POWER',state:2,level:1,charInstIds:[]}");
        assertTrue(building.ensureWorkstations(power));
        assertEquals(-1, power.getJSONArray("charInstIds").getIntValue(0));
        power.getJSONArray("charInstIds").set(0, 2);
        assertFalse(building.ensureWorkstations(power));
        assertEquals(2, power.getJSONArray("charInstIds").getIntValue(0));
        var meeting = JSON.parseObject("{roomId:'MEETING',state:2,level:1,charInstIds:[2]}");
        assertTrue(building.ensureWorkstations(meeting));
        assertEquals("[2,-1]", meeting.getJSONArray("charInstIds").toJSONString());
    }
}
