package com.hypergryph.arknights.gm;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.hypergryph.arknights.Admin;
import com.hypergryph.arknights.ArknightsApplication;
import com.hypergryph.arknights.core.dao.userDao;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.concurrent.locks.ReentrantLock;

/** One local game server per database. All save writers share this boundary, including the console. */
public final class GrantService {
    static final ReentrantLock SAVES = new ReentrantLock(true);
    private static boolean initialized;
    private static final Set<Long> pending = new HashSet<>();
    private GrantService() {}

    static JdbcTemplate db() { return ArknightsApplication.jdbcTemplate; }

    // Called under SAVES. DDL must stay outside the actual grant transaction (implicit MySQL commit).
    static void init() {
        if (initialized) return;
        db().execute("""
            CREATE TABLE IF NOT EXISTS localak_grant (
              seq BIGINT AUTO_INCREMENT PRIMARY KEY, request_id CHAR(36) NOT NULL UNIQUE,
              uid INT NOT NULL, item_id VARCHAR(100) NOT NULL, kind VARCHAR(60) NOT NULL,
              amount INT NOT NULL, paths TEXT NOT NULL, items TEXT NOT NULL,
              created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, sent_at TIMESTAMP NULL,
              INDEX delivery(uid, sent_at, seq)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
            """);
        pending.addAll(db().queryForList("SELECT DISTINCT uid FROM localak_grant WHERE sent_at IS NULL", Long.class));
        initialized = true;
    }

    static boolean hasPending() {
        init();
        return !pending.isEmpty();
    }

    static boolean hasPending(long uid) { return pending.contains(uid); }

    static void delivered(long uid, long through) {
        db().update("UPDATE localak_grant SET sent_at=CURRENT_TIMESTAMP WHERE uid=? AND seq<=? AND sent_at IS NULL", uid, through);
        if (db().queryForList("SELECT seq FROM localak_grant WHERE uid=? AND sent_at IS NULL LIMIT 1", Long.class, uid).isEmpty())
            pending.remove(uid);
    }

    public static JSONObject error(int code, String reason) {
        JSONObject result = new JSONObject();
        result.put("code", code);
        result.put("msg", reason);
        return result;
    }

    private static JSONObject receipt(String requestId, JSONArray items, boolean duplicate, boolean sent) {
        JSONObject result = new JSONObject();
        result.put("code", 200);
        result.put("requestId", requestId);
        result.put("duplicate", duplicate);
        result.put("sent", sent);
        result.put("items", items);
        return result;
    }

    public static JSONObject grant(long uid, String id, String type, int count, String requestId, boolean legacy) {
        return submit(uid, id, type, count, requestId, legacy, null);
    }

    static JSONObject grantBundle(long uid, String id, String requestId) {
        var bundle = BundleCatalog.find(id);
        if (bundle == null) return error(400, "未收录该礼包，请刷新商城");
        return submit(uid, id, "BUNDLE", 1, requestId, false, bundle);
    }

