package com.hypergryph.arknights.gm;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.ArknightsApplication;
import com.hypergryph.arknights.core.work.Favor;
import com.hypergryph.arknights.core.work.OperatorDefaults;
import com.hypergryph.arknights.core.work.processArray;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

import static com.hypergryph.arknights.ArknightsApplication.getCharPhase;

/** Server-owned definitions and limits. The launcher never posts a replacement save or operator. */
final class OperatorEditor {
    private OperatorEditor() {}

    private static String version(JSONObject op) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(op.toJSONString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int number(JSONObject input, String key, int min, int max) {
        if (input.get(key) instanceof Integer value && value >= min && value <= max) return value;
        throw new IllegalArgumentException("请核对 " + key + " 的允许范围 " + min + "–" + max);
    }

    private static boolean meets(JSONObject cond, int phase, int level) {
        if (cond == null || cond.getString("phase") == null) return true;
        int need = getCharPhase(cond.getString("phase"));
        return phase > need || (phase == need && level >= cond.getIntValue("level"));
    }

    private static int skillCap(JSONObject def, int phase, int level) {
        JSONArray upgrades = def.getJSONArray("allSkillLvlup");
        int max = 1;
        for (int i = 0; upgrades != null && i < upgrades.size(); i++) {
            if (!meets(upgrades.getJSONObject(i).getJSONObject("unlockCond"), phase, level)) break;
            max++;
        }
        return max;
    }

    private static Map<String, JSONObject> forms(JSONObject op) {
        Map<String, JSONObject> result = new TreeMap<>();
        JSONObject templates = op.getJSONObject("tmpl");
        if (templates != null) for (String key : templates.keySet()) {
            if (templates.get(key) instanceof JSONObject form && processArray.charDef(key) != null) result.put(key, form);
        }
        if (result.isEmpty()) result.put(op.getString("charId"), op);
        return result;
    }

    private static List<String> modules(String form) {
        JSONArray list = ArknightsApplication.charEquip.getJSONArray(form);
        return list == null ? List.of() : list.toJavaList(String.class);
    }

    private static String skillKey(String form, String id) { return form + "/" + id; }

    private static int maxModule(JSONObject def) {
        JSONObject costs = def.getJSONObject("itemCost");
        return costs == null ? 1 : Math.max(1, costs.size());
    }

    private static JSONObject skillDef(String form, String id) {
        JSONArray skills = processArray.charDef(form).getJSONArray("skills");
        for (int i = 0; skills != null && i < skills.size(); i++) {
            JSONObject def = skills.getJSONObject(i);
            if (id != null && id.equals(def.getString("skillId"))) return def;
        }
        return null;
    }

    private static int masteryCap(JSONObject skill) {
        JSONArray upgrades = skill.getJSONArray("levelUpCostCond");
        return upgrades == null ? 0 : upgrades.size();
    }

    static JSONObject roster(JSONObject user) {
        JSONObject result = new JSONObject(true);
        result.put("code", 200);
        result.put("thresholds", Favor.thresholds());
        JSONArray rows = new JSONArray();
        JSONObject chars = Rewards.object(Rewards.object(user, "troop"), "chars");
        for (String inst : chars.keySet()) {
            if (!inst.matches("[1-9][0-9]*") || !(chars.get(inst) instanceof JSONObject op)) continue;
            String id = op.getString("charId");
            JSONObject def = processArray.charDef(id);
            if (def == null || !inst.equals(op.getString("instId"))) continue;
            JSONObject row = new JSONObject(true);
            row.put("instId", inst);
            row.put("charId", id);
            row.put("version", version(op));
            row.put("name", def.getString("name"));
            row.put("stars", Integer.parseInt(def.getString("rarity").replace("TIER_", "")));
            row.put("potentialMax", def.getIntValue("maxPotentialLevel") + 1);
            row.put("potential", 1 + op.getIntValue("potentialRank"));
            for (String key : List.of("level", "mainSkillLvl", "evolvePhase", "favorPoint"))
                row.put(key, op.getIntValue(key));
            JSONArray levels = new JSONArray(), caps = new JSONArray();
            JSONArray phases = def.getJSONArray("phases");
            for (int i = 0; i < phases.size(); i++) {
                int max = phases.getJSONObject(i).getIntValue("maxLevel");
                levels.add(max);
                caps.add(skillCap(def, i, max));
            }
            row.put("levels", levels);
            row.put("skillCaps", caps);
            JSONArray skills = new JSONArray(), modules = new JSONArray();
            var forms = forms(op);
            for (var e : forms.entrySet()) {
                String form = e.getKey();
                JSONObject data = e.getValue();
                String prefix = forms.size() == 1 ? "" : switch (processArray.charDef(form).getString("profession")) {
                    case "CASTER" -> "术师 · ";
                    case "WARRIOR" -> "近卫 · ";
                    case "MEDIC" -> "医疗 · ";
                    default -> form + " · ";
                };
                JSONArray slots = data.getJSONArray("skills");
                for (int i = 0; slots != null && i < slots.size(); i++) {
                    JSONObject slot = slots.getJSONObject(i);
                    String key = slot.getString("skillId");
                    JSONObject sk = skillDef(form, key);
                    if (sk == null) continue;
                    skills.add(Map.of("id", skillKey(form, key), "name", prefix + (i+1) + "  " +
                            ArknightsApplication.skillNames.getOrDefault(key, key), "value", slot.getIntValue("specializeLevel"),
                            "max", masteryCap(sk), "phase", 2, "level", 1));
                }
                JSONObject equip = data.getJSONObject("equip");
                for (String key : modules(form)) {
                    JSONObject module = ArknightsApplication.uniequipTable.getJSONObject(key);
                    if (module == null || !"ADVANCED".equals(module.getString("type"))) continue;
                    JSONObject slot = equip == null ? null : equip.getJSONObject(key);
                    int value = slot == null || slot.getIntValue("locked") != 0 ? 0 : slot.getIntValue("level");
                    modules.add(Map.of("id", key, "name", prefix + module.getString("uniEquipName"), "value", value,
                            "max", maxModule(module), "phase", getCharPhase(module.getString("unlockEvolvePhase")),
                            "level", module.getIntValue("unlockLevel")));
                }
            }
            row.put("skills", skills);
            row.put("modules", modules);
            rows.add(row);
        }
        result.put("operators", rows);
        return result;
    }

    private static void requireKeys(JSONObject changes, Set<String> valid) {
        if (!changes.keySet().equals(valid)) throw new IllegalArgumentException("技能或模组与当前干员不符，请刷新");
    }

    static Rewards.Change apply(JSONObject user, JSONObject edit) {
        JSONObject troop = Rewards.object(user, "troop");
        String inst = edit.getString("instId");
        if (inst == null || !inst.matches("[1-9][0-9]*")) throw new IllegalArgumentException("请选择已拥有的干员");
        JSONObject op = Rewards.object(Rewards.object(troop, "chars"), inst);
        String id = op.getString("charId");
        if (!inst.equals(op.getString("instId")) || !Objects.equals(id, edit.getString("charId"))
                || !version(op).equals(edit.getString("version")))
            throw new IllegalArgumentException("该干员数据已变化，请刷新后重试");
        JSONObject def = processArray.charDef(id);
        if (def == null) throw new IllegalArgumentException("缺少干员配置");
        JSONArray phases = def.getJSONArray("phases");
        int phase = number(edit, "evolvePhase", 0, phases.size() - 1);
        int level = number(edit, "level", 1, phases.getJSONObject(phase).getIntValue("maxLevel"));
        int potential = number(edit, "potential", 1, 1 + def.getIntValue("maxPotentialLevel"));
        int main = number(edit, "mainSkillLvl", 1, skillCap(def, phase, level));
        int trust = number(edit, "favorPoint", 0, Favor.max());
        if (!(edit.get("skills") instanceof Map) || !(edit.get("modules") instanceof Map))
            throw new IllegalArgumentException("缺少技能或模组设置");
        JSONObject mastery = edit.getJSONObject("skills"), levels = edit.getJSONObject("modules");
        Set<String> skills = new HashSet<>(), modules = new HashSet<>();
        Set<String> paths = new LinkedHashSet<>();
        if (processArray.inTraining(user, inst)) throw new IllegalArgumentException("这名干员正在训练室专精，请结束训练后编辑");
        for (var e : forms(op).entrySet()) {
            String form = e.getKey();
            JSONObject data = e.getValue();
            JSONArray slots = data.getJSONArray("skills");
            for (int i = 0; slots != null && i < slots.size(); i++) {
                JSONObject slot = slots.getJSONObject(i);
                String key = slot.getString("skillId");
                JSONObject sk = skillDef(form, key);
                if (sk == null) throw new IllegalArgumentException("存档中的技能缺少配置");
                String field = skillKey(form, key);
                skills.add(field);
                boolean unlocked = meets(sk.getJSONObject("unlockCond"), phase, level);
                int value = number(mastery, field, 0, unlocked && phase >= 2 && main >= 7 ? masteryCap(sk) : 0);
                slot.put("unlock", unlocked ? 1 : 0);
                slot.put("specializeLevel", value);
            }
            OperatorDefaults.selectSkill(data);
            JSONObject equip = data.getJSONObject("equip");
            if (equip == null) data.put("equip", equip = new JSONObject(true));
            String badge = null;
            for (String key : modules(form)) {
                JSONObject module = ArknightsApplication.uniequipTable.getJSONObject(key);
                if (module == null) continue;
                boolean initial = "INITIAL".equals(module.getString("type"));
                if (initial) badge = key;
                else if (!"ADVANCED".equals(module.getString("type"))) continue;
                int minPhase = getCharPhase(module.getString("unlockEvolvePhase"));
                boolean allowed = phase > minPhase || phase == minPhase && level >= module.getIntValue("unlockLevel");
                int value = initial ? 1 : number(levels, key, 0, allowed ? maxModule(module) : 0);
                if (!initial) modules.add(key);
                JSONObject slot = equip.getJSONObject(key);
                if (slot == null) equip.put(key, slot = new JSONObject(true));
                slot.put("locked", value == 0 ? 1 : 0);
                slot.put("level", Math.max(1, value));
                slot.put("hide", phase >= 2 ? 0 : 1);
            }
            fallbackEquip(data, equip, badge);
            repairSquads(troop.getJSONObject("squads"), op, inst, data, equip, badge, paths);
        }
        requireKeys(mastery, skills);
        requireKeys(levels, modules);
        if (phase != op.getIntValue("evolvePhase") || level != op.getIntValue("level")) op.put("exp", 0);
        op.put("level", level);
        op.put("evolvePhase", phase);
        if (phase == 2) processArray.ensureDefaultCurrentEquip(op, id, phase);
        op.put("mainSkillLvl", main);
        op.put("potentialRank", potential - 1);
        if (trust != op.getIntValue("favorPoint")) paths.addAll(Favor.set(troop, inst, trust));
        if (!version(op).equals(edit.getString("version"))) paths.add("troop.chars." + inst);
        return new Rewards.Change(new JSONArray(), paths);
    }

    private static boolean fallbackEquip(JSONObject slot, JSONObject equip, String badge) {
        String current = slot.getString("currentEquip");
        if (current == null || current.isBlank()) return false;
        JSONObject entry = equip.getJSONObject(current);
        if (entry == null || entry.getIntValue("locked") == 0) return false;
        slot.put("currentEquip", badge);
        return true;
    }

    private static void repairSquads(JSONObject squads, JSONObject op, String inst, JSONObject data,
                                     JSONObject equip, String badge, Set<String> paths) {
        if (squads == null) return;
        for (String key : squads.keySet()) {
            JSONArray slots = squads.getJSONObject(key).getJSONArray("slots");
            for (int i = 0; slots != null && i < slots.size(); i++) {
                JSONObject slot = slots.getJSONObject(i);
                if (slot == null || !inst.equals(slot.getString("charInstId"))
                        || processArray.templateNode(op, slot.getString("tmplId")) != data) continue;
                boolean changed = fallbackEquip(slot, equip, badge);
                JSONArray skills = data.getJSONArray("skills");
                int skill = slot.getIntValue("skillIndex");
                if (skills != null && (skill < 0 || skill >= skills.size() || skills.getJSONObject(skill).getIntValue("unlock") != 1)
                        && skill != data.getIntValue("defaultSkillIndex")) {
                    slot.put("skillIndex", data.getIntValue("defaultSkillIndex"));
                    changed = true;
                }
                if (changed) paths.add("troop.squads." + key + ".slots");
            }
        }
    }
}
