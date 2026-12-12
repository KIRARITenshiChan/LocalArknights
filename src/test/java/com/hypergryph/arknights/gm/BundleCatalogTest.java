package com.hypergryph.arknights.gm;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BundleCatalogTest {
    @BeforeAll static void load() {
        if (ArknightsApplication.itemTable.isEmpty()) ArknightsApplication.reloadServerConfig();
    }

    private static JSONObject user() {
        return JSON.parseObject(ArknightsApplication.DefaultSyncData.toJSONString());
    }

    @Test void allArchivedBundlesProduceCompleteDeltasWithoutRecordingPurchases() {
        assertTrue(BundleCatalog.all().size() >= 55);
        for (String id : List.of("GP_Condition_1", "GP_Condition_3", "GP_Condition_5", "GP_Condition_6")) {
            assertEquals(8, BundleCatalog.find(id).items().size());
        }
        assertNull(BundleCatalog.find("GP_Once_58"));
        assertNull(BundleCatalog.find("GP_mCard_1"));
        var save = user();
        String shop = save.getString("shop");
        for (var bundle : BundleCatalog.all()) {
            assertFalse(bundle.items().isEmpty());
            var change = BundleCatalog.apply(save, bundle);
            assertEquals(bundle.items().size(), change.items().size(), bundle.id());
            assertFalse(change.paths().isEmpty(), bundle.id());
            var delta = SaveSync.merge(new JSONObject(), save, change.paths(), null);
            assertNotNull(delta, bundle.id());
            assertFalse(delta.toJSONString().contains("$ref"), bundle.id());
            assertEquals(shop, save.getString("shop"));
        }
    }

    @Test void sevenDayPackageCombinesSharedBalancesWithoutChangingCheckIn() {
        var save = user();
        String open = save.getString("openServer");
        var status = save.getJSONObject("status");
        int shards = status.getIntValue("diamondShard");
        var change = BundleCatalog.apply(save, BundleCatalog.find("GP_Condition_6"));
        assertEquals(shards + 800, status.getIntValue("diamondShard"));
        assertEquals(open, save.getString("openServer"));
        assertTrue(change.paths().contains("consumable.voucher_5chipPackage"));
        assertEquals(8, change.items().size());
    }

    @Test void ownedCollectiblesAndTimedStacksArePreserved() {
        var save = user();
        var theme = save.getJSONObject("homeTheme").getJSONObject("themes");
        theme.put("tm_redvelvet_1", JSON.parseObject("{\"unlock\":123}"));
        BundleCatalog.apply(save, BundleCatalog.find("GP_Once_502"));
        assertEquals(123, theme.getJSONObject("tm_redvelvet_1").getIntValue("unlock"));
        var stacks = JSON.parseObject("{\"12\":{\"count\":3,\"ts\":1700000000}}");
        save.getJSONObject("consumable").put("SINGLE_78_0_1_GACHA", stacks);
        for (int i = 0; i < 2; i++) BundleCatalog.apply(save, BundleCatalog.find("GP_Once_500"));
        assertEquals(2, stacks.size());
        assertEquals(3, stacks.getJSONObject("12").getIntValue("count"));
        assertEquals(4, stacks.getJSONObject("13").getIntValue("count"));
    }

    @Test void invalidLineAndOverflowFailClosed() {
        var bundle = new BundleCatalog.Bundle("GP_test", "test", "test", null, null, "", null,
                List.of(new BundleCatalog.Item("4001", "test", "UNKNOWN", 1)));
        assertThrows(IllegalArgumentException.class, () -> BundleCatalog.apply(user(), bundle));
        var save = user();
        save.getJSONObject("status").put("gold", Integer.MAX_VALUE);
        assertThrows(IllegalArgumentException.class, () -> BundleCatalog.apply(save, BundleCatalog.find("GP_Once_506")));
    }
}
