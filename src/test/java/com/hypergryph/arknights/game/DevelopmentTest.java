package com.hypergryph.arknights.game;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import com.hypergryph.arknights.core.work.OperatorDefaults;
import com.hypergryph.arknights.core.work.processArray;
import com.hypergryph.arknights.core.shop.GPGoodGrant;
import com.hypergryph.arknights.core.monthlycard.MonthlyCard;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DevelopmentTest {
    @BeforeAll static void data() {
        if (ArknightsApplication.itemTable == null || ArknightsApplication.itemTable.isEmpty())
            ArknightsApplication.reloadServerConfig();
    }

    @Test void everyVoucherGoodDebitsOnceAndDeliversToTheCorrectField() {
        for (String category : List.of("EPGS", "REP")) {
            JSONObject catalog = "EPGS".equals(category)
                    ? ArknightsApplication.EPGSGoodList : ArknightsApplication.RepGoodList;
            JSONArray goods = catalog.getJSONArray("goodList");
            assertFalse(goods.isEmpty());
            for (int i = 0; i < goods.size(); i++) {
                JSONObject good = goods.getJSONObject(i);
                JSONObject item = good.getJSONObject("item");
                String coin = category + "_COIN";
                String id = good.getString("goodId");
                JSONObject user = JSON.parseObject("{status:{},inventory:{}}");
                user.getJSONObject("inventory").put(coin, good.getIntValue("price"));
                JSONObject result = shop.exchangeVoucher(user, catalog, category, id, 1);
                JSONObject delta = result.getJSONObject("playerDataDelta").getJSONObject("modified");
                assertEquals(0, delta.getJSONObject("inventory").getInteger(coin));
                String key = switch (item.getString("type")) {
                    case "GOLD" -> "gold";
                    case "DIAMOND_SHD" -> "diamondShard";
                    default -> item.getString("id");
                };
                String parent = key.equals(item.getString("id")) ? "inventory" : "status";
                assertEquals(item.getInteger("count"), user.getJSONObject(parent).getInteger(key), id);
                assertEquals(item.getInteger("count"), delta.getJSONObject(parent).getInteger(key), id);
                assertEquals(1, delta.getJSONObject("shop").getJSONObject(category)
                        .getJSONArray("info").getJSONObject(0).getIntValue("count"));
                assertThrows(IllegalArgumentException.class, () -> shop.exchangeVoucher(user, catalog, category, id, 1));
            }
        }
    }

    @Test void rejectsSoldOutNegativeAndOverflowWithoutSpending() {
        JSONObject user = JSON.parseObject("{inventory:{REP_COIN:200}}");
        JSONObject catalog = JSON.parseObject("{goodList:[{goodId:'x',price:20,availCount:1,item:{id:'a',type:'MATERIAL',count:2}}]}");
        for (int n : new int[]{-1,0,2,Integer.MAX_VALUE})
            assertThrows(IllegalArgumentException.class, () -> shop.exchangeVoucher(user, catalog, "REP", "x", n));
        user.getJSONObject("inventory").put("a", Integer.MAX_VALUE);
        assertThrows(ArithmeticException.class, () -> shop.exchangeVoucher(user, catalog, "REP", "x", 1));
        assertEquals(200, user.getJSONObject("inventory").getIntValue("REP_COIN"));
        assertFalse(user.containsKey("shop"));
    }

    @Test void newOperatorsUseGlobalVoiceAndOnlyAvailableSkills() {
        JSONObject user = JSON.parseObject("{status:{globalVoiceLan:'JP'}}");
        JSONObject op = processArray.createNewCharacter(user, "char_151_myrtle", 151);
        assertEquals("JP", op.getString("voiceLan"));
        assertEquals(0, op.getIntValue("defaultSkillIndex"));
        assertEquals(-1, processArray.createNewCharacter(user, "char_285_medic2", 285).getIntValue("defaultSkillIndex"));
    }

    @Test void repairsInvalidSquadAndTemplateChoicesWithoutOverwritingValidOnes() {
        JSONObject user = JSON.parseObject("""
            {status:{globalVoiceLan:'JP'},troop:{
              chars:{'2':{charId:'char_002_amiya',voiceLan:'CN_MANDARIN',currentTmpl:'a',tmpl:{
                a:{skills:[{unlock:0},{unlock:1}],defaultSkillIndex:-1},
                b:{skills:[{unlock:1},{unlock:1}],defaultSkillIndex:1}}}},
              squads:{'0':{slots:[{charInstId:2,skillIndex:0},null]}}}}
            """);
        OperatorDefaults.repair(user);
        JSONObject troop = user.getJSONObject("troop");
        JSONObject op = troop.getJSONObject("chars").getJSONObject("2");
        assertEquals("JP", op.getString("voiceLan"));
        for (String template : List.of("a", "b"))
            assertEquals(1, op.getJSONObject("tmpl").getJSONObject(template).getIntValue("defaultSkillIndex"));
        assertEquals(1, troop.getJSONObject("squads").getJSONObject("0")
                .getJSONArray("slots").getJSONObject(0).getIntValue("skillIndex"));
        OperatorDefaults.selectVoices(user, JSON.parseArray("[2]"), "CN_MANDARIN");
        OperatorDefaults.repair(user);
        assertEquals("CN_MANDARIN", op.getString("voiceLan"));
        assertFalse(SyncDataCompatibility.forResponse(user, 0).containsKey("localVoiceOverrides"));
        assertTrue(user.containsKey("localVoiceOverrides"));
    }

    @Test void productionWaitsForStaffAndUsesRealElapsedTime() {
        JSONObject base = JSON.parseObject("""
          {roomSlots:{t:{state:2,level:1,roomId:'TRADING',charInstIds:[-1]},
                      f:{state:2,level:1,roomId:'MANUFACTURE',charInstIds:[2]}},
           rooms:{TRADING:{t:{state:1,stock:[],stockLimit:1,lastUpdateTime:1,completeWorkTime:5,buff:{speed:0}}},
                  MANUFACTURE:{f:{formulaId:'1',state:1,remainSolutionCnt:10,outputSolutionCnt:0,
                                  lastUpdateTime:100,buff:{speed:999}}}}}
          """);
        JSONObject delta = building.advanceProduction(base, 2800);
        JSONObject trade = delta.getJSONObject("TRADING").getJSONObject("t");
        JSONObject factory = delta.getJSONObject("MANUFACTURE").getJSONObject("f");
        assertEquals(0, trade.getIntValue("state"));
        assertEquals(1, factory.getIntValue("outputSolutionCnt"));
        assertEquals(0.0, factory.getJSONObject("buff").getDoubleValue("speed"));
        base.getJSONObject("roomSlots").getJSONObject("t").put("charInstIds", JSON.parseArray("[151]"));
        building.advanceProduction(base, 3000);
        assertEquals(1, trade.getIntValue("state"));
        long deadline = trade.getLongValue("completeWorkTime");
        assertTrue(deadline > 3000);
        building.advanceProduction(base, deadline);
        assertEquals(1, trade.getJSONArray("stock").size());
        assertEquals(0, trade.getIntValue("state"));
        trade.getJSONArray("stock").clear();
        building.advanceProduction(base, deadline);
        assertTrue(trade.getLongValue("completeWorkTime") > deadline);
    }

    @Test void existingStockIsGrantedOnlyOnceAndCollectiblesAreSaved() {
        JSONObject user = JSON.parseObject("{inventory:{a:7},status:{},shop:{}}");
        JSONObject delta = new JSONObject();
        JSONObject pack = JSON.parseObject("""
          {goodId:'test',items:[{type:'MATERIAL',id:'a',count:2},{type:'STICKER',id:'s',count:1},
             {type:'CHAR_SKIN',id:'c',count:1},{type:'AUTOCHESS_SKIN',id:'ac',count:1},
             {type:'EMOTICON_SET',id:'e',count:1}]}
          """);
        GPGoodGrant.grant(user, pack, 0, delta);
        assertEquals(9, user.getJSONObject("inventory").getIntValue("a"));
        for (String field : List.of("inventory", "skin", "gallery", "autochessPerm", "emoticon"))
            assertEquals(user.get(field), delta.get(field));
    }

    @Test void monthlyCardUsesExpiringConsumablesAndDoesNotDuplicateDailyRewards() {
        JSONObject user = JSON.parseObject("{status:{androidDiamond:0,iosDiamond:0,diamondShard:0},shop:{},inventory:{},consumable:{}}");
        JSONObject delta = new JSONObject();
        JSONObject card = MonthlyCard.findGood("GP_mCard_1");
        GPGoodGrant.grant(user, card, 0, delta);
        assertEquals(user.getString("consumable"), delta.getString("consumable"));
        assertFalse(user.getJSONObject("consumable").isEmpty());
        assertFalse(delta.containsKey("inventory"));
        String daily = user.getString("consumable");
        GPGoodGrant.grant(user, card, 0, new JSONObject());
        assertEquals(daily, user.getString("consumable"));
    }
}
