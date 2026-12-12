package com.hypergryph.arknights.gm;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class GrantTest {
    private static JSONObject user() {
        return JSON.parseObject("""
            {"inventory":{"30013":45},"status":{"gold":9,"hggShard":1,"lggShard":7,
            "androidDiamond":2,"iosDiamond":9,"practiceTicket":42}}
            """);
    }

    private static Rewards.Change grant(JSONObject user, String type, int amount) {
        var r = new Rewards.Reward("30013", "test", type, "test", 100);
        return Rewards.apply(user, r, amount);
    }

    @Test void absoluteValuesIncludeSpendingBetweenGrantAndSync() {
        var u = user();
        var grant = grant(u, "MATERIAL", 5);
        assertEquals(50, u.getJSONObject("inventory").getIntValue("30013"));
        u.getJSONObject("inventory").put("30013", 39);
        var before = JSON.parseObject("{\"inventory\":{\"other\":4},\"mission\":{\"a\":1}}");
        var merged = SaveSync.merge(before, u, grant.paths(), null);
        assertEquals(39, merged.getJSONObject("inventory").getIntValue("30013"));
        assertEquals(4, merged.getJSONObject("inventory").getIntValue("other"));
        assertEquals(before.get("mission"), merged.get("mission"));
        assertFalse(before.getJSONObject("inventory").containsKey("30013"));
        assertEquals(merged, SaveSync.merge(merged, u, grant.paths(), null));
    }

    @Test void currenciesAndCertificatesUseCorrectFields() {
        var u = user();
        grant(u, "DIAMOND", 8);
        grant(u, "HGG_SHD", 3);
        grant(u, "LGG_SHD", 2);
        var status = u.getJSONObject("status");
        assertEquals(10, status.getIntValue("androidDiamond"));
        assertEquals(17, status.getIntValue("iosDiamond"));
        assertEquals(4, status.getIntValue("hggShard"));
        assertEquals(9, status.getIntValue("lggShard"));
        assertEquals(42, status.getIntValue("practiceTicket"));
    }

    @Test void voucherAndSpecialResourceDeltasUseTheirSavedPaths() {
        if (com.hypergryph.arknights.ArknightsApplication.itemTable == null ||
                com.hypergryph.arknights.ArknightsApplication.itemTable.isEmpty())
            com.hypergryph.arknights.ArknightsApplication.reloadServerConfig();
        JSONObject u = JSON.parseObject("""
            {inventory:{},status:{},crisis:{shop:{coin:0}},crisisV2:{shop:{coin:0}},retro:{coin:0},
             building:{status:{labor:{value:1,maxValue:3}}}}
            """);
        for (String id : List.of("4006", "EPGS_COIN", "REP_COIN", "EXTERMINATION_AGENT", "3401",
                "RETRO_COIN", "CRISIS_SHOP_COIN", "CRISIS_SHOP_COIN_V2", "base_ap", "bilibili001")) {
            var reward = Rewards.lookup(id);
            assertEquals("资源", reward.category());
            var changes = Rewards.apply(u, reward, 2);
            assertEquals(1, changes.paths().size());
            assertNotNull(SaveSync.merge(new JSONObject(), u, changes.paths(), null));
        }
        assertEquals(2, u.getJSONObject("crisisV2").getJSONObject("shop").getIntValue("coin"));
        assertEquals(2, u.getJSONObject("retro").getIntValue("coin"));
        assertThrows(IllegalArgumentException.class, () -> Rewards.apply(u, Rewards.lookup("base_ap"), 1));
    }

    @Test void invalidOrOverflowingGrantsAreRejected() {
        var u = user();
        for (int n : new int[]{-1,0,101}) assertThrows(IllegalArgumentException.class, () -> grant(u, "GOLD", n));
        u.getJSONObject("status").put("gold", Integer.MAX_VALUE);
        assertThrows(IllegalArgumentException.class, () -> grant(u, "GOLD", 1));
        assertThrows(IllegalArgumentException.class, () -> grant(new JSONObject(), "GOLD", 1));
        assertNull(Rewards.lookup("made.up.path"));
        assertFalse(GrantController.authorized(""));
    }

    @Test void conflictingDeletionDefersDelivery() {
        var deleted = JSON.parseObject("{\"inventory\":{\"30013\":1}}");
        assertNull(SaveSync.merge(new JSONObject(), user(), List.of("inventory.30013"), deleted));
        assertNotNull(SaveSync.merge(new JSONObject(), user(), List.of("status.gold"), deleted));
    }

    @Test void characterInstanceCollisionCannotReplaceAnExistingCharacter() {
        var u = JSON.parseObject("""
             {"troop":{"chars":{"285":{"charId":"char_999_other"}},"charGroup":{}},
              "building":{"chars":{}},"dexNav":{},"status":{},"inventory":{}}
             """);
        var op = new Rewards.Reward("char_285_medic2", "test", "CHAR", "干员", 1);
        String before = u.toJSONString();
        assertThrows(IllegalArgumentException.class, () -> Rewards.apply(u, op, 1));
        assertEquals(before, u.toJSONString());
    }
}
