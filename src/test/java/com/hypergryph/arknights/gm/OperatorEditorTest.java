package com.hypergryph.arknights.gm;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import com.hypergryph.arknights.core.work.Favor;
import com.hypergryph.arknights.core.work.processArray;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class OperatorEditorTest {
    @BeforeAll static void load() {
        if (ArknightsApplication.itemTable.isEmpty()) ArknightsApplication.reloadServerConfig();
    }

    private static JSONObject save() {
        return JSON.parseObject(ArknightsApplication.DefaultSyncData.toJSONString());
    }

    private static JSONObject edit(JSONObject user, String id, boolean max) {
        var rows = OperatorEditor.roster(user).getJSONArray("operators");
        JSONObject row = rows.toJavaList(JSONObject.class).stream()
                .filter(o -> id.equals(o.getString("instId"))).findFirst().orElseThrow();
        int p = max ? row.getJSONArray("levels").size() - 1 : 0;
        row.put("evolvePhase", p);
        row.put("level", max ? row.getJSONArray("levels").getIntValue(p) : 1);
        row.put("mainSkillLvl", max ? row.getJSONArray("skillCaps").getIntValue(p) : 1);
        row.put("potential", max ? row.getIntValue("potentialMax") : 1);
        row.put("favorPoint", max ? Favor.max() : 0);
        for (String kind : List.of("skills", "modules")) {
            Map<String, Integer> changes = new LinkedHashMap<>();
            for (Object entry : row.getJSONArray(kind)) {
                var item = (Map<?,?>) entry;
                changes.put((String)item.get("id"), max ? (Integer)item.get("max") : 0);
            }
            row.put(kind, changes);
        }
        return row;
    }

    @Test void editSyncsOnlyOwnedOperatorAndRejectsStaleRequest() {
        var user = save();
        var edit = edit(user, "2", true);
        var changed = OperatorEditor.apply(user, edit);
        var troop = user.getJSONObject("troop");
        var op = troop.getJSONObject("chars").getJSONObject("2");
        assertEquals(2, op.getIntValue("evolvePhase"));
        assertEquals(80, op.getIntValue("level"));
        assertEquals(5, op.getIntValue("potentialRank"));
        assertEquals(7, op.getIntValue("mainSkillLvl"));
        assertEquals(3, op.getJSONArray("skills").getJSONObject(2).getIntValue("specializeLevel"));
        assertEquals(1, op.getJSONArray("skills").getJSONObject(2).getIntValue("unlock"));
        assertEquals(3, op.getJSONObject("equip").getJSONObject("uniequip_002_amiya").getIntValue("level"));
        assertEquals(25570, op.getIntValue("favorPoint"));
        assertEquals(10070, Favor.thresholds()[100]);
        JSONObject sync = SaveSync.merge(new JSONObject(), user, changed.paths(), null).getJSONObject("troop");
        assertEquals(Set.of("2"), sync.getJSONObject("chars").keySet());
        assertEquals(25570, sync.getJSONObject("charGroup").getJSONObject("char_002_amiya").getIntValue("favorPoint"));
        assertThrows(IllegalArgumentException.class, () -> OperatorEditor.apply(user, edit));
        edit.put("instId", "5555555");
        assertThrows(IllegalArgumentException.class, () -> OperatorEditor.apply(user, edit));
        assertFalse(troop.getJSONObject("chars").containsKey("5555555"));
    }

    @Test void loweringPhaseRepairsOnlyInvalidSelections() {
        var user = save();
        OperatorEditor.apply(user, edit(user, "2", true));
        var troop = user.getJSONObject("troop");
        var op = troop.getJSONObject("chars").getJSONObject("2");
        op.put("currentEquip", "uniequip_002_amiya");
        op.put("defaultSkillIndex", 2);
        op.put("exp", 10);
        var squad = troop.getJSONObject("squads").getJSONObject("0");
        var slot = squad.getJSONArray("slots").getJSONObject(0);
        slot.put("skillIndex", 2);
        slot.put("currentEquip", "uniequip_002_amiya");
        var changed = OperatorEditor.apply(user, edit(user, "2", false));
        assertTrue(changed.paths().contains("troop.squads.0.slots"));
        assertEquals(0, slot.getIntValue("skillIndex"));
        assertEquals("uniequip_001_amiya", slot.getString("currentEquip"));
        assertEquals(0, op.getIntValue("defaultSkillIndex"));
        assertEquals(0, op.getIntValue("exp"));
        assertEquals(1, op.getJSONObject("equip").getJSONObject("uniequip_002_amiya").getIntValue("locked"));
        assertEquals(0, op.getJSONArray("skills").getJSONObject(2).getIntValue("unlock"));
    }

    @Test void invalidProgressAndActiveTrainingAreBlocked() {
        var user = save();
        for (String key : List.of("level", "potential", "favorPoint", "mainSkillLvl", "evolvePhase")) {
            var edit = edit(user, "2", false);
            edit.put(key, Integer.MAX_VALUE);
            assertThrows(IllegalArgumentException.class, () -> OperatorEditor.apply(user, edit));
        }
        var forged = edit(user, "2", true);
        forged.put("modules", Map.of("bogus", 3));
        assertThrows(IllegalArgumentException.class, () -> OperatorEditor.apply(save(), forged));
        user.getJSONObject("building").getJSONObject("rooms").put("TRAINING",
                JSON.parseObject("{slot:{trainee:{charInstId:2,state:1}}}"));
        var valid = edit(user, "2", true);
        assertThrows(IllegalArgumentException.class, () -> OperatorEditor.apply(user, valid));
    }

    @Test void allObtainableOperatorsHaveValidLimits() {
        JSONObject user = save();
        JSONObject chars = user.getJSONObject("troop").getJSONObject("chars");
        chars.clear();
        int tested = 0;
        for (var item : Rewards.catalog()) {
            if (!"CHAR".equals(item.type())) continue;
            String id = item.id();
            String inst = Integer.toString(Integer.parseInt(id.split("_")[1]));
            JSONObject op = JSON.parseObject("{skills:[],equip:{},level:1,mainSkillLvl:1}");
            op.put("instId", Integer.valueOf(inst));
            op.put("charId", id);
            JSONArray skills = processArray.charDef(id).getJSONArray("skills");
            for (int i = 0; i < skills.size(); i++) {
                JSONObject sk = new JSONObject();
                sk.put("skillId", skills.getJSONObject(i).getString("skillId"));
                op.getJSONArray("skills").add(sk);
            }
            chars.clear();
            chars.put(inst, op);
            assertDoesNotThrow(() -> OperatorEditor.apply(user, edit(user, inst, true)), id);
            tested++;
        }
        assertTrue(tested >= 441);
    }

    @Test void trainingVouchersUsePermanentStacksWithoutOverwritingTimedOnes() {
        var user = save();
        var catalog = Rewards.catalog().stream().filter(r -> "养成".equals(r.category())).toList();
        assertEquals(9, catalog.size());
        for (var item : catalog) {
            user.getJSONObject("consumable").put(item.id(), JSON.parseObject("{'3':{ts:9999999999,count:7}}"));
            var change = Rewards.apply(user, item, 2);
            assertEquals(Set.of("consumable." + item.id()), change.paths());
            Rewards.apply(user, item, 1);
            JSONObject stacks = user.getJSONObject("consumable").getJSONObject(item.id());
            assertEquals(2, stacks.size());
            assertEquals(7, stacks.getJSONObject("3").getIntValue("count"));
            assertTrue(stacks.values().stream().map(x -> (JSONObject)x)
                    .anyMatch(x -> x.getLongValue("ts") == -1 && x.getIntValue("count") == 3));
        }
    }
}