    private static JSONObject submit(long uid, String id, String type, int count, String requestId,
                                     boolean legacy, BundleCatalog.Bundle bundle) {
        if (uid <= 0 || uid > Integer.MAX_VALUE || id == null || id.isBlank() || count <= 0)
            return error(400, "请检查 UID、物品和数量");
        if (requestId == null || !requestId.matches("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
            return error(400, "缺少有效的发放编号");
        SAVES.lock();
        try {
            init();
            var tx = new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db().getDataSource())));
            JSONObject result = tx.execute(status -> {
                var users = db().queryForList("SELECT `user` FROM account WHERE uid=? AND ban=0 FOR UPDATE", String.class, uid);
                if (users.size() != 1 || users.get(0) == null) return error(404, "没有找到该玩家的存档");
                var previous = db().queryForList("SELECT uid,item_id,kind,amount,items,sent_at FROM localak_grant WHERE request_id=?", requestId);
                if (!previous.isEmpty()) {
                    var row = previous.get(0);
                    if (((Number)row.get("uid")).longValue() != uid || !id.equals(row.get("item_id")) ||
                            (bundle != null) != "BUNDLE".equals(row.get("kind")) ||
                            (type != null && !type.equals(row.get("kind"))) || ((Number)row.get("amount")).intValue() != count)
                        return error(409, "同一发放编号不能更换目标、物品或数量");
                    return receipt(requestId, JSON.parseArray((String)row.get("items")), true, row.get("sent_at") != null);
                }
                JSONObject user = JSON.parseObject(users.get(0));
                if (user == null || user.getJSONObject("status") == null) return error(409, "存档尚未初始化，请先登录游戏");
                var reward = Rewards.lookup(id);
                Rewards.Change change;
                String kind;
                if (bundle != null) {
                    kind = "BUNDLE";
                    change = BundleCatalog.apply(user, bundle);
                } else if (reward != null) {
                    kind = reward.type();
                    if (type != null && !kind.equals(type)) return error(400, "物品类型与数据表不符");
                    change = Rewards.apply(user, reward, count);
                } else if (legacy && type != null) {
                    kind = type;
                    change = legacyChange(user, id, type, count);
                } else return error(400, "此物品暂不支持在线发放");
                persist(uid, user, requestId, id, kind, count, change);
                return receipt(requestId, change.items(), false, false);
            });
            if (result.getIntValue("code") == 200 && !result.getBooleanValue("sent")) pending.add(uid);
            return result;
        } catch (IllegalArgumentException invalid) {
            return error(400, invalid.getMessage());
        } catch (RuntimeException ex) {
            ArknightsApplication.LOGGER.error("[GM] 发放异常，编号 {}，类型 {}", requestId, ex.getClass().getSimpleName());
            return error(500, "请检查数据库和存档格式，使用原编号重试");
        } finally {
            SAVES.unlock();
        }
    }

    private static void persist(long uid, JSONObject user, String requestId, String id, String kind,
                                int count, Rewards.Change change) {
        if (userDao.setUserData(uid, user) != 1) throw new IllegalStateException("存档写入失败");
        db().update("INSERT INTO localak_grant(request_id,uid,item_id,kind,amount,paths,items) VALUES(?,?,?,?,?,?,?)",
                requestId, uid, id, kind, count, JSON.toJSONString(change.paths()), change.items().toJSONString());
    }

    static JSONObject operators(long uid, JSONObject edit) {
        if (ArknightsApplication.favorTable == null || ArknightsApplication.charEquip == null)
            return error(409, "服务端正在载入养成数据，请稍后刷新");
        if (uid <= 0 || uid > Integer.MAX_VALUE) return error(400, "账号编号无效");
        SAVES.lock();
        try {
            init();
            var tx = new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db().getDataSource())));
            JSONObject response = tx.execute(status -> {
                var users = db().queryForList("SELECT `user` FROM account WHERE uid=? AND ban=0 FOR UPDATE", String.class, uid);
                if (users.size() != 1 || users.get(0) == null) return error(404, "没有找到该玩家的存档");
                JSONObject user = JSON.parseObject(users.get(0));
                if (edit == null) return OperatorEditor.roster(user);
                String id = edit.getString("instId");
                var change = OperatorEditor.apply(user, edit);
                if (change.paths().isEmpty()) return error(409, "没有需要保存的改动");
                String requestId = UUID.randomUUID().toString();
                persist(uid, user, requestId, id, "OPERATOR_EDIT", 1, change);
                return receipt(requestId, change.items(), false, false);
            });
            if (edit != null && response.getIntValue("code") == 200) pending.add(uid);
            return response;
        } catch (IllegalArgumentException invalid) {
            return error(400, invalid.getMessage());
        } catch (RuntimeException ex) {
            ArknightsApplication.LOGGER.error("[GM] 干员数据处理失败，类型 {}", ex.getClass().getSimpleName());
            return error(500, "请检查存档与数据表，刷新后核对");
        } finally {
            SAVES.unlock();
        }
    }

    // Keep old admin-only types out of the launcher's curated catalog.
    private static Rewards.Change legacyChange(JSONObject user, String id, String type, int count) {
        JSONObject item = ArknightsApplication.itemTable.getJSONObject(id);
        boolean skin = "CHAR_SKIN".equals(type) && ArknightsApplication.skinTable.containsKey(id);
        if (count > 10000 || (!skin && (item == null || !type.equals(item.getString("itemType")))))
            throw new IllegalArgumentException("请检查物品编号、类型及数量");
        Set<String> paths = new LinkedHashSet<>();
        switch (type) {
            case "CHAR_SKIN" -> { paths.add("skin.characterSkins"); paths.add("skin.skinTs"); }
            case "AP_ITEM" -> paths.add("status.ap");
            case "AP_SUPPLY", "RENAMING_CARD", "TKT_GACHA_PRSV" -> paths.add("inventory." + id);
            case "MCARD_VOUCHER" -> {
                if (count != 1) throw new IllegalArgumentException("月卡每次仅可发放一张");
                paths.addAll(List.of("status", "inventory", "consumable"));
            }
            default -> {
                if (!type.contains("VOUCHER")) throw new IllegalArgumentException("不支持此物品类型");
                paths.add("consumable." + id);
            }
        }
        var items = new JSONArray();
        Admin.GM_GiveItem(user, id, type, count, items);
        return new Rewards.Change(items, paths);
    }
}
