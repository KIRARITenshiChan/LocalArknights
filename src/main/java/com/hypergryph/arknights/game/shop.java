package com.hypergryph.arknights.game;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.Admin;
import com.hypergryph.arknights.ArknightsApplication;
import com.hypergryph.arknights.core.dao.userDao;
import com.hypergryph.arknights.core.pojo.Account;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import static com.hypergryph.arknights.core.monthlycard.MonthlyCard.*;
import static com.hypergryph.arknights.core.shop.GPGoodGrant.grant;
import static com.hypergryph.arknights.core.work.processArray.handleModifiedBuild;
import static com.hypergryph.arknights.core.work.processArray.handleUserDataChange;

@RestController
@RequestMapping({"/shop"})
public class shop {
    public shop() {
    }

    @PostMapping(
            value = {"/getSkinGoodList"},
            produces = {"application/json;charset=UTF-8"}
    )
    public JSONObject getSkinGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                      @RequestBody JSONObject JsonBody) {
        JSONArray goodList = new JSONArray();
        java.util.Map<String, JSONObject> fromFile = skinGoodListIndex();
        for (Map.Entry<String, Object> entry : ArknightsApplication.skinTable.entrySet()) {
            String skinId = entry.getKey();
            if (skinId.indexOf("@") == -1) {
                continue;
            }
            JSONObject skinData = ArknightsApplication.skinTable.getJSONObject(skinId);
            if (skinData == null || !skinData.getBooleanValue("isBuySkin")) {
                continue;
            }
            JSONObject displaySkin = skinData.getJSONObject("displaySkin");
            if (displaySkin == null) {
                continue;
            }
            // 配置里有这一件（官方在售）→ 完全沿用官方的 goodId / 价格 / 折扣 / 上下架时间
            JSONObject cfg = fromFile.get(skinId);
            JSONObject good = new JSONObject(true);
            good.put("charId", skinData.getString("charId"));
            good.put("skinId", skinId);
            if (cfg != null) {
                good.put("goodId", cfg.getString("goodId"));
                good.put("slotId", cfg.containsKey("slotId") ? cfg.getIntValue("slotId")
                        : displaySkin.getIntValue("sortId"));
                good.put("skinName", cfg.getString("skinName") != null
                        ? cfg.getString("skinName") : displaySkin.getString("skinName"));
                good.put("currencyUnit", cfg.getString("currencyUnit") != null
                        ? cfg.getString("currencyUnit") : "DIAMOND");
                good.put("originPrice", cfg.getIntValue("originPrice"));
                good.put("price", cfg.getIntValue("price"));
                good.put("discount", cfg.getIntValue("discount"));
            } else {
                int price = skinPriceOfSkinId(skinId);
                if (price <= 0) {
                    price = DEFAULT_SKIN_PRICE;
                }
                good.put("goodId", "SS_" + skinId);
                good.put("slotId", displaySkin.getIntValue("sortId"));
                good.put("skinName", displaySkin.getString("skinName"));
                good.put("currencyUnit", "DIAMOND");
                good.put("originPrice", price);
                good.put("price", price);
                good.put("discount", 0);
            }
            good.put("desc1", (Object) null);
            good.put("desc2", (Object) null);
            good.put("startDateTime", -1);
            good.put("endDateTime", -1);
            good.put("isRedeem", false);
            goodList.add(good);
        }

        JSONObject result = new JSONObject(true);
        JSONObject playerDataDelta = new JSONObject(true);
        playerDataDelta.put("modified", new JSONObject(true));
        playerDataDelta.put("deleted", new JSONObject(true));
        result.put("playerDataDelta", playerDataDelta);
        result.put("goodList", goodList);
        result.put("gachaGoodList", new JSONArray());
        ArknightsApplication.LOGGER.info("[shop] getSkinGoodList 返回 {} 个皮肤（全部标记可购买）", goodList.size());
        return result;
    }
    
    private static final int DEFAULT_SKIN_PRICE = 15;

    /** data/shop/SkinGoodList.json 的索引：skinId → 条目（缓存，文件变了要重启） */
    private static java.util.Map<String, JSONObject> SKIN_GOOD_INDEX;

    private static synchronized java.util.Map<String, JSONObject> skinGoodListIndex() {
        if (SKIN_GOOD_INDEX != null) {
            return SKIN_GOOD_INDEX;
        }
        java.util.Map<String, JSONObject> map = new java.util.HashMap<>();
        try {
            JSONObject cfg = ArknightsApplication.skinGoodList;
            JSONArray arr = cfg == null ? null : cfg.getJSONArray("goodList");
            if (arr != null) {
                for (int i = 0; i < arr.size(); i++) {
                    JSONObject g = arr.getJSONObject(i);
                    if (g == null) {
                        continue;
                    }
                    String sid = g.getString("skinId");
                    if (sid != null) {
                        map.put(sid, g);
                    }
                }
            }
        } catch (Exception e) {
            ArknightsApplication.LOGGER.warn("[shop] 读取 SkinGoodList.json 索引失败: {}", e.toString());
        }
        SKIN_GOOD_INDEX = map;
        return map;
    }

    private static String deriveSkinId(String goodId) {
        if (goodId == null) {
            return "";
        }
        String skinId = goodId.startsWith("SS_") ? goodId.substring(3) : goodId;
        int revIdx = skinId.lastIndexOf("_r");
        if (revIdx > 0 && revIdx + 2 < skinId.length()
                && skinId.substring(revIdx + 2).matches("\\d+")) {
            skinId = skinId.substring(0, revIdx);
        }
        return skinId;
    }

    private java.util.Set<String> ownedSkins(String secret) {
        java.util.Set<String> owned = new java.util.HashSet<>();
        try {
            List<Account> accounts = userDao.queryAccountBySecret(secret);
            if (accounts.size() != 1) {
                return owned;
            }
            JSONObject userData = JSONObject.parseObject(accounts.get(0).getUser());
            JSONObject skin = userData.getJSONObject("skin");
            JSONObject characterSkins = skin == null ? null : skin.getJSONObject("characterSkins");
            if (characterSkins != null) {
                for (String key : characterSkins.keySet()) {
                    if (characterSkins.getIntValue(key) > 0) {
                        owned.add(key);
                    }
                }
            }
        } catch (Exception e) {
            ArknightsApplication.LOGGER.warn("[shop] 读取皮肤拥有状态失败: {}", e.toString());
        }
        return owned;
    }

    private static int skinPriceOfSkinId(String skinId) {
        JSONObject shop = ArknightsApplication.skinGoodList;
        JSONArray list = shop == null ? null : shop.getJSONArray("goodList");
        if (list == null) {
            return 0;
        }
        for (int i = 0; i < list.size(); i++) {
            JSONObject good = list.getJSONObject(i);
            if (good != null && skinId.equals(deriveSkinId(good.getString("goodId")))) {
                return good.getIntValue("price");
            }
        }
        return 0;
    }

    @PostMapping(
            value = {"/buyGPGood"},
            produces = {"application/json;charset=UTF-8"}
    )
    public JSONObject buyGPGood(@RequestHeader(value = "secret", required = false) String secret,
                                @RequestBody JSONObject JsonBody,
                                HttpServletResponse response, HttpServletRequest request) {
        String clientIp = ArknightsApplication.getIpAddr(request);
        ArknightsApplication.LOGGER.info("[/" + clientIp + "] /shop/buyGPGood");
        ArknightsApplication.LOGGER.info("buyGPGood:" + JsonBody);

        String goodId = JsonBody.getString("goodId");
        List<Account> Accounts = userDao.queryAccountBySecret(secret);
        if (Accounts.size() != 1) {
            JSONObject result = new JSONObject(true);
            result.put("result", 2);
            result.put("error", "无法查询到此账户");
            return result;
        }
        Account account = Accounts.get(0);
        if (account.getBan() == 1L) {
            response.setStatus(403);
            JSONObject banned = new JSONObject(true);
            banned.put("statusCode", 403);
            banned.put("error", "Bad Request");
            banned.put("message", "account banned");
            return banned;
        }

        JSONObject userData = JSONObject.parseObject(account.getUser());
        JSONObject good = findGood(goodId);
        if (good == null) {
            response.setStatus(400);
            JSONObject miss = new JSONObject(true);
            miss.put("code", 5847);
            miss.put("msg", "invalid parameter");
            miss.put("info", "good not found: " + goodId);
            miss.put("message", "server error");
            return miss;
        }

        String[] gpPath = gpShopPath(goodId);
        if (gpPath != null) {
            String soldOut = checkAvailCount(good, userData, gpPath, goodId, 1);
            if (soldOut != null) {
                return badRequest(response, soldOut);
            }
        }

        JSONObject modified = new JSONObject(true);
        JSONArray items = grant(userData, good, account.getUid(), modified);
        com.hypergryph.arknights.core.function.MissionHelper.addProgress(userData, "BuyShopItem", 1);
        com.hypergryph.arknights.core.function.MissionHelper.refreshGuideV3(userData);
        userDao.setUserData(account.getUid(), userData);

        JSONObject playerDataDelta = new JSONObject(true);
        playerDataDelta.put("modified", modified);
        playerDataDelta.put("deleted", new JSONObject(true));

        JSONObject result = new JSONObject(true);
        result.put("items", items);
        result.put("playerDataDelta", playerDataDelta);
        ArknightsApplication.LOGGER.info("[shop] buyGPGood uid={} goodId={} modified={}",
                account.getUid(), goodId, modified.toJSONString());
        return result;
    }

    private static void mergeNode(JSONObject modified, String node, JSONObject delta) {
        com.hypergryph.arknights.core.shop.ShopPurchase.mergeNode(modified, node, delta);
    }

    private static java.util.Map<String, String> snapshotUserNodes(JSONObject userData) {
        java.util.Map<String, String> snapshot = new java.util.HashMap<>();
        for (String node : new String[]{"status", "inventory", "troop", "skin",
                "building", "dexNav", "consumable"}) {
            JSONObject obj = userData.getJSONObject(node);
            if (obj != null) {
                snapshot.put(node, obj.toJSONString());
            }
        }
        return snapshot;
    }

    private static void mergeNodeDiff(JSONObject modified, JSONObject userData,
                                      java.util.Map<String, String> before) {
        for (java.util.Map.Entry<String, String> e : before.entrySet()) {
            JSONObject now = userData.getJSONObject(e.getKey());
            if (now == null) {
                continue;
            }
            JSONObject old = JSONObject.parseObject(e.getValue());
            if (!now.equals(old)) {
                modified.put(e.getKey(), now);
            }
        }
    }

    private static void recordPurchase(JSONObject modified, JSONObject userData, String[] path,
                                       String goodId, int count, String costField, int costDelta) {
        com.hypergryph.arknights.core.shop.ShopPurchase.recordPurchase(modified, userData, path,
                goodId, count, costField, costDelta);
    }

    private static int boughtCount(JSONObject userData, String[] path, String goodId) {
        return com.hypergryph.arknights.core.shop.ShopPurchase.boughtCount(userData, path, goodId);
    }

    private static String checkAvailCount(JSONObject good, JSONObject userData, String[] path,
                                          String goodId, int count) {
        return com.hypergryph.arknights.core.shop.ShopPurchase
                .checkAvailCount(good, userData, path, goodId, count);
    }

    private static String[] gpShopPath(String goodId) {
        return com.hypergryph.arknights.core.shop.ShopPurchase.gpShopPath(goodId);
    }

    private static void setCurGroupId(JSONObject modified, JSONObject userData, String[] path, String groupId) {
        com.hypergryph.arknights.core.shop.ShopPurchase.setCurGroupId(modified, userData, path, groupId);
    }

    @PostMapping(
            value = {"/buySkinGood"},
            produces = {"application/json;charset=UTF-8"}
    )
    public JSONObject buySkinGood(@RequestHeader(value = "secret", required = false)String secret,@RequestBody JSONObject JsonBody, HttpServletResponse response, HttpServletRequest request) {
        String clientIp = ArknightsApplication.getIpAddr(request);
        ArknightsApplication.LOGGER.info("[/" + clientIp + "] /shop/buySkinGood");
        if (!ArknightsApplication.enableServer) {
            response.setStatus(400);
            JSONObject result = new JSONObject(true);
            result.put("statusCode", 400);
            result.put("error", "Bad Request");
            result.put("message", "server is close");
            return result;
        } else {
            String goodId = JsonBody.getString("goodId");
            List<Account> Accounts = userDao.queryAccountBySecret(secret);
            if (Accounts.size() != 1) {
                JSONObject result = new JSONObject(true);
                result.put("result", 2);
                result.put("error", "无法查询到此账户");
                return result;
            } else {
                Long uid = ((Account)Accounts.get(0)).getUid();
                JSONObject UserSyncData;
                if (((Account)Accounts.get(0)).getBan() == 1L) {
                    response.setStatus(500);
                    UserSyncData = new JSONObject(true);
                    UserSyncData.put("statusCode", 403);
                    UserSyncData.put("error", "Bad Request");
                    UserSyncData.put("message", "error");
                    return UserSyncData;
                } else {
                    UserSyncData = JSONObject.parseObject(((Account)Accounts.get(0)).getUser());

                    String skinId = deriveSkinId(goodId);
                    JSONObject skinNode = UserSyncData.getJSONObject("skin");
                    JSONObject characterSkins = skinNode.getJSONObject("characterSkins");
                    JSONObject skinTs = skinNode.getJSONObject("skinTs");

                    if (characterSkins.containsKey(skinId)) {
                        response.setStatus(400);
                        JSONObject dup = new JSONObject(true);
                        dup.put("code", 5847);
                        dup.put("msg", "invalid parameter");
                        dup.put("info", "skin already owned: " + skinId);
                        dup.put("message", "server error");
                        return dup;
                    }

                    int price = skinPriceOfSkinId(skinId);
                    if (price <= 0) {
                        price = DEFAULT_SKIN_PRICE;
                    }
                    JSONObject statusNode = UserSyncData.getJSONObject("status");
                    int androidDiamond = statusNode.getIntValue("androidDiamond");
                    int iosDiamond = statusNode.getIntValue("iosDiamond");
                    if (androidDiamond < price || iosDiamond < price) {
                        response.setStatus(400);
                        JSONObject poor = new JSONObject(true);
                        poor.put("code", 5847);
                        poor.put("msg", "invalid parameter");
                        poor.put("info", "not enough diamond: need " + price + " in both pools"
                                + ", have android=" + androidDiamond + " ios=" + iosDiamond);
                        poor.put("message", "server error");
                        return poor;
                    }

                    statusNode.put("androidDiamond", androidDiamond - price);
                    statusNode.put("iosDiamond", iosDiamond - price);

                    long nowTs = System.currentTimeMillis() / 1000L;
                    characterSkins.put(skinId, 1);
                    skinTs.put(skinId, nowTs);
                    com.hypergryph.arknights.core.function.MissionHelper.refreshGuideV3(UserSyncData);
                    userDao.setUserData(uid, UserSyncData);
                    JSONObject skinDelta = new JSONObject(true);
                    JSONObject skinsDelta = new JSONObject(true);
                    skinsDelta.put(skinId, 1);
                    JSONObject tsDelta = new JSONObject(true);
                    tsDelta.put(skinId, nowTs);
                    skinDelta.put("characterSkins", skinsDelta);
                    skinDelta.put("skinTs", tsDelta);

                    JSONObject statusDelta = new JSONObject(true);
                    statusDelta.put("androidDiamond", statusNode.getIntValue("androidDiamond"));
                    statusDelta.put("iosDiamond", statusNode.getIntValue("iosDiamond"));

                    JSONObject modified = new JSONObject(true);
                    modified.put("skin", skinDelta);
                    modified.put("status", statusDelta);
                    recordPurchase(modified, UserSyncData, new String[]{"CASH"}, goodId, 1, null, 0);
                    com.hypergryph.arknights.core.function.MissionHelper.refreshGuideV3(UserSyncData);
                    userDao.setUserData(uid, UserSyncData);

                    JSONObject playerDataDelta = new JSONObject(true);
                    playerDataDelta.put("deleted", new JSONObject(true));
                    playerDataDelta.put("modified", modified);

                    JSONObject result = new JSONObject(true);
                    result.put("playerDataDelta", playerDataDelta);
                    result.put("result", 0);

                    ArknightsApplication.LOGGER.info("[shop] uid={} 购买皮肤 {} 花费 {} 源石（android/ios 各扣一份，余额 {}/{}）",
                            uid, skinId, price, statusNode.getIntValue("androidDiamond"),
                            statusNode.getIntValue("iosDiamond"));
                    return result;
                }
            }
        }
    }

    @PostMapping(
            value = {"/buyLowGood"},
            produces = {"application/json;charset=UTF-8"}
    )
    public JSONObject buyLowGood(@RequestHeader(value = "secret", required = false)String secret,
                                 @RequestBody JSONObject JsonBody,
                                 HttpServletResponse response, HttpServletRequest request) {
        ArknightsApplication.LOGGER.info("[" + ArknightsApplication.getIpAddr(request) + "] /shop/buyLowGood");
        return buyShardGood(secret, JsonBody, response,
                ArknightsApplication.LowGoodList.getJSONArray("goodList"), "lggShard", false);
    }

    @PostMapping(
            value = {"/buyHighGood"},
            produces = {"application/json;charset=UTF-8"}
    )
    public JSONObject buyHighGood(@RequestHeader(value = "secret", required = false)String secret,
                                  @RequestBody JSONObject JsonBody,
                                  HttpServletResponse response, HttpServletRequest request) {
        ArknightsApplication.LOGGER.info("[" + ArknightsApplication.getIpAddr(request) + "] /shop/buyHighGood");
        return buyShardGood(secret, JsonBody, response,
                ArknightsApplication.HighGoodList.getJSONArray("goodList"), "hggShard", false);
    }

    @PostMapping(
            value = {"/buyClassicGood"},
            produces = {"application/json;charset=UTF-8"}
    )
    public JSONObject buyClassicGood(@RequestHeader(value = "secret", required = false) String secret,
            @RequestBody JSONObject JsonBody,
            HttpServletResponse response, HttpServletRequest request) {
        ArknightsApplication.LOGGER.info("[" + ArknightsApplication.getIpAddr(request) + "] /shop/buyClassicGood");
        return buyShardGood(secret, JsonBody, response,
                ArknightsApplication.ClassicGoodList.getJSONArray("goodList"), "classicShard", false, "CLASSIC");
    }

    @PostMapping(
            value = {"/buyExtraGood"},
            produces = {"application/json;charset=UTF-8"}
    )
    public JSONObject buyExtraGood(@RequestHeader(value = "secret", required = false)String secret,
                                   @RequestBody JSONObject JsonBody,
                                   HttpServletResponse response, HttpServletRequest request) {
        ArknightsApplication.LOGGER.info("[" + ArknightsApplication.getIpAddr(request) + "] /shop/buyExtraGood");
        return buyShardGood(secret, JsonBody, response,
        // 采购凭证店：购买记录/进度奖励都必须归到 shop.ES（之前默认落 "HS" → 归类错误）
                ArknightsApplication.ExtraGoodList.getJSONArray("goodList"), "4006", true, "ES");
    }

    @PostMapping(
            value = {"/decomposePotentialItem"},
            produces = {"application/json;charset=UTF-8"}
    )
    public JSONObject decomposePotentialItem(@RequestHeader(value = "secret", required = false)String secret,@RequestBody JSONObject JsonBody, HttpServletResponse response, HttpServletRequest request) {
        String clientIp = ArknightsApplication.getIpAddr(request);
        ArknightsApplication.LOGGER.info("[/" + clientIp + "] /shop/decomposePotentialItem");
        if (!ArknightsApplication.enableServer) {
            response.setStatus(400);
            JSONObject result = new JSONObject(true);
            result.put("statusCode", 400);
            result.put("error", "Bad Request");
            result.put("message", "server is close");
            return result;
        } else {
            JSONArray charInstIdList = JsonBody.getJSONArray("charInstIdList");
            List<Account> Accounts = userDao.queryAccountBySecret(secret);
            if (Accounts.size() != 1) {
                JSONObject result = new JSONObject(true);
                result.put("result", 2);
                result.put("error", "无法查询到此账户");
                return result;
            } else {
                Long uid = ((Account)Accounts.get(0)).getUid();
                JSONObject UserSyncData;
                if (((Account)Accounts.get(0)).getBan() == 1L) {
                    response.setStatus(500);
                    UserSyncData = new JSONObject(true);
                    UserSyncData.put("statusCode", 403);
                    UserSyncData.put("error", "Bad Request");
                    UserSyncData.put("message", "error");
                    return UserSyncData;
                } else {
                    UserSyncData = JSONObject.parseObject(((Account)Accounts.get(0)).getUser());
                    JSONArray itemGet = new JSONArray();

                    JSONObject status;
                    for(int i = 0; i < charInstIdList.size(); ++i) {
                        int lggShard = UserSyncData.getJSONObject("status").getIntValue("lggShard");
                        int hggShard = UserSyncData.getJSONObject("status").getIntValue("hggShard");
                        status = UserSyncData.getJSONObject("troop").getJSONObject("chars").getJSONObject(String.valueOf(charInstIdList.get(i)));
                        String CharId = status.getString("charId");
                        int pcount = UserSyncData.getJSONObject("inventory").getIntValue("p_" + CharId);
                        UserSyncData.getJSONObject("inventory").put("p_" + CharId, 0);
                        int rarity = ArknightsApplication.getCharRarity(CharId);
                        JSONObject item = new JSONObject(true);
                        if (rarity == 0) {
                            item.put("type", "LGG_SHD");
                            item.put("id", "4005");
                            item.put("count", pcount * 1);
                            itemGet.add(item);
                            UserSyncData.getJSONObject("status").put("lggShard", lggShard + pcount * 1);
                        } else if (rarity == 1) {
                            item.put("type", "LGG_SHD");
                            item.put("id", "4005");
                            item.put("count", pcount * 1);
                            itemGet.add(item);
                            UserSyncData.getJSONObject("status").put("lggShard", lggShard + pcount * 1);
                        } else if (rarity == 2) {
                            item.put("type", "LGG_SHD");
                            item.put("id", "4005");
                            item.put("count", pcount * 5);
                            itemGet.add(item);
                            UserSyncData.getJSONObject("status").put("lggShard", lggShard + pcount * 5);
                        } else if (rarity == 3) {
                            item.put("type", "HGG_SHD");
                            item.put("id", "4004");
                            item.put("count", pcount * 1);
                            itemGet.add(item);
                            UserSyncData.getJSONObject("status").put("hggShard", hggShard + pcount * 1);
                        } else if (rarity == 4) {
                            item.put("type", "HGG_SHD");
                            item.put("id", "4004");
                            item.put("count", pcount * 5);
                            itemGet.add(item);
                            UserSyncData.getJSONObject("status").put("hggShard", hggShard + pcount * 5);
                        } else if (rarity == 5) {
                            item.put("type", "HGG_SHD");
                            item.put("id", "4004");
                            item.put("count", pcount * 10);
                            itemGet.add(item);
                            UserSyncData.getJSONObject("status").put("hggShard", hggShard + pcount * 10);
                        }
                    }

                    com.hypergryph.arknights.core.function.MissionHelper.refreshGuideV3(UserSyncData);
                    userDao.setUserData(uid, UserSyncData);
                    JSONObject result = new JSONObject(true);
                    JSONObject playerDataDelta = new JSONObject(true);
                    JSONObject modified = new JSONObject(true);
                    status = new JSONObject(true);
                    status.put("lggShard", UserSyncData.getJSONObject("status").getIntValue("lggShard"));
                    status.put("hggShard", UserSyncData.getJSONObject("status").getIntValue("hggShard"));
                    modified.put("status", status);
                    modified.put("inventory", UserSyncData.getJSONObject("inventory"));
                    playerDataDelta.put("modified", modified);
                    playerDataDelta.put("deleted", new JSONObject(true));
                    result.put("items", itemGet);
                    result.put("playerDataDelta", playerDataDelta);
                    result.put("result", 0);
                    return result;
                }
            }
        }
    }

    @RequestMapping({"/getCashGoodList"})
    public JSONObject getCashGoodList() {
        JSONObject result = new JSONObject();
        JSONArray CashGoodList = ArknightsApplication.CashGoodList;
        result.put("goodList", CashGoodList);
        JSONObject playerDataDelta = new JSONObject();
        playerDataDelta.put("modified", new JSONObject());
        playerDataDelta.put("deleted", new JSONObject());
        result.put("playerDataDelta", playerDataDelta);
        return result;
    }

    @RequestMapping({"/getGPGoodList"})
    public JSONObject getGPGoodList(@RequestHeader(value = "secret", required = false) String secret) {
        return ArknightsApplication.GPGoodList;
    }

    @RequestMapping({"/getLowGoodList"})
    public JSONObject getLowGoodList(@RequestHeader(value = "secret", required = false) String secret) {
        return ArknightsApplication.LowGoodList;
    }

    @RequestMapping({"/getHighGoodList"})
    public JSONObject getHighGoodList(@RequestHeader(value = "secret", required = false) String secret) {
        return ArknightsApplication.HighGoodList;
    }

    @RequestMapping({"/getExtraGoodList"})
    public JSONObject getExtraGoodList(@RequestHeader(value = "secret", required = false) String secret) {
        return ArknightsApplication.ExtraGoodList;
    }

    @RequestMapping({"/getLMTGSGoodList"})
    public JSONObject getLMTGSGoodList() {
        return ArknightsApplication.LMTGSGoodList;
    }

    @RequestMapping({"/getEPGSGoodList"})
    public JSONObject getEPGSGoodList(@RequestHeader(value = "secret", required = false) String secret) {
        return ArknightsApplication.EPGSGoodList;
    }

    @RequestMapping({"/getRepGoodList"})
    public JSONObject getRepGoodList(@RequestHeader(value = "secret", required = false) String secret) {
        return ArknightsApplication.RepGoodList;
    }

    @RequestMapping({"/getFurniGoodList"})
    public JSONObject getFurniGoodList() {
        return ArknightsApplication.FurniGoodList;
    }

    @RequestMapping({"/getSocialGoodList"})
    public JSONObject getSocialGoodList(@RequestHeader(value = "secret", required = false) String secret) {
        JSONObject userData = null;
        String uid = null;
        try {
            List<Account> accounts = userDao.queryAccountBySecret(secret);
            if (accounts.size() == 1) {
                Account account = accounts.get(0);
                uid = String.valueOf(account.getUid());
                userData = JSONObject.parseObject(account.getUser());
            }
        } catch (Exception ignored) {
        }
        return buildSocialGoodList(userData, uid);
    }

    private static volatile java.util.List<Object[]> CHAR_UNLOCK_CACHE = null;
    private static volatile java.util.Map<String, String> CHAR_NAME_CACHE = null;

    private static void loadCharUnlocks() {
        if (CHAR_UNLOCK_CACHE != null && CHAR_NAME_CACHE != null) {
            return;
        }
        synchronized (shop.class) {
            if (CHAR_UNLOCK_CACHE != null && CHAR_NAME_CACHE != null) {
                return;
            }
            java.util.List<Object[]> list = new java.util.ArrayList<>();
            java.util.Map<String, String> names = new java.util.HashMap<>();
            try {
                String base = System.getProperty("user.dir") + "/data/excel/";
                JSONObject st = JSONObject.parseObject(new String(
                        java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(base + "shop_client_table.json")),
                        java.nio.charset.StandardCharsets.UTF_8));
                JSONObject groups = st.getJSONObject("creditUnlockGroup");
                if (groups != null) {
                    // 两个组的 charDict 合并（同一干员取最小 unlockNum），按累计消费解锁
                    java.util.Map<String, Integer> merged = new java.util.LinkedHashMap<>();
                    for (String gid : groups.keySet()) {
                        JSONObject g = groups.getJSONObject(gid);
                        JSONArray dict = g == null ? null : g.getJSONArray("charDict");
                        if (dict == null) {
                            continue;
                        }
                        for (int i = 0; i < dict.size(); i++) {
                            JSONObject e = dict.getJSONObject(i);
                            if (e == null) {
                                continue;
                            }
                            String cid = e.getString("charId");
                            int need = e.getIntValue("unlockNum");
                            Integer old = merged.get(cid);
                            if (old == null || need < old) {
                                merged.put(cid, need);
                            }
                        }
                    }
                    for (java.util.Map.Entry<String, Integer> en : merged.entrySet()) {
                        list.add(new Object[]{en.getKey(), en.getValue()});
                    }
                }
                // 干员名字
                JSONObject chars = JSONObject.parseObject(new String(
                        java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(base + "character_table.json")),
                        java.nio.charset.StandardCharsets.UTF_8));
                if (chars != null) {
                    for (String cid : chars.keySet()) {
                        JSONObject c = chars.getJSONObject(cid);
                        if (c != null) {
                            names.put(cid, c.getString("name"));
                        }
                    }
                }
            } catch (Exception e) {
                ArknightsApplication.LOGGER.error("[shop] 读取信用商店干员解锁失败: {}", e.toString());
            }
            CHAR_UNLOCK_CACHE = list;
            CHAR_NAME_CACHE = names;
            ArknightsApplication.LOGGER.info("[shop] 信用商店干员解锁 {} 条", list.size());
        }
    }

    private static volatile java.util.List<Object[]> SOCIAL_POOL_CACHE = null;

    private static java.util.List<Object[]> socialPool() {
        if (SOCIAL_POOL_CACHE != null) {
            return SOCIAL_POOL_CACHE;
        }
        synchronized (shop.class) {
            if (SOCIAL_POOL_CACHE != null) {
                return SOCIAL_POOL_CACHE;
            }
            java.util.List<Object[]> pool = new java.util.ArrayList<>();
            pool.add(new Object[]{"4001", "GOLD", "龙门币", "T1", "gold_2", 100, 1800});
            pool.add(new Object[]{"7002", "TKT_INST_FIN", "加急许可", "T1", "speed_3", 160, 1});
            pool.add(new Object[]{"3401", "MATERIAL", "家具零件", "T1", "complexcoin_3", 160, 20});
            try {
                String path = System.getProperty("user.dir") + "/data/excel/item_table.json";
                String content = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)),
                        java.nio.charset.StandardCharsets.UTF_8);
                JSONObject table = JSONObject.parseObject(content);
                JSONObject items = table.getJSONObject("items");
                if (items != null) {
                    for (String id : items.keySet()) {
                        JSONObject it = items.getJSONObject(id);
                        if (it == null) {
                            continue;
                        }
                        String rarity = it.getString("rarity");
                        if (rarity == null || !rarity.startsWith("TIER_")) {
                            continue;
                        }
                        int tier;
                        try {
                            tier = Integer.parseInt(rarity.substring(5));
                        } catch (Exception e) {
                            continue;
                        }
                        if (tier < 1 || tier > 4) {
                            continue;
                        }
                        if (!"MATERIAL".equals(it.getString("itemType"))) {
                            continue;
                        }
                        String name = it.getString("name");
                        if (name == null || name.isEmpty()) {
                            continue;
                        }
                        // 只收普通材料（3xxxx/3xxx）和经验卡（2001~2004），排除干员信物 p_char_*、芯片 32xx
                        boolean isMaterial = id.matches("^3\\d{3,4}$") && !id.startsWith("32");
                        boolean isExpCard = id.matches("^200[1-4]$");
                        if (!isMaterial && !isExpCard) {
                            continue;
                        }
                        int price = tier <= 1 ? 80 : (tier == 2 ? 120 : 160);
                        int count = tier <= 1 ? 2 : (tier == 2 ? 2 : 1);
                        String type = isExpCard ? "CARD_EXP" : "MATERIAL";
                        pool.add(new Object[]{id, type, name, "T" + tier, "goods_" + id, price, count});
                    }
                }
            } catch (Exception e) {
                ArknightsApplication.LOGGER.error("[shop] 读 item_table 失败，信用商店用小池子: {}", e.toString());
            }
            if (pool.size() < 12) {
                pool.add(new Object[]{"30011", "MATERIAL", "源岩", "T1", "goods_2", 80, 2});
                pool.add(new Object[]{"30051", "MATERIAL", "双酮", "T1", "goods_13", 120, 2});
                pool.add(new Object[]{"30061", "MATERIAL", "破损装置", "T1", "goods_17", 160, 2});
                pool.add(new Object[]{"2001", "CARD_EXP", "基础作战记录", "T1", "exp_2", 100, 9});
            }
            ArknightsApplication.LOGGER.info("[shop] 信用商店候选池 {} 种商品", pool.size());
            SOCIAL_POOL_CACHE = pool;
            return pool;
        }
    }

    private static JSONObject buildSocialGoodList(JSONObject userData, String uid) {
        java.time.ZonedDateTime nowCn = java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Shanghai"));
        String day = String.format("%04d%02d%02d", nowCn.getYear(), nowCn.getMonthValue(), nowCn.getDayOfMonth());
        String shopId = "SOCIAL" + day;

        JSONObject socialShop = null;
        if (userData != null) {
            JSONObject shopNode = userData.getJSONObject("shop");
            socialShop = shopNode == null ? null : shopNode.getJSONObject("SOCIAL");
        }
        int spent = 0;
        JSONArray info = new JSONArray();
        JSONObject charPurchase = new JSONObject(true);
        if (socialShop != null) {
            // costSocialPoint 是「累计」消费（决定信用等级 1→2、干员解锁），跨天不清；
            // 只有当天货架（info）才随 curShopId 一起刷新
            spent = socialShop.getIntValue("costSocialPoint");
            if (shopId.equals(socialShop.getString("curShopId"))) {
                JSONArray old = socialShop.getJSONArray("info");
                if (old != null) {
                    info = old;
                }
            }
            JSONObject cp = socialShop.getJSONObject("charPurchase");
            if (cp != null) {
                charPurchase = cp;
            }
        }

        java.util.List<Object[]> pool = socialPool();
        java.util.Random rnd = new java.util.Random(Long.parseLong(day));
        java.util.List<Object[]> shuffled = new java.util.ArrayList<>(pool);
        java.util.Collections.shuffle(shuffled, rnd);
        JSONArray goodList = new JSONArray();
        int slot = 1;
        // 先放已解锁的干员商品（官服：slot 1 起，price 100，availCount 1，goodId=SOCIAL{day}_char_{charId}）
        loadCharUnlocks();
        java.util.List<Object[]> unlocks = CHAR_UNLOCK_CACHE;
        if (unlocks != null) {
            for (Object[] u : unlocks) {
                if (slot > 10) {
                    break;
                }
                String charId = (String) u[0];
                int unlockNum = (Integer) u[1];
                if (spent < unlockNum) {
                    continue;
                }
                // charPurchase 里存的是剩余可购买次数：买过（<=0）就不再上架
                if (charPurchase.containsKey(charId) && charPurchase.getIntValue(charId) <= 0) {
                    continue;
                }
                JSONObject item = new JSONObject(true);
                item.put("id", charId);
                item.put("count", 1);
                item.put("type", "CHAR");
                JSONObject good = new JSONObject(true);
                good.put("goodId", "SOCIAL" + day + "_" + charId);
                good.put("displayName", CHAR_NAME_CACHE == null ? charId : CHAR_NAME_CACHE.getOrDefault(charId, charId));
                good.put("originPrice", 100);
                good.put("price", 100);
                good.put("discount", 0);
                good.put("slotId", slot);
                good.put("availCount", 1);
                good.put("item", item);
                goodList.add(good);
                slot++;
            }
        }
        for (; slot <= 10; slot++) {
            Object[] def = shuffled.get((slot - 1) % shuffled.size());
            int originPrice = (Integer) def[5];
            double[] discounts = {0.5, 0.75, 0.0};
            double discount = discounts[rnd.nextInt(discounts.length)];
            int price = discount <= 0 ? originPrice : Math.max(10, (int) Math.round(originPrice * discount));
            JSONObject item = new JSONObject(true);
            item.put("id", def[0]);
            item.put("count", def[6]);
            item.put("type", def[1]);
            JSONObject good = new JSONObject(true);
            good.put("goodId", "SOCIAL" + day + "_" + def[3] + "_" + def[4] + "_" + slot);
            good.put("displayName", def[2]);
            good.put("originPrice", originPrice);
            good.put("price", price);
            good.put("discount", discount);
            good.put("slotId", slot);
            good.put("availCount", 1);
            good.put("item", item);
            goodList.add(good);
        }

        JSONObject socialDelta = new JSONObject(true);
        socialDelta.put("curShopId", shopId);
        socialDelta.put("info", info);
        socialDelta.put("charPurchase", charPurchase);
        JSONObject shopDelta = new JSONObject(true);
        shopDelta.put("SOCIAL", socialDelta);
        JSONObject modified = new JSONObject(true);
        modified.put("shop", shopDelta);
        JSONObject playerDataDelta = new JSONObject(true);
        playerDataDelta.put("modified", modified);
        playerDataDelta.put("deleted", new JSONObject(true));

        JSONObject result = new JSONObject(true);
        result.put("goodList", goodList);
        result.put("charPurchase", charPurchase);
        result.put("costSocialPoint", spent);
        result.put("creditGroup", spent >= 4000 ? "creditGroup2" : "creditGroup1");
        result.put("playerDataDelta", playerDataDelta);
        return result;
    }

    private static JSONObject findSocialGood(JSONObject userData, String uid, String goodId) {
        JSONObject list = buildSocialGoodList(userData, uid);
        JSONArray goodList = list.getJSONArray("goodList");
        if (goodList == null || goodId == null) {
            return null;
        }
        for (int i = 0; i < goodList.size(); i++) {
            JSONObject g = goodList.getJSONObject(i);
            if (g != null && goodId.equals(g.getString("goodId"))) {
                return g;
            }
        }
        return null;
    }


    @RequestMapping({"/getClassicGoodList"})
    public JSONObject getClassicGoodList() {
        return ArknightsApplication.ClassicGoodList;
    }

    private JSONObject buyShardGood(String secret, JSONObject JsonBody, HttpServletResponse response,
                                    JSONArray goodList, String currencyField, boolean currencyInInventory) {
        return buyShardGood(secret, JsonBody, response, goodList, currencyField, currencyInInventory,
                "lggShard".equals(currencyField) ? "LS" : "HS");
    }

    private JSONObject buyShardGood(String secret, JSONObject JsonBody, HttpServletResponse response,
                                    JSONArray goodList, String currencyField, boolean currencyInInventory,
                                    String shopKey) {
        if (!ArknightsApplication.enableServer) {
            response.setStatus(400);
            JSONObject closed = new JSONObject(true);
            closed.put("statusCode", 400);
            closed.put("error", "Bad Request");
            closed.put("message", "server is close");
            return closed;
        }

        String goodId = JsonBody.getString("goodId");
        int count;
        try {
            count = JsonBody.containsKey("count") ? Integer.parseInt(JsonBody.getString("count")) : 1;
        } catch (NumberFormatException invalid) {
            return badRequest(response, "invalid count");
        }
        if (count <= 0) return badRequest(response, "invalid count");

        List<Account> Accounts = userDao.queryAccountBySecret(secret);
        if (Accounts.size() != 1) {
            JSONObject result = new JSONObject(true);
            result.put("result", 2);
            result.put("error", "无法查询到此账户");
            return result;
        }
        Account account = Accounts.get(0);
        if (account.getBan() == 1L) {
            response.setStatus(403);
            JSONObject banned = new JSONObject(true);
            banned.put("statusCode", 403);
            banned.put("error", "Bad Request");
            banned.put("message", "account banned");
            return banned;
        }

        JSONObject good = null;
        if (goodList != null && goodId != null) {
            for (int i = 0; i < goodList.size(); i++) {
                JSONObject g = goodList.getJSONObject(i);
                if (g != null && goodId.equals(g.getString("goodId"))) {
                    good = g;
                    break;
                }
            }
        }
        if (good == null) {
            return badRequest(response, "good not found: " + goodId);
        }
        // 进度商品（goodType=PROGRESS）：item/price 都是 null，奖励来自 progressGoodList 的当前档位
        if ("PROGRESS".equals(good.getString("goodType"))) {
            return buyProgressGood(account, good, count, shopKey, currencyField, currencyInInventory, response);
        }
        JSONObject itemDef = good.getJSONObject("item");
        if (itemDef == null) {
            return badRequest(response, "good has no item: " + goodId);
        }

        long priceL = (long) good.getIntValue("price") * Math.max(1, count);
        if (priceL < 0 || priceL > Integer.MAX_VALUE) {
            return badRequest(response, "price overflow: unit=" + good.getIntValue("price") + ", count=" + count);
        }
        int price = (int) priceL;
        JSONObject userData = JSONObject.parseObject(account.getUser());

        String[] shopPath = new String[]{shopKey};
        String soldOut = checkAvailCount(good, userData, shopPath, goodId, count);
        if (soldOut != null) {
            return badRequest(response, soldOut);
        }

        JSONObject status = userData.getJSONObject("status");
        JSONObject inventory = userData.getJSONObject("inventory");
        JSONObject statusSnap = JSONObject.parseObject(status.toJSONString());
        JSONObject inventorySnap = JSONObject.parseObject(inventory.toJSONString());

        int balance = currencyInInventory ? inventory.getIntValue(currencyField)
                : status.getIntValue(currencyField);
        if (balance < price) {
            return badRequest(response, "not enough " + currencyField
                    + ": need " + price + ", have " + balance);
        }

        JSONObject modified = new JSONObject(true);
        JSONObject currencyDelta = new JSONObject(true);
        currencyDelta.put(currencyField, balance - price);
        if (currencyInInventory) {
            inventory.put(currencyField, balance - price);
            mergeNode(modified, "inventory", currencyDelta);
        } else {
            status.put(currencyField, balance - price);
            mergeNode(modified, "status", currencyDelta);
        }

        JSONObject grant = new JSONObject(true);
        grant.put("id", itemDef.getString("id"));
        grant.put("type", itemDef.getString("type"));
        long quantity = (long) itemDef.getIntValue("count") * count;
        if (quantity <= 0 || quantity > Integer.MAX_VALUE ||
                ("MATERIAL".equals(itemDef.getString("type")) &&
                        inventory.getIntValue(itemDef.getString("id")) > Integer.MAX_VALUE - quantity))
            return badRequest(response, "invalid reward count");
        grant.put("count", (int) quantity);

        JSONArray items = new JSONArray();
        if ("CHAR".equals(grant.getString("type"))) {
            ArknightsApplication.LOGGER.info("[shop] uid={} 购买干员 {} x{}",
                    account.getUid(), grant.getString("id"), grant.getIntValue("count"));
            userData = handleUserDataChange(grant, userData, account.getUid(), 0, items);
            // 官方实测（057_05 / 057_07）：troop/building/dexNav 都只发受影响的那一个干员，
            // 重复购买时 troop.chars 为空对象，只更新 curCharInstId。
            int newInstId = 0;
            boolean isNewChar = false;
            if (!items.isEmpty()) {
                JSONObject it0 = items.getJSONObject(0);
                JSONObject cg0 = it0 == null ? null : it0.getJSONObject("charGet");
                if (cg0 != null) {
                    newInstId = cg0.getIntValue("charInstId");
                    isNewChar = cg0.getIntValue("isNew") == 1;
                }
            }
            JSONObject troopAll = userData.getJSONObject("troop");
            JSONObject charsAll = troopAll == null ? null : troopAll.getJSONObject("chars");
            JSONObject charNode = (charsAll == null || newInstId <= 0)
                    ? null : charsAll.getJSONObject(String.valueOf(newInstId));
            JSONObject troopDelta = new JSONObject(true);
            JSONObject charsDelta = new JSONObject(true);
            if (isNewChar && charNode != null) {
                charsDelta.put(String.valueOf(newInstId), charNode.clone());
            }
            troopDelta.put("chars", charsDelta);
            if (isNewChar && charNode != null && troopAll.getJSONObject("charGroup") != null) {
                String cid0 = charNode.getString("charId");
                JSONObject groupAll = troopAll.getJSONObject("charGroup");
                if (groupAll.containsKey(cid0)) {
                    JSONObject groupDelta = new JSONObject(true);
                    groupDelta.put(cid0, groupAll.getJSONObject(cid0));
                    troopDelta.put("charGroup", groupDelta);
                }
            }
            if (troopAll != null) {
                troopDelta.put("curCharInstId", troopAll.getIntValue("curCharInstId"));
            }
            modified.put("troop", troopDelta);

            // building：只发新干员的基建角色
            if (isNewChar && newInstId > 0) {
                JSONObject buildingAll = userData.getJSONObject("building");
                JSONObject bCharsAll = buildingAll == null ? null : buildingAll.getJSONObject("chars");
                JSONObject bNode = bCharsAll == null ? null : bCharsAll.getJSONObject(String.valueOf(newInstId));
                if (bNode != null) {
                    JSONObject bDelta = new JSONObject(true);
                    JSONObject bChars = new JSONObject(true);
                    bChars.put(String.valueOf(newInstId), bNode.clone());
                    bDelta.put("chars", bChars);
                    modified.put("building", bDelta);
                }
            }

            // dexNav：只发这一个干员的图鉴条目（新获得时 count=1，重复时 +1）
            String dCharId = charNode == null ? grant.getString("id") : charNode.getString("charId");
            JSONObject dexAll = userData.getJSONObject("dexNav");
            JSONObject dexCharsAll = dexAll == null ? null : dexAll.getJSONObject("character");
            JSONObject dexEntry = dexCharsAll == null ? null : dexCharsAll.getJSONObject(dCharId);
            if (dexEntry != null) {
                JSONObject dexDelta = new JSONObject(true);
                JSONObject oneChar = new JSONObject(true);
                oneChar.put(dCharId, dexEntry.clone());
                dexDelta.put("character", oneChar);
                modified.put("dexNav", dexDelta);
            }

            // 新干员 → 刷新「干员数量」勋章（官方 057_05 的 modified.medal）
            if (isNewChar) {
                JSONObject medalDelta = com.hypergryph.arknights.core.work.processArray
                        .updateCharNumMedals(userData);
                if (medalDelta != null) {
                    modified.put("medal", medalDelta);
                }
            }
        } else {
            // 只发放一次，按存档差异组装增量。
            java.util.Map<String, String> before = snapshotUserNodes(userData);
            userData = handleUserDataChange(grant, userData, account.getUid(), 0);
            mergeNodeDiff(modified, userData, before);
            items.add(grant);
        }

        com.hypergryph.arknights.core.function.MissionHelper.refreshGuideV3(userData);

        recordPurchase(modified, userData, shopPath, goodId, count,
                "lggShard".equals(currencyField) ? "lggCostTotal" : null,
                "lggShard".equals(currencyField) ? price : 0);
        // 每日/周任务：在资质/高级/采购凭证区购买任意商品
        com.hypergryph.arknights.core.function.MissionHelper.addProgress(userData, "BuyShopItem", 1);
        userDao.setUserData(account.getUid(), userData);

        // 只回真正变化的字段（之前会把整个 status/inventory 塞回去，几十 KB）
        JSONObject slimStatus = diffChanged(statusSnap, userData.getJSONObject("status"));
        if (slimStatus.isEmpty()) {
            modified.remove("status");
        } else {
            modified.put("status", slimStatus);
        }
        JSONObject slimInv = diffChanged(inventorySnap, userData.getJSONObject("inventory"));
        // 官方不会把「原本没有、现在为 0」的键放进增量（例如重复干员给的 p_char_xxx: 0）
        for (String k : new java.util.ArrayList<>(slimInv.keySet())) {
            if (slimInv.getIntValue(k) == 0 && !inventorySnap.containsKey(k)) {
                slimInv.remove(k);
            }
        }
        if (slimInv.isEmpty()) {
            modified.remove("inventory");
        } else if (modified.getJSONObject("inventory") != null) {
            JSONObject merged = modified.getJSONObject("inventory");
            merged.putAll(slimInv);
            modified.put("inventory", merged);
        } else {
            modified.put("inventory", slimInv);
        }

        JSONObject playerDataDelta = new JSONObject(true);
        playerDataDelta.put("modified", modified);
        playerDataDelta.put("deleted", new JSONObject(true));

        JSONObject result = new JSONObject(true);
        result.put("items", items);                 // 官方顺序：items 在前
        result.put("playerDataDelta", playerDataDelta);
        ArknightsApplication.LOGGER.info("[shop] uid={} 购买 {} x{} 花费 {}{}，modified={}",
                account.getUid(), goodId, count, price, currencyField, modified.toJSONString());
        return result;
    }

    /**
     * 进度商品购买（高级凭证店 HS_3091 / 采购凭证店同构）
     * 官方抓包 032_06/032_08：每买一次推进一档
     *   user.shop.HS.progressInfo[progressGoodId] = {count, order}
     *   花掉 levels[order-1].price，发 levels[order-1].item，order += 1
     */
    private JSONObject buyProgressGood(Account account, JSONObject good, int count,
            String shopKey, String currencyField, boolean currencyInInventory,
            HttpServletResponse response) {
        String progressId = good.getString("progressGoodId");
        if (progressId == null) {
            return badRequest(response, "progress good has no progressGoodId: " + good.getString("goodId"));
        }
        if (count != 1) {
            return badRequest(response, "进度商品一次只能买 1 个");
        }
        JSONObject table;
        if ("CLASSIC".equals(shopKey)) {
            table = ArknightsApplication.ClassicGoodList;
        } else if ("ES".equals(shopKey)) {
            table = ArknightsApplication.ExtraGoodList;
        } else {
            table = ArknightsApplication.HighGoodList;
        }
        JSONObject chains = table == null ? null : table.getJSONObject("progressGoodList");
        JSONArray levels = chains == null ? null : chains.getJSONArray(progressId);
        if (levels == null || levels.isEmpty()) {
            return badRequest(response, "progressGoodList 里没有: " + progressId);
        }

        JSONObject userData = JSONObject.parseObject(account.getUser());
        JSONObject shopNode = userData.getJSONObject("shop");
        if (shopNode == null) {
            shopNode = new JSONObject(true);
            userData.put("shop", shopNode);
        }
        JSONObject shopState = shopNode.getJSONObject(shopKey);
        if (shopState == null) {
            shopState = new JSONObject(true);
            shopState.put("curShopId", "");
            shopState.put("info", new JSONArray());
            shopState.put("progressInfo", new JSONObject(true));
            shopNode.put(shopKey, shopState);
        }
        JSONObject progressInfo = shopState.getJSONObject("progressInfo");
        if (progressInfo == null) {
            progressInfo = new JSONObject(true);
            shopState.put("progressInfo", progressInfo);
        }
        JSONObject node = progressInfo.getJSONObject(progressId);
        if (node == null) {
            node = new JSONObject(true);
            node.put("count", 0);
            node.put("order", 1);
            progressInfo.put(progressId, node);
        }
        int order = node.getIntValue("order");
        if (order < 1) {
            order = 1;
        }
        if (order > levels.size()) {
            return badRequest(response, "该进度奖励已买完（" + progressId + " 共 " + levels.size() + " 档）");
        }

        JSONObject level = levels.getJSONObject(order - 1);
        int price = level.getIntValue("price");
        JSONObject itemDef = level.getJSONObject("item");
        if (itemDef == null) {
            return badRequest(response, "该档位没有物品: " + progressId + "#" + order);
        }

        JSONObject status = userData.getJSONObject("status");
        JSONObject inventory = userData.getJSONObject("inventory");
        int balance = currencyInInventory ? inventory.getIntValue(currencyField)
                : status.getIntValue(currencyField);
        if (balance < price) {
            return badRequest(response, "not enough " + currencyField + ": need " + price + ", have " + balance);
        }

        JSONObject modified = new JSONObject(true);
        JSONObject currencyDelta = new JSONObject(true);
        currencyDelta.put(currencyField, balance - price);
        if (currencyInInventory) {
            inventory.put(currencyField, balance - price);
            mergeNode(modified, "inventory", currencyDelta);
        } else {
            status.put(currencyField, balance - price);
            mergeNode(modified, "status", currencyDelta);
        }

        JSONObject grant = new JSONObject(true);
        grant.put("id", itemDef.getString("id"));
        grant.put("type", itemDef.getString("type"));
        grant.put("count", itemDef.getIntValue("count"));
        JSONArray items = new JSONArray();
        if ("CHAR".equals(grant.getString("type"))) {
            java.util.Map<String, String> before = snapshotUserNodes(userData);
            userData = handleUserDataChange(grant, userData, account.getUid(), 0, items);
            mergeShopCharGrant(modified, before, userData);
        } else {
            // 只走 handleUserDataChange（handleModifiedBuild 也会改 userData，两个都调会发双份）
            userData = handleUserDataChange(grant, userData, account.getUid(), 0);
            items.add(grant);
        }

        node.put("order", order + 1);
        node.put("count", node.getIntValue("count") + 1);
        // 货币变化后 status 里的值可能又被 grant 改过，重新取一遍
        JSONObject statusDelta = modified.getJSONObject("status");
        if (statusDelta == null) {
            statusDelta = new JSONObject(true);
            modified.put("status", statusDelta);
        }
        statusDelta.put(currencyField, userData.getJSONObject("status").getIntValue(currencyField));
        statusDelta.put("gachaTicket", userData.getJSONObject("status").getIntValue("gachaTicket"));
        statusDelta.put("tenGachaTicket", userData.getJSONObject("status").getIntValue("tenGachaTicket"));

        JSONObject shopDelta = new JSONObject(true);
        JSONObject one = new JSONObject(true);
        one.put("curShopId", shopState.getString("curShopId"));
        one.put("info", shopState.getJSONArray("info"));
        one.put("progressInfo", progressInfo);
        shopDelta.put(shopKey, one);
        modified.put("shop", shopDelta);

        // 注意：官服 tshop 里只有模板商店（shop_actXXX），凭证店(HS/LS/CLASSIC/ES)不进 tshop

        com.hypergryph.arknights.core.function.MissionHelper.addProgress(userData, "BuyShopItem", 1);
        userDao.setUserData(account.getUid(), userData);

        JSONObject playerDataDelta = new JSONObject(true);
        playerDataDelta.put("modified", modified);
        playerDataDelta.put("deleted", new JSONObject(true));
        JSONObject result = new JSONObject(true);
        result.put("playerDataDelta", playerDataDelta);
        result.put("items", items);
        result.put("result", 0);
        ArknightsApplication.LOGGER.info("[shop] uid={} 买进度商品 {} 第 {} 档，花费 {}{}，下一档 {}",
                account.getUid(), good.getString("goodId"), order, price, currencyField, order + 1);
        return result;
    }

    /** 发干员时把 troop/dexNav/building 变化并进 modified（简化版） */
    private static void mergeShopCharGrant(JSONObject modified, Map<String, String> before, JSONObject userData) {
        JSONObject troop = userData.getJSONObject("troop");
        JSONObject chars = troop == null ? null : troop.getJSONObject("chars");
        if (chars != null) {
            JSONObject modChars = new JSONObject(true);
            for (String k : chars.keySet()) {
                if (!before.containsKey("troop." + k)) {
                    modChars.put(k, chars.getJSONObject(k));
                }
            }
            if (!modChars.isEmpty()) {
                JSONObject t = new JSONObject(true);
                t.put("chars", modChars);
                modified.put("troop", t);
            }
        }
        JSONObject dex = userData.getJSONObject("dexNav");
        JSONObject dexChars = dex == null ? null : dex.getJSONObject("character");
        if (dexChars != null) {
            JSONObject modDex = new JSONObject(true);
            for (String k : dexChars.keySet()) {
                if (!before.containsKey("dexNav." + k)) {
                    modDex.put(k, dexChars.getJSONObject(k));
                }
            }
            if (!modDex.isEmpty()) {
                JSONObject d = new JSONObject(true);
                d.put("character", modDex);
                modified.put("dexNav", d);
            }
        }
    }

    /** user.tshop.<shopKey> = {coin, info:[], progressInfo:{}}（官服格式） */
    private static JSONObject templateShopRecords(JSONObject userData, String shopKey) {
        JSONObject tshop = userData.getJSONObject("tshop");
        if (tshop == null) {
            tshop = new JSONObject(true);
            userData.put("tshop", tshop);
        }
        JSONObject node = tshop.getJSONObject(shopKey);
        if (node == null) {
            node = new JSONObject(true);
            node.put("coin", 0);
            node.put("info", new JSONArray());
            node.put("progressInfo", new JSONObject(true));
            tshop.put(shopKey, node);
        }
        if (node.getJSONArray("info") == null) {
            node.put("info", new JSONArray());
        }
        if (node.getJSONObject("progressInfo") == null) {
            node.put("progressInfo", new JSONObject(true));
        }
        return node;
    }

    /** 前后快照的差异键（值不同才回） */
    private static JSONObject diffChanged(JSONObject before, JSONObject after) {
        JSONObject out = new JSONObject(true);
        if (after == null) {
            return out;
        }
        for (String k : after.keySet()) {
            Object a = after.get(k);
            Object b = before == null ? null : before.get(k);
            if (b == null || !String.valueOf(a).equals(String.valueOf(b))) {
                out.put(k, a);
            }
        }
        return out;
    }

    private static JSONObject badRequest(HttpServletResponse response, String info) {
        response.setStatus(400);
        JSONObject r = new JSONObject(true);
        r.put("code", 5847);
        r.put("msg", "invalid parameter");
        r.put("info", info);
        r.put("message", "server error");
        return r;
    }

    @PostMapping({"/buyEPGSGood", "/buyRepGood", "/buyREPGood"})
    public JSONObject buyVoucherGood(@RequestHeader(value = "secret", required = false) String secret,
            @RequestBody JSONObject body, HttpServletResponse response, HttpServletRequest request) {
        if (!ArknightsApplication.enableServer) return badRequest(response, "server is closed");
        List<Account> accounts = userDao.queryAccountBySecret(secret);
        if (accounts.size() != 1 || accounts.get(0).getBan() == 1L) {
            response.setStatus(403);
            return null;
        }
        Account account = accounts.get(0);
        boolean epgs = request.getRequestURI().contains("/buyEPGSGood");
        JSONObject catalog = epgs ? ArknightsApplication.EPGSGoodList : ArknightsApplication.RepGoodList;
        JSONObject user = JSONObject.parseObject(account.getUser());
        JSONObject result;
        try {
            result = exchangeVoucher(user, catalog, epgs ? "EPGS" : "REP", body.getString("goodId"),
                    body.containsKey("count") ? Integer.parseInt(body.getString("count")) : 1);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return badRequest(response, "invalid purchase or insufficient balance");
        }
        com.hypergryph.arknights.core.function.MissionHelper.addProgress(user, "BuyShopItem", 1);
        if (userDao.setUserData(account.getUid(), user) != 1) return badRequest(response, "save failed");
        return result;
    }

    static JSONObject exchangeVoucher(JSONObject user, JSONObject catalog, String category, String id, int count) {
        if (count <= 0 || id == null || catalog == null) throw new IllegalArgumentException();
        JSONArray list = catalog.getJSONArray("goodList");
        JSONObject good = null;
        for (int i = 0; list != null && i < list.size(); i++) {
            if (id.equals(list.getJSONObject(i).getString("goodId"))) {
                good = list.getJSONObject(i);
                break;
            }
        }
        String[] path = {category};
        if (good == null || boughtCount(user, path, id) > Integer.MAX_VALUE - count
                || checkAvailCount(good, user, path, id, count) != null) throw new IllegalArgumentException();
        String coin = category + "_COIN";
        JSONObject inventory = user.getJSONObject("inventory");
        int cost = Math.multiplyExact(good.getIntValue("price"), count);
        if (cost <= 0 || inventory == null || cost > inventory.getIntValue(coin)) throw new IllegalArgumentException();
        JSONObject item = good.getJSONObject("item");
        int quantity = Math.multiplyExact(item.getIntValue("count"), count);
        String key = switch (item.getString("type")) {
            case "GOLD" -> "gold";
            case "DIAMOND_SHD" -> "diamondShard";
            case "MATERIAL", "CARD_EXP" -> item.getString("id");
            default -> throw new IllegalArgumentException();
        };
        if (quantity < 1 || key == null || key.equals(coin)) throw new IllegalArgumentException();
        boolean status = key.equals("gold") || key.equals("diamondShard");
        JSONObject target = status ? user.getJSONObject("status") : inventory;
        int total = Math.addExact(target.getIntValue(key), quantity);
        target.put(key, total);
        inventory.put(coin, inventory.getIntValue(coin) - cost);

        JSONObject modified = new JSONObject(true);
        JSONObject inv = new JSONObject(true);
        inv.put(coin, inventory.get(coin));
        modified.put("inventory", inv);
        if (status) modified.put("status", new JSONObject(true));
        modified.getJSONObject(status ? "status" : "inventory").put(key, total);
        if (user.getJSONObject("shop") == null) user.put("shop", new JSONObject(true));
        recordPurchase(modified, user, path, id, count, null, 0);
        JSONObject delta = new JSONObject(true);
        delta.put("modified", modified);
        delta.put("deleted", new JSONObject(true));
        JSONObject grant = new JSONObject(true);
        grant.putAll(item);
        grant.put("count", quantity);
        JSONArray items = new JSONArray();
        items.add(grant);
        JSONObject result = new JSONObject(true);
        result.put("items", items);
        result.put("playerDataDelta", delta);
        result.put("result", 0);
        return result;
    }

    @PostMapping({"/buySocialGood"})
    public JSONObject buySocialGood(@RequestHeader(value = "secret", required = false) String secret,
                                    @RequestBody JSONObject JsonBody,
                                    HttpServletResponse response,
                                    HttpServletRequest request) {
        if (!ArknightsApplication.enableServer) {
            response.setStatus(400);
            JSONObject closed = new JSONObject(true);
            closed.put("statusCode", 400);
            closed.put("error", "Bad Request");
            closed.put("message", "server is close");
            return closed;
        }

        String goodId = JsonBody.getString("goodId");
        int count = Math.max(1, JsonBody.getIntValue("count"));

        List<Account> Accounts = userDao.queryAccountBySecret(secret);
        if (Accounts.size() != 1) {
            JSONObject result = new JSONObject(true);
            result.put("result", 2);
            result.put("error", "无法查询到此账户");
            return result;
        }
        Account account = (Account) Accounts.get(0);
        if (account.getBan() == 1L) {
            response.setStatus(403);
            JSONObject banned = new JSONObject(true);
            banned.put("statusCode", 403);
            banned.put("error", "Bad Request");
            banned.put("message", "account banned");
            return banned;
        }

        JSONObject good = null;
        {
            JSONObject u0 = JSONObject.parseObject(account.getUser());
            good = findSocialGood(u0, String.valueOf(account.getUid()), goodId);
        }
        if (good == null) {
            return badRequest(response, "good not found: " + goodId);
        }
        JSONObject itemDef = good.getJSONObject("item");
        if (itemDef == null) {
            return badRequest(response, "good has no item: " + goodId);
        }

        int price = good.getIntValue("price") * count;
        JSONObject userData = JSONObject.parseObject(account.getUser());
        JSONObject status = userData.getJSONObject("status");
        int balance = status.getIntValue("socialPoint");
        if (balance < price) {
            return badRequest(response, "not enough socialPoint: need " + price + ", have " + balance);
        }

        // 干员商品：受 charPurchase 剩余次数限制
        String charId = "CHAR".equals(itemDef.getString("type")) ? itemDef.getString("id") : null;
        if (charId != null) {
            JSONObject shopNode = userData.getJSONObject("shop");
            JSONObject socialShop = shopNode == null ? null : shopNode.getJSONObject("SOCIAL");
            JSONObject charPurchase = socialShop == null ? null : socialShop.getJSONObject("charPurchase");
            int left = charPurchase != null && charPurchase.get(charId) != null
                    ? charPurchase.getIntValue(charId)
                    : 1;
            if (left < count) {
                return badRequest(response, "char sold out: " + charId + " left=" + left);
            }
        }

        JSONObject statusSnap = JSONObject.parseObject(status.toJSONString());
        JSONObject modified = new JSONObject(true);
        status.put("socialPoint", balance - price);
        JSONObject statusDelta = new JSONObject(true);
        statusDelta.put("socialPoint", balance - price);
        modified.put("status", statusDelta);

        JSONObject grant = new JSONObject(true);
        grant.put("id", itemDef.getString("id"));
        grant.put("type", itemDef.getString("type"));
        grant.put("count", itemDef.getIntValue("count") * count);

        JSONArray items = new JSONArray();
        java.util.Map<String, String> before = snapshotUserNodes(userData);
        userData = handleUserDataChange(grant, userData, account.getUid(), 0, items);
        mergeNodeDiff(modified, userData, before);
        if (items.isEmpty()) {
            items.add(grant);
        }

        // shop.SOCIAL.info 记账（已买过的 good 累加数量）
        JSONObject shopNode = userData.getJSONObject("shop");
        if (shopNode == null) {
            shopNode = new JSONObject(true);
            userData.put("shop", shopNode);
        }
        JSONObject socialShop = shopNode.getJSONObject("SOCIAL");
        if (socialShop == null) {
            socialShop = new JSONObject(true);
            shopNode.put("SOCIAL", socialShop);
        }
        // 换天就先清上一天的货架记录（costSocialPoint 是累计值，不动）
        String todayShopId = "SOCIAL" + java.time.ZonedDateTime.now(java.time.ZoneId.of("Asia/Shanghai"))
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"));
        JSONArray info = socialShop.getJSONArray("info");
        if (info == null || !todayShopId.equals(socialShop.getString("curShopId"))) {
            info = new JSONArray();
            socialShop.put("info", info);
            socialShop.put("curShopId", todayShopId);
        }
        boolean merged = false;
        for (int i = 0; i < info.size(); i++) {
            JSONObject e = info.getJSONObject(i);
            if (goodId.equals(e.getString("id"))) {
                e.put("count", e.getIntValue("count") + count);
                merged = true;
                break;
            }
        }
        if (!merged) {
            JSONObject e = new JSONObject(true);
            e.put("id", goodId);
            e.put("count", count);
            info.add(e);
        }
        // 累计消费信用点（跨天不清，决定信用等级与干员解锁）
        socialShop.put("costSocialPoint", socialShop.getIntValue("costSocialPoint") + price);

        // 干员商品扣 charPurchase
        if (charId != null) {
            JSONObject charPurchase = socialShop.getJSONObject("charPurchase");
            if (charPurchase == null) {
                charPurchase = new JSONObject(true);
                socialShop.put("charPurchase", charPurchase);
            }
            int left = charPurchase.get(charId) != null ? charPurchase.getIntValue(charId) : 1;
            charPurchase.put(charId, Math.max(0, left - count));
        }

        com.hypergryph.arknights.core.function.MissionHelper.refreshGuideV3(userData);
        userDao.setUserData(account.getUid(), userData);

        JSONObject socialShopDelta = new JSONObject(true);
        socialShopDelta.put("info", info);
        socialShopDelta.put("costSocialPoint", socialShop.getIntValue("costSocialPoint"));
        socialShopDelta.put("curShopId", socialShop.getString("curShopId"));
        if (charId != null) {
            socialShopDelta.put("charPurchase", socialShop.getJSONObject("charPurchase"));
        }
        JSONObject shopDelta = new JSONObject(true);
        shopDelta.put("SOCIAL", socialShopDelta);
        modified.put("shop", shopDelta);

        modified.remove("troop");
        modified.remove("dexNav");
        JSONObject slimStatus = diffChanged(statusSnap, userData.getJSONObject("status"));
        if (slimStatus.isEmpty()) {
            modified.remove("status");
        } else {
            modified.put("status", slimStatus);
        }

        JSONObject playerDataDelta = new JSONObject(true);
        playerDataDelta.put("modified", modified);
        playerDataDelta.put("deleted", new JSONObject(true));

        JSONObject result = new JSONObject(true);
        result.put("items", items);
        result.put("playerDataDelta", playerDataDelta);
        ArknightsApplication.LOGGER.info("[shop] uid={} 信用商店买 {} x{} 花费 {}，余额 {}",
                account.getUid(), goodId, count, price, balance - price);
        return result;
    }

    private static JSONObject loadShopFile(String name) {
        String path = System.getProperty("user.dir") + "/data/shop/" + name + ".json";
        try {
            String content = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)),
                    java.nio.charset.StandardCharsets.UTF_8);
            return JSONObject.parseObject(content);
        } catch (Exception e) {
            ArknightsApplication.LOGGER.error("[shop] 读取 {} 失败: {}", path, e.toString());
            return null;
        }
    }

    private static JSONObject serveShopList(String file, String path, String secret,
                                            HttpServletRequest request) {
        ArknightsApplication.LOGGER.info("[" + "/" + ArknightsApplication.getIpAddr(request) + "] /shop/" + path);
        JSONObject data = loadShopFile(file);
        // Lists carry the original limit. getGoodPurchaseState reports the remaining quantity.
        JSONObject result = new JSONObject(true);
        if (data == null) {
            JSONObject delta = new JSONObject(true);
            delta.put("modified", new JSONObject(true));
            delta.put("deleted", new JSONObject(true));
            result.put("playerDataDelta", delta);
            return result;
        }
        for (String key : data.keySet()) {
            if ("playerDataDelta".equals(key)) {
                continue;
            }
            result.put(key, data.get(key));
        }
        JSONObject delta = new JSONObject(true);
        delta.put("modified", new JSONObject(true));
        delta.put("deleted", new JSONObject(true));
        result.put("playerDataDelta", delta);
        return result;
    }

    @PostMapping(value = {"/getCashGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getCashGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                      @RequestBody JSONObject jsonBody, HttpServletRequest request, HttpServletResponse response) {
        return serveShopList("CashGoodList", "getCashGoodList", secret, request);
    }

    @PostMapping(value = {"/getLowGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getLowGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                     @RequestBody JSONObject jsonBody, HttpServletRequest request, HttpServletResponse response) {
        return serveShopList("LowGoodList", "getLowGoodList", secret, request);
    }

    @PostMapping(value = {"/getHighGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getHighGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                      @RequestBody JSONObject jsonBody, HttpServletRequest request, HttpServletResponse response) {
        return serveShopList("HighGoodList", "getHighGoodList", secret, request);
    }

    @PostMapping(value = {"/getExtraGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getExtraGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                       @RequestBody JSONObject jsonBody, HttpServletRequest request, HttpServletResponse response) {
        return serveShopList("ExtraGoodList", "getExtraGoodList", secret, request);
    }

    @PostMapping(value = {"/getSocialGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getSocialGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                        @RequestBody JSONObject jsonBody, HttpServletRequest request, HttpServletResponse response) {
        return serveShopList("SocialGoodList", "getSocialGoodList", secret, request);
    }

    @PostMapping(value = {"/getClassicGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getClassicGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                         @RequestBody JSONObject jsonBody, HttpServletRequest request, HttpServletResponse response) {
        return serveShopList("ClassicGoodList", "getClassicGoodList", secret, request);
    }

    @PostMapping(value = {"/getLMTGSGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getLMTGSGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                       @RequestBody JSONObject jsonBody, HttpServletRequest request, HttpServletResponse response) {
        return serveShopList("LMTGSGoodList", "getLMTGSGoodList", secret, request);
    }

    @PostMapping(value = {"/getEPGSGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getEPGSGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                      @RequestBody JSONObject jsonBody, HttpServletRequest request, HttpServletResponse response) {
        return serveShopList("EPGSGoodList", "getEPGSGoodList", secret, request);
    }

    @PostMapping(value = {"/getRepGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getRepGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                     @RequestBody JSONObject jsonBody, HttpServletRequest request, HttpServletResponse response) {
        return serveShopList("RepGoodList", "getRepGoodList", secret, request);
    }

    @PostMapping(value = {"/getGPGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getGPGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                    @RequestBody JSONObject jsonBody, HttpServletRequest request, HttpServletResponse response) {
        return serveShopList("GPGoodList", "getGPGoodList", secret, request);
    }

    private static final java.util.Map<String, String> PURCHASE_CAT_FILE = new java.util.HashMap<>();

    static {
        PURCHASE_CAT_FILE.put("REP", "RepGoodList.json");
        PURCHASE_CAT_FILE.put("EPGS", "EPGSGoodList.json");
        PURCHASE_CAT_FILE.put("LS", "LowGoodList.json");
        PURCHASE_CAT_FILE.put("HS", "HighGoodList.json");
        PURCHASE_CAT_FILE.put("ES", "ExtraGoodList.json");
        PURCHASE_CAT_FILE.put("CASH", "CashGoodList.json");
        PURCHASE_CAT_FILE.put("CLASSIC", "ClassicGoodList.json");
        PURCHASE_CAT_FILE.put("GP", "GPGoodList.json");
    }

    private static final java.util.Map<String, java.util.Map<String, Integer>> GOOD_LIMIT_CACHE = new java.util.HashMap<>();

    private static synchronized java.util.Map<String, Integer> goodLimits(String cat) {
        if (GOOD_LIMIT_CACHE.containsKey(cat)) {
            return GOOD_LIMIT_CACHE.get(cat);
        }
        java.util.Map<String, Integer> limits = new java.util.HashMap<>();
        String file = PURCHASE_CAT_FILE.get(cat);
        if (file != null) {
            String path = System.getProperty("user.dir") + "/data/shop/" + file;
            try {
                String content = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)),
                        java.nio.charset.StandardCharsets.UTF_8);
                collectGoodLimits(com.alibaba.fastjson.JSON.parse(content), limits);
            } catch (Exception e) {
                ArknightsApplication.LOGGER.warn("[shop] 读取 {} 失败: {}", file, e.toString());
            }
        }
        GOOD_LIMIT_CACHE.put(cat, limits);
        return limits;
    }

    private static void collectGoodLimits(Object node, java.util.Map<String, Integer> out) {
        if (node == null) {
            return;
        }
        if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.size(); i++) {
                collectGoodLimits(arr.get(i), out);
            }
            return;
        }
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            String goodId = obj.getString("goodId");
            if (goodId != null && obj.containsKey("availCount")) {
                out.put(goodId, obj.getIntValue("availCount"));
            }
            for (String k : obj.keySet()) {
                Object v = obj.get(k);
                if (v instanceof JSONObject || v instanceof JSONArray) {
                    collectGoodLimits(v, out);
                }
            }
        }
    }

    /** 玩家在 store 节点里某个类目已买次数（含 GP 的子分组），摊平成 goodId → count */
    private static void collectBought(Object node, java.util.Map<String, Integer> out) {
        if (node == null) {
            return;
        }
        if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.size(); i++) {
                Object o = arr.get(i);
                if (o instanceof JSONObject && ((JSONObject) o).getString("id") != null) {
                    out.merge(((JSONObject) o).getString("id"), ((JSONObject) o).getIntValue("count"), Integer::sum);
                } else {
                    collectBought(o, out);
                }
            }
            return;
        }
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            for (String k : obj.keySet()) {
                Object v = obj.get(k);
                if (v instanceof JSONObject || v instanceof JSONArray) {
                    collectBought(v, out);
                }
            }
        }
    }

    @PostMapping(value = {"/getGoodPurchaseState"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getGoodPurchaseState(@RequestHeader(value = "secret", required = false) String secret,
                                           @RequestBody(required = false) JSONObject jsonBody,
                                           HttpServletRequest request, HttpServletResponse response) {
        String clientIp = ArknightsApplication.getIpAddr(request);
        ArknightsApplication.LOGGER.info("[/" + clientIp + "] /shop/getGoodPurchaseState");

        JSONObject result = new JSONObject(true);
        List<Account> accounts = userDao.queryAccountBySecret(secret);
        if (accounts.size() != 1) {
            response.setStatus(401);
            result.put("result", new JSONObject(true));
            result.put("error", "账户验证失败");
            return result;
        }
        JSONObject userData = JSONObject.parseObject(accounts.get(0).getUser());
        JSONObject shopNode = userData.getJSONObject("shop");
        JSONObject goodIdMap = jsonBody == null ? null : jsonBody.getJSONObject("goodIdMap");

        JSONObject state = new JSONObject(true);   // 扁平：goodId → 剩余次数
        if (goodIdMap != null && shopNode != null) {
            for (String cat : goodIdMap.keySet()) {
                JSONArray wanted = goodIdMap.getJSONArray(cat);
                if (wanted == null || wanted.isEmpty()) {
                    continue;
                }
                if (!PURCHASE_CAT_FILE.containsKey(cat)) {
                    // SOCIAL 不在本接口返回；未知类目直接忽略（官方会 400，这里宽松处理）
                    continue;
                }
                java.util.Map<String, Integer> limits = goodLimits(cat);
                java.util.Map<String, Integer> bought = new java.util.HashMap<>();
                collectBought(shopNode.getJSONObject(cat), bought);
                for (int i = 0; i < wanted.size(); i++) {
                    String goodId = wanted.getString(i);
                    Integer limit = limits.get(goodId);
                    if (limit == null) {
                        continue;                     // 商品表里没有
                    }
                    if (limit < 0) {
                        state.put(goodId, -1);        // 不限购：官方原样返回 -1
                    } else {
                        int remaining = limit - bought.getOrDefault(goodId, 0);
                        if (remaining > 0) {          // 剩余 <= 0（含买超）不返回
                            state.put(goodId, remaining);
                        }
                    }
                }
            }
        }

        JSONObject playerDataDelta = new JSONObject(true);
        playerDataDelta.put("modified", new JSONObject(true));
        playerDataDelta.put("deleted", new JSONObject(true));
        result.put("result", state);
        result.put("playerDataDelta", playerDataDelta);
        return result;
    }

    private static JSONObject FURNI_GOOD_TABLE;

    private static synchronized JSONObject furniGoodTable() {
        if (FURNI_GOOD_TABLE != null) {
            return FURNI_GOOD_TABLE;
        }
        String path = System.getProperty("user.dir") + "/data/shop/FurniGoodList.json";
        try {
            String content = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)),
                    java.nio.charset.StandardCharsets.UTF_8);
            FURNI_GOOD_TABLE = JSONObject.parseObject(content);
            ArknightsApplication.LOGGER.info("[furni] 家具商店加载完成: goods={} groups={}",
                    FURNI_GOOD_TABLE.getJSONArray("goods").size(), FURNI_GOOD_TABLE.getJSONArray("groups").size());
        } catch (Exception e) {
            ArknightsApplication.LOGGER.error("[furni] 读取 {} 失败: {}", path, e.toString());
            FURNI_GOOD_TABLE = new JSONObject(true);
        }
        return FURNI_GOOD_TABLE;
    }

    private static JSONObject findFurniGood(String goodId) {
        JSONArray goods = furniGoodTable().getJSONArray("goods");
        if (goods != null) {
            for (int i = 0; i < goods.size(); i++) {
                JSONObject g = goods.getJSONObject(i);
                if (goodId.equals(g.getString("goodId"))) {
                    return g;
                }
            }
        }
        JSONArray groups = furniGoodTable().getJSONArray("groups");
        if (groups != null) {
            for (int i = 0; i < groups.size(); i++) {
                JSONArray list = groups.getJSONObject(i).getJSONArray("goodList");
                if (list == null) {
                    continue;
                }
                for (int k = 0; k < list.size(); k++) {
                    String id = list.getJSONObject(k).getString("goodId");
                    if (goodId.equals(id)) {
                        JSONObject hit = new JSONObject(true);
                        hit.put("goodId", id);
                        // 套组内单件价格表里没有，用 0 兜底（官方也只允许整包买）
                        hit.put("furniId", null);
                        return hit;
                    }
                }
            }
        }
        return null;
    }

    @PostMapping(value = {"/getFurniGoodList"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject getFurniGoodList(@RequestHeader(value = "secret", required = false) String secret,
                                       @RequestBody JSONObject jsonBody,
                                       HttpServletRequest request, HttpServletResponse response) {
        ArknightsApplication.LOGGER.info("[" + "/" + ArknightsApplication.getIpAddr(request) + "] /shop/getFurniGoodList");
        JSONObject table = furniGoodTable();
        JSONObject result = new JSONObject(true);
        result.put("goods", table.getJSONArray("goods") == null ? new JSONArray() : table.getJSONArray("goods"));
        result.put("groups", table.getJSONArray("groups") == null ? new JSONArray() : table.getJSONArray("groups"));
        JSONObject delta = new JSONObject(true);
        delta.put("modified", new JSONObject(true));
        delta.put("deleted", new JSONObject(true));
        result.put("playerDataDelta", delta);
        return result;
    }

    /** 家具入库：building.furniture.count += n、solution.furnitureTs[id] = now */
    private static JSONObject addFurniToSave(JSONObject userData, String furniId, int count, long now) {
        JSONObject building = userData.getJSONObject("building");
        JSONObject furni = building.getJSONObject("furniture");
        if (furni == null) {
            furni = new JSONObject(true);
            building.put("furniture", furni);
        }
        JSONObject entry = furni.getJSONObject(furniId);
        if (entry == null) {
            entry = new JSONObject(true);
            entry.put("count", 0);
            entry.put("inUse", 0);
        }
        entry.put("count", entry.getIntValue("count") + count);
        furni.put(furniId, entry);

        JSONObject solution = building.getJSONObject("solution");
        if (solution == null) {
            solution = new JSONObject(true);
            building.put("solution", solution);
        }
        JSONObject ts = solution.getJSONObject("furnitureTs");
        if (ts == null) {
            ts = new JSONObject(true);
            solution.put("furnitureTs", ts);
        }
        ts.put(furniId, now);

        JSONObject entryOut = new JSONObject(true);
        entryOut.put("count", entry.getIntValue("count"));
        entryOut.put("inUse", entry.getIntValue("inUse"));
        return entryOut;
    }

    private static int bumpFurniShopCount(JSONObject userData, String goodId, int add) {
        JSONObject shop = userData.getJSONObject("shop");
        if (shop == null) {
            shop = new JSONObject(true);
            userData.put("shop", shop);
        }
        JSONObject furniShop = shop.getJSONObject("FURNI");
        if (furniShop == null) {
            furniShop = new JSONObject(true);
            shop.put("FURNI", furniShop);
        }
        JSONArray info = furniShop.getJSONArray("info");
        if (info == null) {
            info = new JSONArray();
            furniShop.put("info", info);
        }
        for (int i = 0; i < info.size(); i++) {
            JSONObject it = info.getJSONObject(i);
            if (goodId.equals(it.getString("id"))) {
                it.put("count", it.getIntValue("count") + add);
                return it.getIntValue("count");
            }
        }
        JSONObject fresh = new JSONObject(true);
        fresh.put("id", goodId);
        fresh.put("count", add);
        info.add(fresh);
        return add;
    }

    @PostMapping(value = {"/buyFurniGood"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject buyFurniGood(@RequestHeader(value = "secret", required = false) String secret,
                                   @RequestBody JSONObject jsonBody,
                                   HttpServletRequest request, HttpServletResponse response) {
        String goodId = jsonBody.getString("goodId");
        int buyCount = Math.max(1, jsonBody.getIntValue("buyCount"));
        String costType = jsonBody.getString("costType");
        ArknightsApplication.LOGGER.info("[" + "/" + ArknightsApplication.getIpAddr(request)
                + "] /shop/buyFurniGood goodId=" + goodId + " x" + buyCount + " costType=" + costType);

        JSONObject result = new JSONObject(true);
        if (!ArknightsApplication.enableServer) {
            response.setStatus(400);
            result.put("result", 400);
            return result;
        }
        List<Account> accounts = userDao.queryAccountBySecret(secret);
        if (accounts.size() != 1) {
            response.setStatus(401);
            result.put("result", 2);
            return result;
        }
        Account account = accounts.get(0);
        JSONObject userData = JSONObject.parseObject(account.getUser());

        JSONObject good = findFurniGood(goodId);
        if (good == null || good.getString("furniId") == null) {
            result.put("result", 1);
            result.put("error", "未知家具商品: " + goodId);
            return result;
        }
        String furniId = good.getString("furniId");
        int priceCoin = good.getIntValue("priceCoin");
        int priceDia = good.getIntValue("priceDia");

        JSONObject inventory = userData.getJSONObject("inventory");
        JSONObject status = userData.getJSONObject("status");
        JSONObject modified = new JSONObject(true);

        boolean payDia = priceDia > 0 && !"COIN_FURN".equals(costType);
        if (payDia) {
            int cost = priceDia * buyCount;
            int have = status.getIntValue("androidDiamond");
            if (have < cost) {
                result.put("result", 1);
                result.put("error", "至纯源石不足: 需要 " + cost + "，只有 " + have);
                return result;
            }
            JSONObject sd = new JSONObject(true);
            sd.put("androidDiamond", have - cost);
            status.put("androidDiamond", have - cost);
            modified.put("status", sd);
        } else {
            int cost = priceCoin * buyCount;
            int have = inventory.getIntValue("3401");
            if (have < cost) {
                result.put("result", 1);
                result.put("error", "家具零件不足: 需要 " + cost + "，只有 " + have);
                return result;
            }
            JSONObject inv = new JSONObject(true);
            inv.put("3401", have - cost);
            inventory.put("3401", have - cost);
            modified.put("inventory", inv);
        }

        JSONObject entryOut = addFurniToSave(userData, furniId, buyCount, ArknightsApplication.getTimestamp());
        int newShopCount = bumpFurniShopCount(userData, goodId, buyCount);

        JSONObject buildingDelta = new JSONObject(true);
        JSONObject furniDelta = new JSONObject(true);
        furniDelta.put(furniId, entryOut);
        buildingDelta.put("furniture", furniDelta);
        JSONObject solutionDelta = new JSONObject(true);
        JSONObject tsDelta = new JSONObject(true);
        tsDelta.put(furniId, ArknightsApplication.getTimestamp());
        solutionDelta.put("furnitureTs", tsDelta);
        buildingDelta.put("solution", solutionDelta);
        modified.put("building", buildingDelta);

        JSONObject shopDelta = new JSONObject(true);
        JSONObject furniShopDelta = new JSONObject(true);
        JSONArray infoDelta = new JSONArray();
        JSONObject infoItem = new JSONObject(true);
        infoItem.put("id", goodId);
        infoItem.put("count", newShopCount);
        infoDelta.add(infoItem);
        furniShopDelta.put("info", infoDelta);
        shopDelta.put("FURNI", furniShopDelta);
        modified.put("shop", shopDelta);

        JSONObject carouselDelta = new JSONObject(true);
        JSONObject furniCarousel = new JSONObject(true);
        JSONObject goodsMark = new JSONObject(true);
        goodsMark.put(goodId, 1);
        furniCarousel.put("goods", goodsMark);
        carouselDelta.put("furnitureShop", furniCarousel);
        modified.put("carousel", carouselDelta);

        userData.put("carousel", mergeCarousel(userData.getJSONObject("carousel"), goodId, null));

        com.hypergryph.arknights.core.function.MissionHelper.refreshGuideV3(userData);
        userDao.setUserData(account.getUid(), userData);

        JSONArray items = new JSONArray();
        JSONObject item = new JSONObject(true);
        item.put("type", "FURN");
        item.put("id", furniId);
        item.put("count", buyCount);
        items.add(item);

        JSONObject delta = new JSONObject(true);
        delta.put("modified", modified);
        delta.put("deleted", new JSONObject(true));
        result.put("items", items);
        result.put("playerDataDelta", delta);
        ArknightsApplication.LOGGER.info("[shop] uid={} 买家具 {} x{} → {}", account.getUid(), goodId, buyCount, furniId);
        return result;
    }

    private static JSONObject mergeCarousel(JSONObject carousel, String goodId, String groupId) {
        JSONObject out = carousel == null ? new JSONObject(true) : carousel;
        JSONObject furniShop = out.getJSONObject("furnitureShop");
        if (furniShop == null) {
            furniShop = new JSONObject(true);
            out.put("furnitureShop", furniShop);
        }
        JSONObject goods = furniShop.getJSONObject("goods");
        if (goods == null) {
            goods = new JSONObject(true);
            furniShop.put("goods", goods);
        }
        if (goodId != null) {
            goods.put(goodId, 1);
        }
        if (groupId != null) {
            JSONObject groups = furniShop.getJSONObject("groups");
            if (groups == null) {
                groups = new JSONObject(true);
                furniShop.put("groups", groups);
            }
            groups.put(groupId, 1);
        }
        return out;
    }

    @PostMapping(value = {"/buyFurniGroup"}, produces = {"application/json;charset=UTF-8"})
    public JSONObject buyFurniGroup(@RequestHeader(value = "secret", required = false) String secret,
                                    @RequestBody JSONObject jsonBody,
                                    HttpServletRequest request, HttpServletResponse response) {
        String groupId = jsonBody.getString("groupId");
        JSONArray goodsReq = jsonBody.getJSONArray("goods");
        String costType = jsonBody.getString("costType");
        ArknightsApplication.LOGGER.info("[" + "/" + ArknightsApplication.getIpAddr(request)
                + "] /shop/buyFurniGroup groupId=" + groupId + " goods=" + goodsReq + " costType=" + costType);

        JSONObject result = new JSONObject(true);
        List<Account> accounts = userDao.queryAccountBySecret(secret);
        if (accounts.size() != 1) {
            response.setStatus(401);
            result.put("result", 2);
            return result;
        }
        if (goodsReq == null || goodsReq.isEmpty()) {
            result.put("result", 1);
            result.put("error", "goods 不能为空");
            return result;
        }
        Account account = accounts.get(0);
        JSONObject userData = JSONObject.parseObject(account.getUser());
        JSONObject status = userData.getJSONObject("status");

        int totalDia = 0;
        JSONArray items = new JSONArray();
        StringBuilder err = new StringBuilder();
        for (int i = 0; i < goodsReq.size(); i++) {
            JSONObject g = goodsReq.getJSONObject(i);
            String goodId = g.getString("id");
            int cnt = Math.max(1, g.getIntValue("count"));
            JSONObject def = findFurniGood(goodId);
            if (def == null || def.getString("furniId") == null) {
                err.append("未知商品 ").append(goodId).append("; ");
                continue;
            }
            totalDia += def.getIntValue("priceDia") * cnt;
            JSONObject item = new JSONObject(true);
            item.put("type", "FURN");
            item.put("id", def.getString("furniId"));
            item.put("count", cnt);
            items.add(item);
        }
        if (err.length() > 0) {
            result.put("result", 1);
            result.put("error", err.toString());
            return result;
        }

        JSONObject modified = new JSONObject(true);
        if (totalDia > 0) {
            int have = status.getIntValue("androidDiamond");
            if (have < totalDia) {
                result.put("result", 1);
                result.put("error", "至纯源石不足: 需要 " + totalDia + "，只有 " + have);
                return result;
            }
            status.put("androidDiamond", have - totalDia);
            JSONObject sd = new JSONObject(true);
            sd.put("androidDiamond", have - totalDia);
            modified.put("status", sd);
        }

        JSONObject furniDelta = new JSONObject(true);
        JSONObject tsDelta = new JSONObject(true);
        long now = ArknightsApplication.getTimestamp();
        JSONObject shopInfo = new JSONObject(true);
        for (int i = 0; i < goodsReq.size(); i++) {
            JSONObject g = goodsReq.getJSONObject(i);
            String goodId = g.getString("id");
            int cnt = Math.max(1, g.getIntValue("count"));
            JSONObject def = findFurniGood(goodId);
            String furniId = def.getString("furniId");
            furniDelta.put(furniId, addFurniToSave(userData, furniId, cnt, now));
            tsDelta.put(furniId, now);
            shopInfo.put(goodId, bumpFurniShopCount(userData, goodId, cnt));
        }

        JSONObject buildingDelta = new JSONObject(true);
        buildingDelta.put("furniture", furniDelta);
        JSONObject solutionDelta = new JSONObject(true);
        solutionDelta.put("furnitureTs", tsDelta);
        buildingDelta.put("solution", solutionDelta);
        modified.put("building", buildingDelta);

        JSONObject shopDelta = new JSONObject(true);
        JSONObject furniShopDelta = new JSONObject(true);
        JSONArray infoDelta = new JSONArray();
        for (Map.Entry<String, Object> e : shopInfo.entrySet()) {
            JSONObject it = new JSONObject(true);
            it.put("id", e.getKey());
            it.put("count", e.getValue());
            infoDelta.add(it);
        }
        furniShopDelta.put("info", infoDelta);
        shopDelta.put("FURNI", furniShopDelta);
        modified.put("shop", shopDelta);

        JSONObject carouselDelta = new JSONObject(true);
        JSONObject furniCarousel = new JSONObject(true);
        JSONObject groupsMark = new JSONObject(true);
        groupsMark.put(groupId, 1);
        furniCarousel.put("groups", groupsMark);
        carouselDelta.put("furnitureShop", furniCarousel);
        modified.put("carousel", carouselDelta);

        userData.put("carousel", mergeCarousel(userData.getJSONObject("carousel"), null, groupId));
        com.hypergryph.arknights.core.function.MissionHelper.refreshGuideV3(userData);
        userDao.setUserData(account.getUid(), userData);

        JSONObject delta = new JSONObject(true);
        delta.put("modified", modified);
        delta.put("deleted", new JSONObject(true));
        result.put("items", items);
        result.put("playerDataDelta", delta);
        ArknightsApplication.LOGGER.info("[shop] uid={} 买家具套组 {} → {} 件，花 {} 源石",
                account.getUid(), groupId, items.size(), totalDia);
        return result;
    }
}
