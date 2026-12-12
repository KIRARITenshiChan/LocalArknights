# GM 物品核对记录

核对日期为 2026-12-12。以本机开发构建的 GM 目录为准，逐个比对 `data/excel/item_table.json` 的物品 ID。

共核对 1,603 个物品。目录包含 805 个物品，另有 441 名可获得的干员。资源 25 项、材料 344 项、信物 436 项。

## 本轮处理

| 资源 | 存档位置 | 用途 |
| --- | --- | --- |
| 采购凭证 | `inventory.4006` | 采购凭证区，限购记录在 `shop.ES.info` |
| 寻访参数模型 | `inventory.EPGS_COIN` | 参数模型兑换区，记录在 `shop.EPGS.info` |
| 情报凭证 | `inventory.REP_COIN` | 情报凭证区，记录在 `shop.REP.info` |
| 家具零件 | `inventory.3401` | 从材料调整到资源 |
| 常态事务代理卡、预约干员随机4选1 | 各自的 `inventory` 项 | 按项目既有存储方式发放，未新增开券接口 |
| 事相结晶 | `retro.coin` | 此后发放写入专用字段，保留旧库存 |
| 合约赏金、晶体合约赏金 | `crisis.shop.coin`、`crisisV2.shop.coin` | 只补 GM 余额，未新增合约商店 |
| 无人机 | `building.status.labor.value` | 超出当前容量时整笔拒绝 |

商店列表沿用商品原始限额。余量由 `/shop/getGoodPurchaseState` 按玩家购买记录计算。库存类奖励进入背包，合成玉与龙门币分别进入 `status.diamondShard` 和 `status.gold`。

## 其余未列入 GM 的类型

共 798 个物品，分为 52 类。以下统计只表示启动器能否直接发放。活动进度、限时券、道具实例、组合包和解锁记录需要各自的上下文。有些可通过对应玩法或礼包获得。

| 物品类型 | 数量 | 示例 | 示例 ID |
| --- | ---: | --- | --- |
| `ACTIVITY_ITEM` | 295 | 赏金猎人金币 | `act1d0_token_gold_rep_1` |
| `AP_SUPPLY` | 58 | 应急理智顶液 | `ap_supply_lt_100` |
| `UNI_COLLECTION` | 55 | 火蓝之心家具收藏包 | `uni_set_guitar` |
| `VOUCHER_MGACHA` | 45 | 荒芜行动物资补给 | `randomMaterialRune_0` |
| `VOUCHER_FULL_POTENTIAL` | 39 | 锡兰的私人信件 | `voucher_full_ceylon` |
| `VOUCHER_PICK` | 35 | 干员兑换券 | `voucher_item_4pick1` |
| `ITEM_PACK` | 31 | 先锋芯片组印刻仪 | `itempack_mod_7` |
| `LMTGS_COIN` | 27 | 寻访数据契约 | `LMTGS_COIN_601` |
| `VOUCHER_CGACHA` | 27 | α类新年寻访凭证 | `2020recruitment10_1` |
| `LIMITED_TKT_GACHA_10` | 26 | 苏醒纪念寻访凭证 | `LIMITED_TKT_GACHA_10_903` |
| `RENAMING_CARD` | 25 | ID信息更新卡 | `renamingCard` |
| `GIFTPACKAGE_TKT` | 16 | 可露希尔珍藏券I | `giftPackageTicket_4_1` |
| `AP_ITEM` | 12 | 阿米娅的烧烤味饼干 | `ap_item_amiya` |
| `RL_COIN` | 12 | 蜡烛 | `rogue_1_token_bp` |
| `EMOTICON_SET` | 10 | 表情套组 | `emoticon_basic` |
| `LINKAGE_TKT_GACHA_10` | 8 | 特勤专家寻访凭证 | `LINKAGE_TKT_GACHA_10_1701` |
| `EXCLUSIVE_TKT_GACHA` | 7 | 如死亦终寻访凭证 | `SINGLE_49_0_1_GACHA` |
| `EXCLUSIVE_TKT_GACHA_10` | 7 | 如死亦终十连寻访凭证 | `SINGLE_49_0_1_GACHA_10` |
| `RANDOM_VOUCHER_SKIN` | 7 | 时装回顾展 | `RandomSkinbox_1` |
| `MATERIAL_ISSUE_VOUCHER` | 5 | 稀有材料提货券 | `precious_material_voucher_perm` |
| `PLOT_ITEM` | 5 | 暗淡的源石 | `main16_spitem_1` |
| `MEDAL` | 4 | “诗酒乘兴” | `medal_activity_15side_01` |
| `OPTIONAL_VOUCHER_PICK` | 4 | 芯片组自助打印盒 | `voucher_chipPack` |
| `ACTIVITY_POTENTIAL` | 3 | 伺夜的文件夹 | `voucher_vigil` |
| `CLASSIC_FES_PICK_TIER_5` | 3 | 中坚甄选5星干员 | `classic_fes_pick_tier_5_3801` |
| `CLASSIC_FES_PICK_TIER_6` | 3 | 中坚甄选6星干员 | `classic_fes_pick_tier_6_3801` |
| `ET_STAGE` | 2 | 黑曜石节门票 | `et_ObsidianPass` |
| `RETURN_CREDIT` | 2 | 二次认证徽记 | `return_credit_token` |
| `SANDBOX_TOKEN` | 2 | 繁荣点数 | `sandbox_1_tokencoin` |
| `ACTIVITY_COIN` | 1 | 赏金猎人金币 | `1stact` |
| `AUTOCHESS_MISSION_POINT` | 1 | 任务点数 | `autochess_mission_point` |
| `CRS_RUNE_COIN` | 1 | 行动协议 | `CRISIS_RUNE_COIN` |
| `EXP_PLAYER` | 1 | 声望 | `5001` |
| `FAVOR_ADD_ITEM` | 1 | 主播U的直播切片 | `favor_add_ulika` |
| `LIMITED_BUFF` | 1 | 后勤特别许可证 | `Logistics_Special_Permit` |
| `LINKAGE_TKT_GACHA` | 1 | 一逢满月寻访凭证 | `LINKAGE_TKT_GACHA_7701` |
| `MCARD_VOUCHER` | 1 | 月卡兑换凭证 | `mcardVoucher` |
| `NEW_PROGRESS` | 1 | 开服累登券 | `new_progress` |
| `OPEN_SERVER_CREDIT` | 1 | 见习笔记 | `openserver3_point_token` |
| `RETURN_PROGRESS` | 1 | 回流累登券 | `return_progress` |
| `SO_CHAR_EXP` | 1 | 特勤作战记录 | `so_char_exp_1` |
| `VOUCHER_ELITE_II_4` | 1 | 专业干员特训邀请函 | `voucher_elite_II_4` |
| `VOUCHER_ELITE_II_5` | 1 | 资深干员特训邀请函 | `voucher_elite_II_5` |
| `VOUCHER_ELITE_II_6` | 1 | 高级资深干员特训邀请函 | `voucher_elite_II_6` |
| `VOUCHER_LEVELMAX_4` | 1 | 专业干员特训装置 | `voucher_levelmax_4` |
| `VOUCHER_LEVELMAX_5` | 1 | 资深干员特训装置 | `voucher_levelmax_5` |
| `VOUCHER_LEVELMAX_6` | 1 | 高级资深干员特训装置 | `voucher_levelmax_6` |
| `VOUCHER_SKILL_SPECIALLEVELMAX_4` | 1 | 专业干员技巧集 | `voucher_skill_specialLevelMax_4` |
| `VOUCHER_SKILL_SPECIALLEVELMAX_5` | 1 | 资深干员技巧集 | `voucher_skill_specialLevelMax_5` |
| `VOUCHER_SKILL_SPECIALLEVELMAX_6` | 1 | 高级资深干员技巧集 | `voucher_skill_specialLevelMax_6` |
| `VOUCHER_SKIN` | 1 | 时装自选凭证 | `voucher_skin` |
| `VOUCHER_SKIN_V2` | 1 | 回顾入场券 | `voucher_skin_2` |
